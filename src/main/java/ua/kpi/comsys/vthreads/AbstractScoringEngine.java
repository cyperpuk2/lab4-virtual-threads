package ua.kpi.comsys.vthreads;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Спільна частина всіх реалізацій: валідація, вимір часу, формування вердикту.
 * Підкласи відрізняються лише тим, як саме паралельно опитують агентства.
 */
public abstract class AbstractScoringEngine implements FinancialScoringEngine, AutoCloseable {

    public static final String TRACE_PREFIX = "TRACE-FIN-";

    protected final List<CreditAgency> agencies;

    protected AbstractScoringEngine(List<CreditAgency> agencies) {
        Objects.requireNonNull(agencies, "agencies");
        if (agencies.isEmpty()) {
            throw new IllegalArgumentException("At least one agency is required");
        }
        this.agencies = List.copyOf(agencies);
    }

    /** Коротка назва підходу для звіту бенчмарку. */
    public abstract String approachName();

    @Override
    public ScoringVerdict evaluateRequest(CreditRequest request) {
        CreditRequestValidator.validate(request);
        long startNanos = System.nanoTime();
        try {
            List<RiskScore> scores = collectScores(request);
            return buildVerdict(request, scores, startNanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scoring was interrupted", e);
        }
    }

    /**
     * Паралельно опитує всі агентства і повертає відповіді тих, що завершилися успішно.
     * Збої окремих агентств не прокидаються далі, а відфільтровуються.
     */
    protected abstract List<RiskScore> collectScores(CreditRequest request) throws InterruptedException;

    protected final List<Callable<RiskScore>> agencyTasks(CreditRequest request) {
        List<Callable<RiskScore>> tasks = new ArrayList<>(agencies.size());
        for (CreditAgency agency : agencies) {
            tasks.add(() -> agency.assess(request));
        }
        return tasks;
    }

    /**
     * Збирає результати вже завершених ф'ючерсів (після invokeAll), ігноруючи ті, що впали.
     */
    protected static List<RiskScore> successfulResults(List<Future<RiskScore>> futures)
            throws InterruptedException {
        List<RiskScore> result = new ArrayList<>(futures.size());
        for (Future<RiskScore> future : futures) {
            try {
                result.add(future.get());
            } catch (ExecutionException | CancellationException ignored) {
                // Агентство не відповіло: його результат не враховується, рішення приймає ScoringRules.
            }
        }
        return result;
    }

    protected final ScoringVerdict buildVerdict(CreditRequest request, List<RiskScore> scores, long startNanos) {
        ScoringRules.Decision decision = ScoringRules.decide(scores, agencies.size());
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        return new ScoringVerdict(
                TRACE_PREFIX + UUID.randomUUID(),
                request,
                decision.finalScore(),
                decision.approved(),
                elapsedMs
        );
    }

    @Override
    public void close() {
        // За замовчуванням ресурсів немає.
    }
}
