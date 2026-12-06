package ua.kpi.comsys.vthreads;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Коректне завершення пулів потоків без витоків. */
final class ExecutorShutdown {

    private static final long AWAIT_SECONDS = 30;

    private ExecutorShutdown() {
    }

    static void shutdownGracefully(ExecutorService executor) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(AWAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
