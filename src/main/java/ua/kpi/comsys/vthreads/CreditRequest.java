package ua.kpi.comsys.vthreads;

import java.math.BigDecimal;

/**
 * Вхідна заявка на кредит.
 *
 * @param taxId           ІПН позичальника (10 цифр)
 * @param requestedAmount сума кредиту в UAH, [1000.00; 1000000.00]
 * @param termMonths      строк кредиту в місяцях, [1; 120]
 */
public record CreditRequest(
        String taxId,
        BigDecimal requestedAmount,
        int termMonths
) {}
