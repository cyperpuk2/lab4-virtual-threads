package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CreditRequestValidatorTest {

    private static final String VALID_TAX_ID = "1234567890";
    private static final BigDecimal VALID_AMOUNT = new BigDecimal("50000.00");
    private static final int VALID_TERM = 24;

    @Test
    void acceptsValidRequest() {
        assertDoesNotThrow(() ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, VALID_TERM)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000.00", "1000", "1000000.00", "999999.99"})
    void acceptsAmountsOnBoundaries(String amount) {
        assertDoesNotThrow(() ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, new BigDecimal(amount), VALID_TERM)));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 60, 120})
    void acceptsTermsOnBoundaries(int term) {
        assertDoesNotThrow(() ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, term)));
    }

    @Test
    void rejectsNullRequest() {
        assertThrows(IllegalArgumentException.class, () -> CreditRequestValidator.validate(null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"123456789", "12345678901", "12345abcde", " 1234567890", "１２３４５６７８９０"})
    void rejectsInvalidTaxId(String taxId) {
        assertThrows(IllegalArgumentException.class, () ->
                CreditRequestValidator.validate(new CreditRequest(taxId, VALID_AMOUNT, VALID_TERM)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"999.99", "0", "-5000.00", "1000000.01", "5000000"})
    void rejectsAmountOutOfRange(String amount) {
        assertThrows(IllegalArgumentException.class, () ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, new BigDecimal(amount), VALID_TERM)));
    }

    @Test
    void rejectsNullAmount() {
        assertThrows(IllegalArgumentException.class, () ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, null, VALID_TERM)));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 121, Integer.MAX_VALUE})
    void rejectsTermOutOfRange(int term) {
        assertThrows(IllegalArgumentException.class, () ->
                CreditRequestValidator.validate(new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, term)));
    }
}
