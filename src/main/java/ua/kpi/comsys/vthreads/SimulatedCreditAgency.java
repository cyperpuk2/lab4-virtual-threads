package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Імітація зовнішнього агентства: блокуюча затримка через {@link Thread#sleep(long)}
 * і випадкова генерація рейтингу в діапазоні [300; 850].
 */
public final class SimulatedCreditAgency implements CreditAgency {

    public static final int MIN_SCORE = 300;
    public static final int MAX_SCORE = 850;

    public static final long DEFAULT_MIN_DELAY_MS = 300;
    public static final long DEFAULT_MAX_DELAY_MS = 700;

    private final String name;
    private final long minDelayMs;
    private final long maxDelayMs;
    private final double blacklistProbability;
    private final double failureProbability;

    /**
     * @param name                 назва агентства
     * @param minDelayMs           мінімальна затримка відповіді, мс
     * @param maxDelayMs           максимальна затримка відповіді, мс
     * @param blacklistProbability ймовірність повернути isBlacklisted = true
     * @param failureProbability   ймовірність імітувати збій I/O (RuntimeException)
     */
    public SimulatedCreditAgency(String name,
                                 long minDelayMs,
                                 long maxDelayMs,
                                 double blacklistProbability,
                                 double failureProbability) {
        this.name = Objects.requireNonNull(name, "name");
        if (minDelayMs < 0 || maxDelayMs < minDelayMs) {
            throw new IllegalArgumentException("Invalid delay range: " + minDelayMs + ".." + maxDelayMs);
        }
        requireProbability(blacklistProbability, "blacklistProbability");
        requireProbability(failureProbability, "failureProbability");
        this.minDelayMs = minDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.blacklistProbability = blacklistProbability;
        this.failureProbability = failureProbability;
    }

    /**
     * Три агентства з умови завдання з затримкою 300–700 мс.
     * Чорний список здебільшого перевіряє BlacklistRegistry; збої I/O вимкнено.
     */
    public static List<CreditAgency> defaultAgencies() {
        return List.of(
                new SimulatedCreditAgency("BureauCreditHistory",
                        DEFAULT_MIN_DELAY_MS, DEFAULT_MAX_DELAY_MS, 0.02, 0.0),
                new SimulatedCreditAgency("BankInternalScoring",
                        DEFAULT_MIN_DELAY_MS, DEFAULT_MAX_DELAY_MS, 0.02, 0.0),
                new SimulatedCreditAgency("BlacklistRegistry",
                        DEFAULT_MIN_DELAY_MS, DEFAULT_MAX_DELAY_MS, 0.10, 0.0)
        );
    }

    @Override
    public RiskScore assess(CreditRequest request) throws InterruptedException {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long delay = minDelayMs == maxDelayMs ? minDelayMs : random.nextLong(minDelayMs, maxDelayMs + 1);
        Thread.sleep(delay);

        if (random.nextDouble() < failureProbability) {
            throw new RuntimeException(name + ": connection reset");
        }

        int score = random.nextInt(MIN_SCORE, MAX_SCORE + 1);
        boolean blacklisted = random.nextDouble() < blacklistProbability;
        return new RiskScore(name, score, blacklisted);
    }

    public String name() {
        return name;
    }

    private static void requireProbability(double value, String field) {
        if (value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(field + " must be in [0, 1], got " + value);
        }
    }
}
