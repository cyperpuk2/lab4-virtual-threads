package ua.kpi.comsys.vthreads;

/**
 * Підсумкове рішення щодо кредитної заявки.
 *
 * @param traceId          ідентифікатор транзакції ("TRACE-FIN-" + UUID)
 * @param request          оригінальна заявка
 * @param finalScore       середній бал агентств (0, якщо спрацював стоп-фактор)
 * @param approved         чи схвалено заявку
 * @param processingTimeMs час обробки в мілісекундах
 */
public record ScoringVerdict(
        String traceId,
        CreditRequest request,
        int finalScore,
        boolean approved,
        long processingTimeMs
) {}
