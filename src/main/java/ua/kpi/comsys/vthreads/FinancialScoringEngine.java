package ua.kpi.comsys.vthreads;

/**
 * Сервіс фінансового скорингу позичальників.
 */
public interface FinancialScoringEngine {

    /**
     * Оцінює кредитну заявку, паралельно опитуючи оціночні агентства.
     *
     * @param request кредитна заявка
     * @return підсумковий вердикт
     * @throws IllegalArgumentException якщо заявка не проходить валідацію
     */
    ScoringVerdict evaluateRequest(CreditRequest request);
}
