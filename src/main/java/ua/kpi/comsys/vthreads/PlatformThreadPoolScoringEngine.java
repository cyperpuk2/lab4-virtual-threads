package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Підхід 1: класична модель на платформних потоках.
 * Фіксований {@link ThreadPoolExecutor} з обмеженою кількістю потоків ОС;
 * кожен виклик агентства займає потік ОС на весь час блокуючого очікування.
 */
public final class PlatformThreadPoolScoringEngine extends AbstractScoringEngine {

    public static final int DEFAULT_POOL_SIZE = 10;

    private final ThreadPoolExecutor pool;
    private final int poolSize;

    public PlatformThreadPoolScoringEngine(List<CreditAgency> agencies) {
        this(agencies, DEFAULT_POOL_SIZE);
    }

    public PlatformThreadPoolScoringEngine(List<CreditAgency> agencies, int poolSize) {
        super(agencies);
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be positive");
        }
        this.poolSize = poolSize;
        this.pool = new ThreadPoolExecutor(
                poolSize, poolSize,
                0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                Thread.ofPlatform().name("platform-scoring-", 0).daemon(true).factory()
        );
    }

    @Override
    public String approachName() {
        return "ThreadPoolExecutor (" + poolSize + " platform threads)";
    }

    @Override
    protected List<RiskScore> collectScores(CreditRequest request) throws InterruptedException {
        // invokeAll повертає керування лише коли всі задачі завершилися (успішно чи з помилкою).
        return successfulResults(pool.invokeAll(agencyTasks(request)));
    }

    @Override
    public void close() {
        ExecutorShutdown.shutdownGracefully(pool);
    }
}
