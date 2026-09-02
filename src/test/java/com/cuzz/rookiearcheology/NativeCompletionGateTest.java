package com.cuzz.rookiearcheology;

import com.cuzz.rookiearcheology.model.NativeCompletionGate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class NativeCompletionGateTest {
    @Test void acceptsOnlyMatchingUncancelledCompletion() {
        assertTrue(NativeCompletionGate.accepts(false, "generation", "generation", false, "SAND", "SAND", true));
        assertTrue(NativeCompletionGate.accepts(false, "generation", "generation", false, "GRAVEL", "GRAVEL", true));
    }
    @Test void cancelledOrMissingDropNeverCredits() {
        assertFalse(NativeCompletionGate.accepts(true, "g", "g", false, "SAND", "SAND", true));
        assertFalse(NativeCompletionGate.accepts(false, "g", "g", false, "SAND", "SAND", false));
    }
    @Test void breakingFallingExplodingOrIncompleteBrushingNeverCredits() {
        for (String actual : new String[]{"AIR", "SUSPICIOUS_SAND", "STONE", "GRAVEL"})
            assertFalse(NativeCompletionGate.accepts(false, "g", "g", false, "SAND", actual, true));
    }
    @Test void removedResetOrAlreadyExhaustedRegistrationNeverCreditsAgain() {
        assertFalse(NativeCompletionGate.accepts(false, "old", "new", false, "SAND", "SAND", true));
        assertFalse(NativeCompletionGate.accepts(false, "g", null, false, "SAND", "SAND", true));
        assertFalse(NativeCompletionGate.accepts(false, "g", "g", true, "SAND", "SAND", true));
    }
}
