package ua.kpi.comsys.vthreads;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Підхід 2: асинхронна модель на {@link CompletableFuture}.
 * Виклики агентств запускаються через {@code supplyAsync()} на виділеному I/O-пулі
 * платформних потоків, а результати комбінуються через {@code allOf()} без блокування
 * потоку, що ініціював запит (див. {@link #evaluateRequestAsync(CreditRequest)}).
 *
 * <p>Сам виклик агентства лишається блокуючим ({@code Thread.sleep}), тому під час
 * очікування він займає потік I/O-пулу — асинхронний ланцюжок не прибирає цю вартість,
 * а лише звільняє клієнтський потік.
 */
public final class CompletableFutureScoringEngine extends AbstractScoringEngine {

    public static final int DEFAULT_POOL_SIZE = 10;

    private final ExecutorService ioExecutor;
    private final int poolSize;

    public CompletableFutureScoringEngine(List<CreditAgency> agencies) {
        this(agencies, DEFAULT_POOL_SIZE);
    }

    public CompletableFutureScoringEngine(List<CreditAgency> agencies, int poolSize) {
        super(agencies);
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be positive");
        }
        this.poolSize = poolSize;
        this.ioExecutor = Executors.newFixedThreadPool(
                poolSize,
                Thread.ofPlatform().name("cf-io-", 0).daemon(true).factory()
        );
    }

    @Override
    public String approachName() {
        return "CompletableFuture (" + poolSize + " platform I/O threads)";
    }

    /**
     * Неблокуюча версія API: повертає ф'ючерс, який завершиться вердиктом.
     *
     * @throws IllegalArgumentException одразу, якщо заявка не проходить валідацію
     */
    public CompletableFuture<ScoringVerdict> evaluateRequestAsync(CreditRequest request) {
        CreditRequestValidator.validate(request);
        long startNanos = System.nanoTime();
        return collectScoresAsync(request)
                .thenApply(scores -> buildVerdict(request, scores, startNanos));
    }

    @Override
    protected List<RiskScore> collectScores(CreditRequest request) {
        return collectScoresAsync(request).join();
    }

    private CompletableFuture<List<RiskScore>> collectScoresAsync(CreditRequest request) {
        List<CompletableFuture<RiskScore>> calls = new ArrayList<>(agencies.size());
        for (CreditAgency agency : agencies) {
            calls.add(CompletableFuture
                    .supplyAsync(() -> callAgency(agency, request), ioExecutor)
                    // Збій окремого агентства не валить увесь ланцюжок: результат просто відсутній.
                    .exceptionally(failure -> null));
        }

        return CompletableFuture
                .allOf(calls.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> calls.stream()
                        .map(CompletableFuture::join) // усі вже завершені, join не блокує
                        .filter(Objects::nonNull)
                        .toList());
    }

    private static RiskScore callAgency(CreditAgency agency, CreditRequest request) {
        try {
            return agency.assess(request);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        }
    }

    @Override
    public void close() {
        ExecutorShutdown.shutdownGracefully(ioExecutor);
    }
}
