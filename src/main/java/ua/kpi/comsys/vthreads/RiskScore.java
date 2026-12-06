package ua.kpi.comsys.vthreads;

/**
 * Відповідь одного оціночного агентства.
 *
 * @param agencyName    назва агентства
 * @param score         кредитний рейтинг, [300; 850]
 * @param isBlacklisted чи знаходиться позичальник у чорному списку
 */
public record RiskScore(
        String agencyName,
        int score,
        boolean isBlacklisted
) {}
