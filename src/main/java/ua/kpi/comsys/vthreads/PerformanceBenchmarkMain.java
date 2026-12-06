package ua.kpi.comsys.vthreads;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Навантажувальний бенчмарк трьох реалізацій {@link FinancialScoringEngine}.
 *
 * <p>Для кожного підходу:
 * <ol>
 *   <li>Warm-up: {@code --warmup} запитів (за замовчуванням 1 000) для прогріву JIT;</li>
 *   <li>Execution: {@code --requests} одночасних запитів (за замовчуванням 10 000);</li>
 *   <li>Метрики: throughput (ops/sec), p50/p95/p99 latency (мс), пікова кількість
 *       платформних потоків ОС, використання heap (МБ).</li>
 * </ol>
 *
 * <p>Аргументи: {@code --requests=N --warmup=N --pool-size=N --only=tp,cf,vt}
 */
public final class PerformanceBenchmarkMain {

    /** Розмір пулу платформних потоків для ThreadPool та CompletableFuture у бенчмарку. */
    static final int DEFAULT_BENCHMARK_POOL_SIZE = 200;

    private static final long BYTES_IN_MB = 1024L * 1024L;
    private static final long HEAP_SAMPLE_PERIOD_MS = 20;

    private PerformanceBenchmarkMain() {
    }

    record Config(int requests, int warmup, int poolSize, List<String> approaches) {}

    record BenchmarkResult(
            String approach,
            int requests,
            int failedRequests,
            int approved,
            long totalTimeMs,
            double throughputOpsPerSec,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            int peakPlatformThreads,
            long heapUsedMb,
            long peakHeapUsedMb
    ) {}

    public static void main(String[] args) {
        Config config = parseArgs(args);
        printEnvironment(config);

        List<BenchmarkResult> results = new ArrayList<>();
        for (String approach : config.approaches()) {
            results.add(switch (approach) {
                case "tp" -> runSync(new PlatformThreadPoolScoringEngine(
                        SimulatedCreditAgency.defaultAgencies(), config.poolSize()), config);
                case "cf" -> runAsync(new CompletableFutureScoringEngine(
                        SimulatedCreditAgency.defaultAgencies(), config.poolSize()), config);
                case "vt" -> runSync(new VirtualThreadScoringEngine(
                        SimulatedCreditAgency.defaultAgencies()), config);
                default -> throw new IllegalArgumentException("Unknown approach: " + approach);
            });
        }

        printReport(results);
    }

    // ---------------------------------------------------------------- запуск підходів

    /**
     * Синхронний API: кожен клієнтський запит виконується у власному віртуальному потоці
     * генератора навантаження, щоб 10 000 запитів справді були одночасними.
     */
    private static BenchmarkResult runSync(AbstractScoringEngine engine, Config config) {
        try (engine) {
            return measure(engine.approachName(), config, requests -> {
                long[] latencies = new long[requests.size()];
                AtomicInteger failed = new AtomicInteger();
                AtomicInteger approved = new AtomicInteger();
                try (ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
                    for (int i = 0; i < requests.size(); i++) {
                        int index = i;
                        CreditRequest request = requests.get(i);
                        clients.submit(() -> {
                            long start = System.nanoTime();
                            try {
                                if (engine.evaluateRequest(request).approved()) {
                                    approved.incrementAndGet();
                                }
                            } catch (RuntimeException e) {
                                failed.incrementAndGet();
                            } finally {
                                latencies[index] = System.nanoTime() - start;
                            }
                        });
                    }
                } // close() чекає завершення всіх клієнтів
                return new PhaseOutcome(latencies, failed.get(), approved.get());
            });
        }
    }

