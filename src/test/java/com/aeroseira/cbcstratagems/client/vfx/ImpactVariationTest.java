package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.EnumSet;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.LANDING;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.LOFTED;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.OUTWARD;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.STEEP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImpactVariationTest {
    @ParameterizedTest
    @CsvSource({"HEAVY, 0, 3", "SUPER_HEAVY, 0, 3", "FISSION, 20, 26", "FUSION, 25, 32"})
    void countsAndRolesAcrossSeeds(StrikeImpactVfxPreset preset, int min, int max) {
        Set<Integer> expectedCounts = IntStream.rangeClosed(min, max).boxed().collect(Collectors.toSet());
        var counts = new TreeSet<Integer>();
        var observedRoles = EnumSet.noneOf(ImpactVariation.Role.class);
        var expectedRoles = EnumSet.of(LANDING, OUTWARD, STEEP);
        if (preset.nuclear()) expectedRoles.add(LOFTED);

        for (int seed = 0; seed < 4096; seed++) {
            var random = new SplittableRandom(seed);
            var variation = new ImpactVariation(preset, random);
            random.nextDouble(); // Plume bearing precedes trail allocation.
            assertEquals(0, variation.allocateTrails(preset, 0, random).length);
            var slots = variation.allocateTrails(preset, 1, random);
            assertEquals(variation.trailCount, slots.length);
            counts.add(slots.length);
            int lofted = 0;
            for (var slot : slots) {
                observedRoles.add(slot.role());
                if (slot.role() == LOFTED) {
                    lofted++;
                    boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
                    assertTrue(slot.loftedLaunch() >= (fusion ? 18 : 16));
                    assertTrue(slot.loftedLaunch() < (fusion ? 71 : 57));
                } else {
                    assertEquals(0, slot.loftedLaunch());
                }
            }
            assertEquals(preset.nuclear(), lofted > 0);
        }
        assertEquals(expectedCounts, counts);
        assertEquals(expectedRoles, observedRoles);
    }
}
