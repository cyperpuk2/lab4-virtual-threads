package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Контрактні тести, однакові для всіх трьох реалізацій.
 */
class ScoringEnginesTest {

    private static final CreditRequest VALID_REQUEST =
            new CreditRequest("1234567890", new BigDecimal("150000.00"), 36);

    static Stream<Arguments> engines() {
        return Stream.of(
                Arguments.of("ThreadPoolExecutor",
                        (Function<List<CreditAgency>, AbstractScoringEngine>) PlatformThreadPoolScoringEngine::new),
                Arguments.of("CompletableFuture",
                        (Function<List<CreditAgency>, AbstractScoringEngine>) CompletableFutureScoringEngine::new),
                Arguments.of("VirtualThreads",
                        (Function<List<CreditAgency>, AbstractScoringEngine>) VirtualThreadScoringEngine::new)
        );
    }

    private static CreditAgency fixed(String name, int score, boolean blacklisted, long delayMs) {
        return request -> {
            Thread.sleep(delayMs);
            return new RiskScore(name, score, blacklisted);
        };
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void approvesGoodBorrower(String name, Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        List<CreditAgency> agencies = List.of(
                fixed("BureauCreditHistory", 700, false, 10),
                fixed("BankInternalScoring", 720, false, 10),
                fixed("BlacklistRegistry", 680, false, 10));

        try (AbstractScoringEngine engine = factory.apply(agencies)) {
            ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);

            assertTrue(verdict.traceId().startsWith("TRACE-FIN-"));
            assertEquals(36 + "TRACE-FIN-".length(), verdict.traceId().length(), "prefix + UUID");
            assertSame(VALID_REQUEST, verdict.request());
            assertEquals(700, verdict.finalScore());
            assertTrue(verdict.approved());
            assertTrue(verdict.processingTimeMs() >= 10);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void rejectsBlacklistedBorrower(String name, Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        List<CreditAgency> agencies = List.of(
                fixed("BureauCreditHistory", 850, false, 5),
                fixed("BankInternalScoring", 850, false, 5),
                fixed("BlacklistRegistry", 850, true, 5));

        try (AbstractScoringEngine engine = factory.apply(agencies)) {
            ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);

            assertEquals(0, verdict.finalScore());
            assertFalse(verdict.approved());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void queriesAgenciesInParallel(String name, Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        List<CreditAgency> agencies = List.of(
                fixed("A", 700, false, 400),
                fixed("B", 700, false, 400),
                fixed("C", 700, false, 400));

        try (AbstractScoringEngine engine = factory.apply(agencies)) {
            ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);

            // Послідовно було б >= 1200 мс.
            assertTrue(verdict.processingTimeMs() < 1000,
                    "expected parallel execution, took " + verdict.processingTimeMs() + " ms");
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void agencyFailureIsHandledAndRejectsRequest(String name,
                                                 Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        CreditAgency failing = request -> {
            throw new RuntimeException("connection reset");
        };
        List<CreditAgency> agencies = List.of(
                fixed("BureauCreditHistory", 800, false, 5),
                failing,
                fixed("BlacklistRegistry", 800, false, 5));

        try (AbstractScoringEngine engine = factory.apply(agencies)) {
            ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);

            assertEquals(0, verdict.finalScore());
            assertFalse(verdict.approved());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void invalidRequestFailsFastWithoutCallingAgencies(String name,
                                                       Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        AtomicInteger calls = new AtomicInteger();
        CreditAgency counting = request -> {
            calls.incrementAndGet();
            return new RiskScore("X", 700, false);
        };
        CreditRequest invalid = new CreditRequest("12345", new BigDecimal("150000.00"), 36);

        try (AbstractScoringEngine engine = factory.apply(List.of(counting, counting, counting))) {
            assertThrows(IllegalArgumentException.class, () -> engine.evaluateRequest(invalid));
            assertThrows(IllegalArgumentException.class, () -> engine.evaluateRequest(null));
        }
        assertEquals(0, calls.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("engines")
    void handlesConcurrentClientsWithoutHanging(String name,
                                                Function<List<CreditAgency>, AbstractScoringEngine> factory) {
        List<CreditAgency> agencies = List.of(
                fixed("A", 700, false, 20),
                fixed("B", 600, false, 20),
                fixed("C", 650, false, 20));

        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            try (AbstractScoringEngine engine = factory.apply(agencies);
                 ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<ScoringVerdict>> results = IntStream.range(0, 200)
                        .mapToObj(i -> clients.submit(() -> engine.evaluateRequest(VALID_REQUEST)))
                        .toList();
                for (Future<ScoringVerdict> result : results) {
                    assertEquals(650, result.get().finalScore());
                }
            }
        });
    }

    @Test
    void virtualThreadEngineRunsAgenciesOnVirtualThreads() {
        ConcurrentLinkedQueue<Boolean> virtualFlags = new ConcurrentLinkedQueue<>();
        CreditAgency recording = request -> {
            virtualFlags.add(Thread.currentThread().isVirtual());
            return new RiskScore("X", 700, false);
        };

        try (VirtualThreadScoringEngine engine =
                     new VirtualThreadScoringEngine(List.of(recording, recording, recording))) {
            engine.evaluateRequest(VALID_REQUEST);
        }

        assertEquals(3, virtualFlags.size());
        assertTrue(virtualFlags.stream().allMatch(Boolean::booleanValue));
    }

    @Test
    void platformEngineRunsAgenciesOnPlatformThreads() {
        ConcurrentLinkedQueue<Boolean> virtualFlags = new ConcurrentLinkedQueue<>();
        CreditAgency recording = request -> {
            virtualFlags.add(Thread.currentThread().isVirtual());
            return new RiskScore("X", 700, false);
        };

        try (PlatformThreadPoolScoringEngine engine =
                     new PlatformThreadPoolScoringEngine(List.of(recording, recording, recording))) {
            engine.evaluateRequest(VALID_REQUEST);
        }

        assertEquals(3, virtualFlags.size());
        assertTrue(virtualFlags.stream().noneMatch(Boolean::booleanValue));
    }

    @Test
    void completableFutureEngineProvidesNonBlockingApi() {
        try (CompletableFutureScoringEngine engine = new CompletableFutureScoringEngine(List.of(
                fixed("A", 700, false, 50),
                fixed("B", 700, false, 50),
                fixed("C", 700, false, 50)))) {

            CompletableFuture<ScoringVerdict> future = engine.evaluateRequestAsync(VALID_REQUEST);

            assertFalse(future.isDone(), "call must return before agencies respond");
            assertTrue(future.join().approved());
        }
    }

    @Test
    void simulatedAgencyGeneratesScoreInRange() throws InterruptedException {
        SimulatedCreditAgency agency = new SimulatedCreditAgency("Test", 0, 0, 0.0, 0.0);
        for (int i = 0; i < 1_000; i++) {
            RiskScore score = agency.assess(VALID_REQUEST);
            assertTrue(score.score() >= SimulatedCreditAgency.MIN_SCORE
                    && score.score() <= SimulatedCreditAgency.MAX_SCORE, "score " + score.score());
            assertFalse(score.isBlacklisted());
        }
    }

    @Test
    void simulatedAgencyCanSimulateIoFailure() {
        SimulatedCreditAgency agency = new SimulatedCreditAgency("Test", 0, 0, 0.0, 1.0);
        assertThrows(RuntimeException.class, () -> agency.assess(VALID_REQUEST));
    }
}
