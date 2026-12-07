package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class ConventionalRadiusTest {
    @Test
    void heavyRollsAreTenPercentSmaller() {
        checkRolls(StrikeImpactVfxPreset.HEAVY, 12.65, 14.95);
    }

    @Test
    void superHeavyRollsAreTenPercentSmaller() {
        checkRolls(StrikeImpactVfxPreset.SUPER_HEAVY, 29.9, 34.5);
    }

    private static void checkRolls(StrikeImpactVfxPreset preset, double oldMin, double oldMax) {
        var original = new SplittableRandom(721);
        var current = new SplittableRandom(721);
        for (int i = 0; i < 256; i++) {
            assertEquals(.9 * original.nextDouble(oldMin, oldMax),
                    ConventionalDestruction.sampleCoreRadius(preset, current), 1e-13);
        }
    }
}