    /**
     * Асинхронний API CompletableFuture: усі запити ініціює один потік,
     * клієнтські потоки на очікування не витрачаються.
     */
    private static BenchmarkResult runAsync(CompletableFutureScoringEngine engine, Config config) {
        try (engine) {
            return measure(engine.approachName(), config, requests -> {
                long[] latencies = new long[requests.size()];
                AtomicInteger failed = new AtomicInteger();
                AtomicInteger approved = new AtomicInteger();
                CompletableFuture<?>[] all = new CompletableFuture<?>[requests.size()];
                for (int i = 0; i < requests.size(); i++) {
                    int index = i;
                    long start = System.nanoTime();
                    all[i] = engine.evaluateRequestAsync(requests.get(i))
                            .whenComplete((verdict, error) -> {
                                latencies[index] = System.nanoTime() - start;
                                if (error != null) {
                                    failed.incrementAndGet();
                                } else if (verdict.approved()) {
                                    approved.incrementAndGet();
                                }
                            });
                }
                CompletableFuture.allOf(all).exceptionally(e -> null).join();
                return new PhaseOutcome(latencies, failed.get(), approved.get());
            });
        }
    }

    private record PhaseOutcome(long[] latenciesNanos, int failed, int approved) {}

    private static BenchmarkResult measure(String approach,
                                           Config config,
                                           Function<List<CreditRequest>, PhaseOutcome> phase) {
        System.out.printf("%n>>> %s%n", approach);

        // 1. Warm-up
        System.out.printf("    warm-up: %,d requests...%n", config.warmup());
        phase.apply(generateRequests(config.warmup()));

        // 2. Execution
        List<CreditRequest> requests = generateRequests(config.requests());
        System.gc();
        sleepQuietly(200);

        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        threads.resetPeakThreadCount();
        HeapSampler heapSampler = HeapSampler.start();

        System.out.printf("    execution: %,d concurrent requests...%n", config.requests());
        long start = System.nanoTime();
        PhaseOutcome outcome = phase.apply(requests);
        long totalNanos = System.nanoTime() - start;

        // 3. Метрики (heap — за формулою з умови, одразу після фази виконання)
        long heapUsedMb = usedHeapBytes() / BYTES_IN_MB;
        long peakHeapMb = heapSampler.stopAndGetPeakBytes() / BYTES_IN_MB;
        int peakThreads = threads.getPeakThreadCount();

        long[] sorted = outcome.latenciesNanos().clone();
        Arrays.sort(sorted);
        long totalMs = totalNanos / 1_000_000;
        double throughput = config.requests() / (totalNanos / 1_000_000_000.0);

        BenchmarkResult result = new BenchmarkResult(
                approach,
                config.requests(),
                outcome.failed(),
                outcome.approved(),
                totalMs,
                throughput,
                percentileMs(sorted, 50),
                percentileMs(sorted, 95),
                percentileMs(sorted, 99),
                peakThreads,
                heapUsedMb,
                peakHeapMb
        );
        System.out.printf(Locale.ROOT, "    done in %,d ms, %.1f ops/sec%n", totalMs, throughput);
        return result;
    }

    // ---------------------------------------------------------------- метрики

    /** Nearest-rank перцентиль; масив має бути відсортований. */
    static double percentileMs(long[] sortedNanos, double percentile) {
        if (sortedNanos.length == 0) {
            return 0.0;
        }
        int rank = (int) Math.ceil(percentile / 100.0 * sortedNanos.length);
        int index = Math.min(Math.max(rank - 1, 0), sortedNanos.length - 1);
        return sortedNanos[index] / 1_000_000.0;
    }

    static long usedHeapBytes() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    /** Фоновий замір пікового використання heap під час фази виконання. */
    private static final class HeapSampler {
        private final ScheduledExecutorService scheduler;
        private final AtomicLong peakBytes = new AtomicLong(usedHeapBytes());

        private HeapSampler() {
            this.scheduler = Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().name("heap-sampler").daemon(true).factory());
        }

        static HeapSampler start() {
            HeapSampler sampler = new HeapSampler();
            sampler.scheduler.scheduleAtFixedRate(
                    () -> sampler.peakBytes.accumulateAndGet(usedHeapBytes(), Math::max),
                    0, HEAP_SAMPLE_PERIOD_MS, TimeUnit.MILLISECONDS);
            return sampler;
        }

