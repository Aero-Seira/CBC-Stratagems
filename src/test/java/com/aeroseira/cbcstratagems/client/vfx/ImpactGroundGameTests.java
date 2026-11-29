package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import java.util.List;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class ImpactGroundGameTests {
    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "ocean_smoke")
    public static void waterSurfaceAndSubmergedSmoke(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(44, 24, 35));
        for (var p : BlockPos.betweenClosed(bed.offset(-2, 0, -2), bed.offset(8, 18, 2)))
            level.setBlock(p, (p.getY() == bed.getY() ? Blocks.STONE : Blocks.WATER).defaultBlockState(), 18);
        double surface = StrikeGroundContact.surface(level, bed.getX(), bed.getZ(), bed.getY() + 20,
                new BlockPos.MutableBlockPos());
        for (double y : new double[]{surface, bed.getY() + 9.5, bed.getY() + 1.0}) {
            var center = new Vec3(bed.getX() + .5, y, bed.getZ() + .5);
            var ground = new ImpactGround(level, center, Float.NaN, 64);
            var root = ground.root(center.x, center.z);
            test.assertTrue(ground.clearance == 0 && root != null && root.y == surface, "plume connected to waterline");
            test.assertTrue(ground.belowWaterSurface(root, surface - 1)
                    && !ground.belowWaterSurface(root, surface + 1), "stem emerges when the neck clears water");
            var skirt = ground.dust(0, 5, 1, tick -> tick);
            test.assertTrue(skirt != null && skirt.distance() == 5 && Math.abs(center.y + skirt.y() - surface) < .001,
                    "skirt spreads along waterline");
        }
        var center = Vec3.atBottomCenterOf(bed.above());
        float clearance = (float) StrikeGroundContact.clearance(level, center, 3);
        for (var p : BlockPos.betweenClosed(bed.below(5), bed.above(18))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 18);
        level.setBlock(bed.below(6), Blocks.STONE.defaultBlockState(), 18);
        var replay = new ImpactGround(level, center, clearance, 64);
        test.assertTrue(replay.clearance == 0 && replay.root(center.x, center.z).y == bed.getY() - 5,
                "late plume roots on exposed crater floor");
        test.succeed();
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "slope_smoke")
    public static void cliffIgnitionAndExcavatedReplay(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(40, 50, 45));
        var center = Vec3.atBottomCenterOf(p);
        for (int dy = -45; dy <= 70; dy++) level.setBlock(p.above(dy), Blocks.TERRACOTTA.defaultBlockState(), 18);
        var ground = new ImpactGround(level, center, Float.NaN, 64);
        test.assertTrue(ground.clearance == 0 && ground.root(center.x, center.z).y == center.y + 71,
                "collision with tall cliff at impact");
        test.assertTrue(StrikeGroundContact.clearance(level, center.add(2, 0, 0), 3) == 1.5, "nearby cliff face");
        test.assertTrue(Double.isInfinite(StrikeGroundContact.clearance(level, center.add(0, 141, 0), 46)), "high airburst stays airborne");
        float atIgnition = (float) StrikeGroundContact.clearance(level, center, 3);
        for (int dy = -44; dy <= 70; dy++) level.setBlock(p.above(dy), Blocks.AIR.defaultBlockState(), 18);
        level.setBlock(p.above(71), Blocks.OAK_LEAVES.defaultBlockState(), 18);
        test.runAfterDelay(1, () -> {
            var late = new ImpactGround(level, center, atIgnition, 64);
            var chunk = level.getChunkAt(p);
            var map = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
            var saved = map.getRawData().clone();
            try {
                // A newly received client chunk has no initialized NO_LEAVES map.
                chunk.setHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new long[saved.length]);
                for (var replay : List.of(ground, late)) {
                    test.assertTrue(replay.clearance == 0, "ignition contact survives excavation, including a late join");
                    var root = replay.root(center.x, center.z);
                    test.assertTrue(root != null && root.y == center.y - 44, "root reaches visible floor under canopy");
                }
            } finally {
                chunk.setHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, saved);
            }
            test.succeed();
        });
    }

    @GameTest(template = "bastion/mobs/empty", batch = "dynamic_smoke_support")
    public static void excavatingColumnHasNoHeightSeam(GameTestHelper test) {
        var root = new Vec3(0, 70, 0);
        var neck = root.add(0, 90, 0);
        var supports = new ImpactGround.Support[101];
        double[] heights = new double[supports.length];
        for (int i = 0; i < heights.length; i++) {
            double h = i / 100.;
            supports[i] = new ImpactGround.Support(root.y, GroundSmoke.supportWeight(h));
            heights[i] = ImpactGround.stem(root, neck, h).y;
        }
        for (int age = 0; age < 60; age++) {
            double floor = root.y - Math.min(50, 2 * age);
            for (int i = 0; i < heights.length; i++) {
                heights[i] += supports[i].follow(floor);
                if (i > 0) test.assertTrue(heights[i] >= heights[i - 1] && heights[i] - heights[i - 1] < 2.5,
                        "adjacent 1% cohorts overlap during excavation at " + i);
            }
        }
        test.assertTrue(heights[0] == root.y - 50 && heights[100] == neck.y, "both ends stay attached");
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "dynamic_smoke_support")
    public static void skirtRollsOntoHighSteps(GameTestHelper test) {
        double foot = 30;
        var roll = new ImpactGround.SkirtRoll(foot, 0);
        for (double shelf : new double[]{33, 38, 42, 42, 50}) {
            foot += roll.follow(foot, shelf, 1);
            test.assertTrue(foot == shelf && !roll.falling(), "rolling dust clears step to " + shelf);
        }
        foot += roll.follow(foot, 30, 1);
        test.assertTrue(roll.falling() && foot == 48.75, "dust detaches on descent");
        foot += roll.follow(foot, 55, 1);
        test.assertTrue(foot == 55 && !roll.falling(), "airborne dust rolls onto a higher wall");
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "dynamic_smoke_support")
    public static void midLifeGroundLayerGrants(GameTestHelper test) {
        for (int quality : new int[]{1, 2, 4}) {
            var smoke = new GroundSmoke();
            int lastBase = 60, lastSkirt = 60;
            boolean[] lower = new boolean[8], upper = new boolean[8];
            for (int age = 60; age < 330; age++) {
                int quota = smoke.quota(age, 420, .24, quality, 1);
                for (int i = 0; i < quota; i++) {
                    var sample = smoke.next(.5);
                    switch (sample.layer()) {
                        case BASE -> lastBase = age;
                        case SKIRT -> lastSkirt = age;
                        case COLUMN -> {
                            double h = sample.height();
                            if (h < .35) lower[(int)(8 * h / .35)] = true;
                            else upper[(int)(8 * (h - .35) / .65)] = true;
                        }
                    }
                }
                test.assertTrue(age - lastBase < 6 && age - lastSkirt < 6, "ground births across wave end");
                if (age == 140) {
                    for (int i = 0; i < 8; i++) test.assertTrue(lower[i] && upper[i], "stem birth band " + i);
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "dynamic_smoke_support")
    public static void followsRepeatedExcavation(GameTestHelper test) {
        var support = new ImpactGround.Support(100, 1);
        double y = 100;
        for (int age = 0; age < 50; age++) {
            int floor = age < 20 ? 100 : age < 25 ? 90 : 66;
            double dy = support.follow(floor);
            y += dy;
            test.assertTrue(y >= floor && dy >= -5.75 && dy <= 0, "bounded motion above current floor");
            if (age == 20) test.assertTrue(dy <= -1, "old smoke begins descending immediately");
            if (age == 24 || age == 32) test.assertTrue(y == floor, "old smoke reached new floor at age " + age);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "dynamic_smoke_support")
    public static void singlePassFloorSupportsColumnAndSkirt(GameTestHelper test) {
        for (int depth : new int[] {34, 46}) {
            var floor = new Vec3(0, 100 - depth, 0);
            var neck = new Vec3(0, 180, 0);
            test.assertTrue(ImpactGround.stem(floor, neck, 0).equals(floor), "new stem starts on committed floor");
            var base = new ImpactGround.Support(100, GroundSmoke.supportWeight(0));
            var skirt = new ImpactGround.SkirtRoll(100, 0);
            double baseY = 100, skirtY = 100;
            for (int tick = 0; tick < 12; tick++) {
                baseY += base.follow(floor.y);
                skirtY += skirt.follow(skirtY, floor.y, 1);
                test.assertTrue(baseY == skirtY && baseY >= floor.y, "both existing roots follow the same floor drop");
            }
            test.assertTrue(skirtY == floor.y && !skirt.falling(), "dust and lower column settle on final floor");
        }
        test.succeed();
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "surface_replay")
    public static void delayedChunksCliffAndRoots(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(45, 28, 35));
        for (var q : BlockPos.betweenClosed(p.offset(-4, -19, -3), p.offset(40, -19, 3)))
            level.setBlock(q, Blocks.STONE.defaultBlockState(), 18);
        for (var q : BlockPos.betweenClosed(p.offset(-4, 0, -3), p.offset(4, 0, 3)))
            level.setBlock(q, Blocks.STONE.defaultBlockState(), 18);
        var center = Vec3.atBottomCenterOf(p.above());
        var ground = new ImpactGround(level, center, Float.NaN, 64);
        test.assertTrue(ground.clearance == 0 && ground.offset(0, 0) == 0, "initial visible deck");
        test.assertTrue(
                ground.surface(center.x, center.z, p.getY() - 1) == center.y - 19, "independent lower collision layer");
        var lip = ground.dust(0, 5, 1, t -> t);
        test.assertTrue(lip != null && lip.fallSpeed() <= -1 && lip.y() >= -2, "dust detached at upper ledge");
        var spilling = ground.dust(0, 9, 1, t -> t);
        test.assertTrue(spilling != null && spilling.y() < -12 && spilling.fallSpeed() <= -4
                        && spilling.distance() > lip.distance() && spilling.distance() < 9,
                "accelerates beyond the lip while retaining horizontal travel");
        var landed = ground.dust(0, 12, 1, t -> t);
        test.assertTrue(
                landed != null && landed.fallSpeed() == 0 && Math.abs(landed.y() + 19) < .001,
                "dust reached cliff foot");
        test.assertTrue(ground.machRadius(0, 10) < 5, "Mach front reaches the upper lip before the cliff foot");
        int local = (p.getZ() & 15) * 16 + (p.getX() & 15);
        var anchor = new BlastSurfacePacket.Anchor(local, center.y - 19, Direction.UP, false, 220);
        var chunk = new ChunkPos(p);
        var committed = new ImpactGround(level, center, 0, 64);
        var delayed = committed.dust(0, 12, 1, t -> t);
        test.assertTrue(delayed != null && delayed.tick() == 12 && delayed.y() == -19,
                "real blast emits on loaded ground before any anchor packet");
        var update = new BlastSurfacePacket(8, chunk, 3, 10, List.of(anchor));
        committed.accept(update);
        test.assertTrue(committed.dust(0, 36, 1, t -> t) != null,
                "another slot's update cannot starve a loaded footprint");
        ground.accept(update);
        test.assertTrue(
                ground.root(center.x + .17, center.z).y == center.y, "anchor preceding block packet uses visible deck");
        level.setBlock(p, Blocks.AIR.defaultBlockState(), 18);
        test.runAfterDelay(1, () -> {
            ground.accept(new BlastSurfacePacket(8, chunk, 2, 9, List.of()));
            var root = ground.root(center.x + .17, center.z);
            test.assertTrue(
                    root != null && root.x == center.x && root.y == center.y - 19,
                    "old revision discarded, confirmed lower anchor selected");
            var neck = center.add(2, 45, 1);
            test.assertTrue(
                    ImpactGround.stem(root, neck, 0).equals(root)
                            && ImpactGround.stem(root, neck, 1).equals(neck),
                    "column interpolates from actual root to original cloud neck");
            test.assertTrue(
                    ImpactGround.encloseRoot(new AABB(center, neck), root.y, 3).minY == root.y - 3,
                    "root sprite included in frustum bounds");
            ground.forget(chunk);
            test.assertTrue(
                    ground.root(center.x + .17, center.z).x != center.x,
                    "untracking releases revisions and uses local collision");
            test.succeed();
        });
    }
}
