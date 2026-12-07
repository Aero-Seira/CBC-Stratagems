package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.EnumSet;
import java.util.Arrays;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.LANDING;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.OUTWARD;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.LOFTED;
import static com.aeroseira.cbcstratagems.client.vfx.ImpactVariation.Role.STEEP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImpactVariationTest {
    @ParameterizedTest
    @CsvSource({"HEAVY, 0, 3", "SUPER_HEAVY, 0, 3", "FISSION, 5, 7", "FUSION, 6, 9"})
    void countsAndRolesAcrossSeeds(StrikeImpactVfxPreset preset, int min, int max) {
        Set<Integer> expectedCounts = IntStream.rangeClosed(min, max).boxed().collect(Collectors.toSet());
        var counts = new TreeSet<Integer>();
        var observedRoles = EnumSet.noneOf(ImpactVariation.Role.class);
        var expectedRoles = preset.nuclear() ? EnumSet.of(LANDING, LOFTED) : EnumSet.of(LANDING, OUTWARD, STEEP);

        for (int seed = 0; seed < 4096; seed++) {
            var random = new SplittableRandom(seed);
            var variation = new ImpactVariation(preset, random);
            random.nextDouble(); // Plume bearing precedes trail allocation.
            assertEquals(0, variation.allocateTrails(preset, .05, random).length);
            long allocationSeed = random.nextLong();
            var slots = variation.allocateTrails(preset, 1, new SplittableRandom(allocationSeed));
            if (!preset.nuclear()) counts.add(slots.length);
            for (var slot : slots) observedRoles.add(slot.role());
            if (preset.nuclear()) {
                int landing = (int) Arrays.stream(slots).filter(s -> s.role() == LANDING).count();
                int[] launches = Arrays.stream(slots).filter(s -> s.role() == LOFTED)
                        .mapToInt(ImpactVariation.TrailSlot::loftedLaunch).sorted().toArray();
                // Replay the original rotating three-way split before the outward share is discarded.
                var reference = new SplittableRandom(allocationSeed);
                int pool = variation.trailPoolSize;
                int remainder = pool - (int) Math.round(pool * reference.nextDouble(.18, .26));
                int offset = reference.nextInt(3);
                assertEquals((remainder + (offset + 2) % 3) / 3, landing);
                assertEquals((remainder + offset) / 3, launches.length);
                assertEquals(slots.length, landing + launches.length);
                assertTrue(landing >= min && landing <= max);
                assertTrue(launches.length >= min && launches.length <= max);
                assertTrue(Math.abs(landing - launches.length) <= 1);
                counts.add(landing);
                counts.add(launches.length);
                var ranks = Arrays.stream(slots).filter(s -> s.role() == LANDING)
                        .mapToInt(ImpactVariation.TrailSlot::landingRank).sorted().toArray();
                for (int i = 0; i < ranks.length; i++) assertEquals(i, ranks[i]);
                for (var slot : slots) assertEquals(landing, slot.landingCount());
                boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
                int start = fusion ? 18 : 16, window = fusion ? 53 : 41;
                for (int i = 0; i < launches.length; i++) {
                    assertTrue(launches[i] >= start + i * window / launches.length);
                    assertTrue(launches[i] < start + (i + 1) * window / launches.length);
                    if (i > 0) assertTrue(launches[i] - launches[i - 1] >= 2);
                }
            }
        }
        assertEquals(expectedCounts, counts);
        assertEquals(expectedRoles, observedRoles);
    }
}
