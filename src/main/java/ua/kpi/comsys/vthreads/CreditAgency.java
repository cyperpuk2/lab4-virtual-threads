package ua.kpi.comsys.vthreads;

/**
 * Зовнішнє оціночне агентство (бюро кредитних історій, банківський скоринг, реєстр боржників).
 * Виклик є блокуючим і імітує мережеве I/O.
 */
@FunctionalInterface
public interface CreditAgency {

    /**
     * Повертає оцінку ризику для заявки.
     *
     * @throws InterruptedException якщо потік перервали під час очікування відповіді
     */
    RiskScore assess(CreditRequest request) throws InterruptedException;
}
