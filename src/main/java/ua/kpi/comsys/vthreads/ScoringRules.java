package ua.kpi.comsys.vthreads;

import java.util.List;

/**
 * Бізнес-правила обчислення фінального бала та перевірки стоп-факторів.
 * Не залежать від моделі багатопотоковості, тому спільні для всіх трьох реалізацій.
 */
public final class ScoringRules {

    public static final int APPROVAL_THRESHOLD = 650;

    private ScoringRules() {
    }

    /** Результат застосування правил. */
    public record Decision(int finalScore, boolean approved) {
        static final Decision REJECTED = new Decision(0, false);
    }

    /**
     * @param scores        відповіді агентств, які завершилися успішно
     * @param expectedCount скільки агентств опитувалося
     * @return рішення:
     *         <ul>
     *           <li>якщо хоча б одне агентство не відповіло (збій I/O) — відмова з балом 0
     *               (fail-closed: без повного набору перевірок, зокрема реєстру боржників,
     *               кредит не видається);</li>
     *           <li>якщо хоча б одне агентство повернуло isBlacklisted — відмова з балом 0;</li>
     *           <li>інакше finalScore = середнє арифметичне, схвалено при finalScore &gt;= 650.</li>
     *         </ul>
     */
    public static Decision decide(List<RiskScore> scores, int expectedCount) {
        if (expectedCount <= 0) {
            throw new IllegalArgumentException("expectedCount must be positive");
        }
        if (scores == null || scores.size() < expectedCount) {
            return Decision.REJECTED;
        }

        int sum = 0;
        for (RiskScore score : scores) {
            if (score.isBlacklisted()) {
                return Decision.REJECTED;
            }
            sum += score.score();
        }

        int finalScore = sum / scores.size();
        return new Decision(finalScore, finalScore >= APPROVAL_THRESHOLD);
    }
}
