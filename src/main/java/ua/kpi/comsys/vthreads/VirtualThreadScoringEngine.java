package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Підхід 3: віртуальні потоки.
 * Кожен виклик агентства виконується у власному віртуальному потоці. Під час
 * {@link Thread#sleep(long)} віртуальний потік відмонтовується від потоку-носія,
 * тож тисячі одночасних блокуючих викликів обслуговує кілька потоків ОС.
 *
 * <p>Executor створюється на кожен запит у try-with-resources: {@code close()} чекає
 * завершення всіх підзадач, тому жодна з них не «витікає» за межі запиту.
 */
public final class VirtualThreadScoringEngine extends AbstractScoringEngine {

    public VirtualThreadScoringEngine(List<CreditAgency> agencies) {
        super(agencies);
    }

    @Override
    public String approachName() {
        return "Virtual Threads (newVirtualThreadPerTaskExecutor)";
    }

    @Override
    protected List<RiskScore> collectScores(CreditRequest request) throws InterruptedException {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            return successfulResults(executor.invokeAll(agencyTasks(request)));
        }
    }
}
