package com.aeroseira.cbcstratagems.client.vfx;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ImpactSceneCopyTest {
    @Test
    void copiesOnlyFromTheKnownSingleSampleTarget() {
        assertTrue(ImpactSceneCopy.matchesTarget(7, 7, 7, 0));
        assertFalse(ImpactSceneCopy.matchesTarget(7, 9, 7, 0));
        assertFalse(ImpactSceneCopy.matchesTarget(7, 7, 9, 0));
        assertFalse(ImpactSceneCopy.matchesTarget(7, 7, 7, 1));
        assertFalse(ImpactSceneCopy.matchesTarget(0, 0, 0, 0));
    }
}