        long stopAndGetPeakBytes() {
            peakBytes.accumulateAndGet(usedHeapBytes(), Math::max);
            ExecutorShutdown.shutdownGracefully(scheduler);
            return peakBytes.get();
        }
    }

    // ---------------------------------------------------------------- дані та вивід

    static List<CreditRequest> generateRequests(int count) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<CreditRequest> requests = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String taxId = String.format("%010d", random.nextLong(0, 10_000_000_000L));
            BigDecimal amount = BigDecimal.valueOf(random.nextLong(100_000L, 100_000_001L), 2);
            int term = random.nextInt(1, 121);
            requests.add(new CreditRequest(taxId, amount, term));
        }
        return requests;
    }

    private static void printEnvironment(Config config) {
        Runtime runtime = Runtime.getRuntime();
        System.out.println("=== Financial Scoring Engine - Performance Benchmark ===");
        System.out.printf("Java:            %s (%s)%n",
                System.getProperty("java.version"), System.getProperty("java.vm.name"));
        System.out.printf("CPU cores:       %d%n", runtime.availableProcessors());
        System.out.printf("Max heap:        %,d MB%n", runtime.maxMemory() / BYTES_IN_MB);
        System.out.printf("Warm-up:         %,d requests%n", config.warmup());
        System.out.printf("Execution:       %,d concurrent requests%n", config.requests());
        System.out.printf("Platform pool:   %d threads (ThreadPool, CompletableFuture)%n", config.poolSize());
        System.out.printf("Agency latency:  %d-%d ms x 3 agencies per request%n",
                SimulatedCreditAgency.DEFAULT_MIN_DELAY_MS, SimulatedCreditAgency.DEFAULT_MAX_DELAY_MS);
    }

    private static void printReport(List<BenchmarkResult> results) {
        String format = "%-50s | %9s | %10s | %9s | %9s | %9s | %12s | %9s | %10s | %6s%n";
        System.out.println();
        System.out.println("=== Comparative report ===");
        System.out.printf(format, "Approach", "Total, ms", "ops/sec", "p50, ms", "p95, ms", "p99, ms",
                "Peak OS thr.", "Heap, MB", "Peak heap", "Errors");
        System.out.println("-".repeat(162));
        for (BenchmarkResult r : results) {
            System.out.printf(Locale.ROOT, format,
                    r.approach(),
                    String.format(Locale.ROOT, "%d", r.totalTimeMs()),
                    String.format(Locale.ROOT, "%.1f", r.throughputOpsPerSec()),
                    String.format(Locale.ROOT, "%.0f", r.p50Ms()),
                    String.format(Locale.ROOT, "%.0f", r.p95Ms()),
                    String.format(Locale.ROOT, "%.0f", r.p99Ms()),
                    r.peakPlatformThreads(),
                    r.heapUsedMb(),
                    r.peakHeapUsedMb(),
                    r.failedRequests());
        }
        System.out.println();
        for (BenchmarkResult r : results) {
            System.out.printf(Locale.ROOT, "%s: approved %,d of %,d requests%n",
                    r.approach(), r.approved(), r.requests());
        }
    }

    static Config parseArgs(String[] args) {
        int requests = 10_000;
        int warmup = 1_000;
        int poolSize = DEFAULT_BENCHMARK_POOL_SIZE;
        List<String> approaches = List.of("tp", "cf", "vt");

        for (String arg : args) {
            String[] parts = arg.split("=", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Expected --key=value, got: " + arg);
            }
            switch (parts[0]) {
                case "--requests" -> requests = positiveInt(parts);
                case "--warmup" -> warmup = positiveInt(parts);
                case "--pool-size" -> poolSize = positiveInt(parts);
                case "--only" -> approaches = Arrays.stream(parts[1].split(","))
                        .map(String::trim)
                        .map(s -> s.toLowerCase(Locale.ROOT))
                        .toList();
                default -> throw new IllegalArgumentException("Unknown argument: " + parts[0]);
            }
        }
        return new Config(requests, warmup, poolSize, approaches);
    }

    private static int positiveInt(String[] keyValue) {
        int value = Integer.parseInt(keyValue[1]);
        if (value <= 0) {
            throw new IllegalArgumentException(keyValue[0] + " must be positive");
        }
        return value;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
