package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ScoringRulesTest {

    private static RiskScore clean(int score) {
        return new RiskScore("Agency", score, false);
    }

    @Test
    void approvesWhenAverageIsAtLeastThreshold() {
        ScoringRules.Decision decision = ScoringRules.decide(List.of(clean(700), clean(650), clean(600)), 3);

        assertEquals(650, decision.finalScore());
        assertTrue(decision.approved());
    }

    @Test
    void rejectsWhenAverageIsBelowThreshold() {
        ScoringRules.Decision decision = ScoringRules.decide(List.of(clean(650), clean(650), clean(648)), 3);

        assertEquals(649, decision.finalScore());
        assertFalse(decision.approved());
    }

    @Test
    void usesIntegerDivisionForAverage() {
        ScoringRules.Decision decision = ScoringRules.decide(List.of(clean(800), clean(801), clean(801)), 3);

        assertEquals(800, decision.finalScore());
    }

    @Test
    void blacklistResetsScoreAndRejects() {
        List<RiskScore> scores = List.of(clean(850), clean(850), new RiskScore("BlacklistRegistry", 850, true));

        ScoringRules.Decision decision = ScoringRules.decide(scores, 3);

        assertEquals(0, decision.finalScore());
        assertFalse(decision.approved());
    }

    @Test
    void missingAgencyResponseRejectsFailClosed() {
        ScoringRules.Decision decision = ScoringRules.decide(List.of(clean(850), clean(850)), 3);

        assertEquals(0, decision.finalScore());
        assertFalse(decision.approved());
    }

    @Test
    void rejectsNonPositiveExpectedCount() {
        assertThrows(IllegalArgumentException.class, () -> ScoringRules.decide(List.of(), 0));
    }
}
