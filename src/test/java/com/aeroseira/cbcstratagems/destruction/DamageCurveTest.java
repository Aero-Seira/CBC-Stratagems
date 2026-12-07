package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aeroseira.cbcstratagems.registry.ModConfigs.DamageCurve;
import net.neoforged.neoforge.common.ModConfigSpec.DoubleValue;
import org.junit.jupiter.api.Test;

class DamageCurveTest {
    @Test
    void spikeEndsAtTheChosenFractionOfCraterRadius() {
        var heavy = curve(60, 2, 740, .5, 1.5);
        assertEquals(800, heavy.at(0, 24, 12));
        assertTrue(heavy.at(1.5, 22.77, 11.385) > 500);
        for (int d = 6; d < 24; d++)
            assertEquals(60 * Math.pow(1 - d / 24.0, 2), heavy.at(d, 24, 12));
        assertEquals(0, heavy.at(25, 24, 12));
    }

    @Test
    void superHeavyRetainsMoreBaselineDamageAtHalfReach() {
        var heavy = curve(60, 2, 740, .5, 1.5);
        var bomb = curve(240, 1.25, 1460, .55, 1.9);
        assertEquals(1700, bomb.at(0, 36, 28.8));
        assertTrue(bomb.at(6, 33.6375, 26.91) > 500);
        assertTrue(bomb.at(18, 36, 28.8) / 240 > heavy.at(12, 24, 12) / 60);
        assertEquals(0, bomb.at(36, 36, 28.8));
    }

    private static DamageCurve curve(double base, double falloff, double bonus, double fraction, double exponent) {
        return new DamageCurve(value(base), value(falloff), value(bonus), value(fraction), value(exponent));
    }

    private static DoubleValue value(double number) {
        var config = mock(DoubleValue.class);
        when(config.get()).thenReturn(number);
        return config;
    }
}
