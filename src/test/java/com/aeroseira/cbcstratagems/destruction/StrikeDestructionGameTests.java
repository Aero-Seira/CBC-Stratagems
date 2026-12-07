package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.SplittableRandom;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class StrikeDestructionGameTests {
    private static final String ARENA = "cbc_stratagems/destruction_arena";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final StrikeImpactVfxPreset HEAVY = StrikeImpactVfxPreset.HEAVY;
    private static final StrikeImpactVfxPreset SUPER = StrikeImpactVfxPreset.SUPER_HEAVY;

    public static void verifyHighAirburstHitsGroundAndLivingTargets(GameTestHelper test) {
        var level = test.getLevel();
        var floor = test.absolutePos(new BlockPos(35, 38, 35));
        for (var pos : BlockPos.betweenClosed(floor.offset(-29, 0, -29), floor.offset(29, 0, 29)))
            set(level, pos, Blocks.STONE);
        var ground = Vec3.atBottomCenterOf(floor.above());
        var burst = ground.add(0, 64, 0);
        var victim = EntityType.HUSK.create(level);
        victim.moveTo(ground.add(26, 0, 0));
        level.addFreshEntity(victim);
        var hit = victim.getBoundingBox().getCenter();
        var protectedMob = EntityType.HUSK.create(level);
        protectedMob.moveTo(ground.add(-24, 0, 0));
        level.addFreshEntity(protectedMob);
        Consumer<ExplosionEvent.Detonate> filter = event -> {
            if (event.getExplosion().center().equals(burst)) event.getAffectedEntities().remove(protectedMob);
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, filter);
        try {
            new AirburstDestruction(level, burst, null, null, true).impact(packet -> {
                test.assertTrue(!victim.isAlive() && protectedMob.isAlive(), "expanded footprint respects protection");
                test.assertTrue(packet.points().size() == 52, "bounded airburst samples");
                boolean distantGround = false, target = false;
                for (int i = 0; i < packet.points().size(); i++) {
                    if ((packet.contactMask() & (1L << i)) == 0) continue;
                    var point = packet.points().get(i);
                    test.assertTrue(!point.equals(protectedMob.getBoundingBox().getCenter()), "no protected hit spark");
                    target |= point.distanceToSqr(hit) < 1e-8 && (packet.entityMask() & 1L << i) != 0;
                    if (Math.abs(point.y - ground.y) < 1e-5 && point.distanceToSqr(ground) > 18 * 18) {
                        distantGround = true;
                        test.assertTrue(packet.contactArrival(i, 19) <= 1, "high-altitude contacts arrive within one tick");
                    }
                }
                test.assertTrue(distantGround && target, "terrain and confirmed entity contacts both reach the client");
            });
            var atLimit = new AirburstDestruction(level, ground.add(0, 160, 0), null, null, false);
            test.assertTrue(atLimit.outerRadius() == 3 * ModConfigs.AIRBURST.radius().get(), "footprint caps at three radii");
            atLimit.impact(packet -> test.assertTrue(java.util.stream.IntStream.range(0, packet.points().size())
                    .anyMatch(i -> (packet.contactMask() & 1L << i) != 0
                            && Math.abs(packet.points().get(i).y - ground.y) < 1e-5
                            && packet.contactArrival(i, 19) >= 1 && packet.contactArrival(i, 19) <= 2), "ground at the 160-block travel limit"));
            new AirburstDestruction(level, ground.add(0, 162, 0), null, null, false).impact(packet ->
                    test.assertTrue(java.util.stream.IntStream.range(0, packet.points().size())
                            .noneMatch(i -> (packet.contactMask() & 1L << i) != 0
                                    && packet.points().get(i).y <= ground.y), "no ground impacts past the travel limit"));
        } finally {
            NeoForge.EVENT_BUS.unregister(filter);
            victim.discard();
            protectedMob.discard();
        }
    }

    @GameTest(template = ARENA, batch = "strike_protection")
    public static void canceledStrikeLeavesTerrainAndEntities(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(16, 28, 16));
        var center = pos.getCenter();
        set(level, pos, Blocks.GLASS);
        var cow = EntityType.COW.create(level);
        cow.moveTo(center);
        level.addFreshEntity(cow);
        float health = cow.getHealth();
        var starts = new AtomicInteger();
        Consumer<ExplosionEvent.Start> cancel = event -> {
            if (event.getLevel() == level && event.getExplosion().center().equals(center)) {
                starts.incrementAndGet();
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Start.class, cancel);
        try {
            long before = StrikeDestructionManager.activeTasks(level);
            for (var preset : StrikeImpactVfxPreset.values()) {
                StrikeDestructionManager.trigger(level, center, preset, null, null);
            }
            test.assertTrue(starts.get() == StrikeImpactVfxPreset.values().length, "one Start per strike");
            test.assertTrue(level.getBlockState(pos).is(Blocks.GLASS) && cow.getHealth() == health
                    && !cow.isOnFire() && before == StrikeDestructionManager.activeTasks(level),
                    "cancellation protects blocks and entities and schedules no delayed work");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
            cow.discard();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "strike_protection")
    public static void detonateFilterGuardsBothWriters(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(28, 25, 28));
        var claimed = new BlockPos(origin.getX() & ~15, origin.getY(), origin.getZ());
        var outside = claimed.west();
        var context = new net.minecraft.world.level.Explosion(level, null, outside.getX(), outside.getY(),
                outside.getZ(), 8, false, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new java.util.SplittableRandom(0), 1, 8);
        var probes = new AtomicInteger();
        Consumer<ExplosionEvent.Detonate> filter = event -> {
            if (event.getExplosion() != context) return;
            probes.incrementAndGet();
            test.assertTrue(event.getAffectedBlocks().size() == 1, "one representative per chunk probe");
            event.getAffectedBlocks().removeIf(p -> (p.getX() >> 4) == (claimed.getX() >> 4));
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, filter);
        var terrain = new IgnitionTerrain(blocks, outside.getCenter(), 8);
        try {
            set(level, claimed, Blocks.STONE);
            set(level, outside, Blocks.STONE);
            test.assertTrue(!blocks.clear(claimed, level.getBlockState(claimed))
                    && !blocks.replace(claimed.above(), Blocks.FIRE.defaultBlockState()), "ordinary edits denied");
            var writer = new RockColumns(terrain);
            for (var pos : List.of(claimed, outside)) {
                writer.excavate(level.getChunkAt(pos), pos.getX(), pos.getZ(), pos.getY(), pos.getY(), false, true);
            }
            writer.flush();
            test.assertTrue(level.getBlockState(claimed).is(Blocks.STONE) && level.getBlockState(outside).isAir()
                    && probes.get() == 2, "batch edits share the per-explosion permission cache");
        } finally {
            terrain.close();
            NeoForge.EVENT_BUS.unregister(filter);
        }
        test.succeed();
    }

    static final class ParticleObserver extends FakePlayer {
        final List<Packet<?>> packets = new ArrayList<>();

        ParticleObserver(ServerLevel level) {
            super(level, new GameProfile(UUID.randomUUID(), "BlastObserver"));
            connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), this,
                    CommonListenerCookie.createInitial(getGameProfile(), false)) {
                @Override public void send(Packet<?> packet) { packets.add(packet); }
            };
        }

        void observe(Runnable action) {
            var players = serverLevel().players();
            players.add(this);
            try { action.run(); } finally { players.remove(this); }
        }
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_look_target")
    public static void debugBlastUsesLookHitAndGroundSnap(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var feet = test.absolutePos(new BlockPos(20, 35, 35));
        var player = new ParticleObserver(level);
        player.moveTo(Vec3.atBottomCenterOf(feet));
        player.setYRot(-90);
        player.setYHeadRot(-90);
        player.setXRot(0);
        var source = player.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        var commands = level.getServer().getCommands().getDispatcher();
        var events = new ArrayList<StrikeDestructionEvent>();
        Consumer<StrikeDestructionEvent> listener = events::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        try {
            var wall = feet.east(17).above();
            set(level, wall, Blocks.STONE);
            commands.execute("cbcstratagems debug impactfx 380mm", source);
            commands.execute("cbcstratagems debug blast 380mm", source);
            var hit = events.getLast().center();
            test.assertTrue(Math.abs(hit.x - wall.getX()) < .001 && Math.abs(hit.y - player.getEyeY()) < .001,
                    "look ray struck the wall face");
            var end = player.pick(HEAVY.ring * 1.8, 1, false);
            test.assertTrue(end.getType() == net.minecraft.world.phys.HitResult.Type.MISS, "clear horizontal look ray");
            var floor = BlockPos.containing(end.getLocation()).below(7);
            set(level, floor, Blocks.DIRT);
            commands.execute("cbcstratagems debug blast 380mm", source);
            var expected = new Vec3(end.getLocation().x, floor.getY() + 1, end.getLocation().z);
            test.assertTrue(events.getLast().center().distanceToSqr(expected) < 1.e-8, "miss snapped down onto ground");
        } finally { NeoForge.EVENT_BUS.unregister(listener); }
        NuclearDestructionGameTests.succeedWhenIdle(test);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_particles")
    public static void conventionalDetonationPackets(GameTestHelper test) {
        var level = test.getLevel();
        var top = test.absolutePos(new BlockPos(60, 24, 36));
        var observer = new ParticleObserver(level);
        observer.moveTo(Vec3.atCenterOf(top.west(50)));
        for (var preset : List.of(HEAVY, SUPER)) {
            fill(level, top.offset(-26,0,-26), top.offset(26,0,26), Blocks.STONE);
            observer.packets.clear();
            observer.observe(() -> trigger(level, top, preset));
            var packets = observer.packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance)
                    .map(ClientboundLevelParticlesPacket.class::cast).toList();
            test.assertTrue(packets.stream().anyMatch(p -> p.getParticle() == ParticleTypes.EXPLOSION_EMITTER
                            && p.getX() == top.getX() + .5)
                    && packets.stream().anyMatch(p -> p.getParticle() == ParticleTypes.EXPLOSION
                            && Math.abs(p.getX() - top.getX() - .5) > 3), "vanilla center and rim visible beyond 32 blocks");
        }
        NuclearDestructionGameTests.succeedWhenIdle(test);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_craters")
    public static void pureCraterGeometryAndLoot(GameTestHelper test) {
        double original = ModConfigs.destructionDropChance();
        try {
            ModConfigs.DESTRUCTION_DROP_CHANCE.set(1.0);
            int[] small = measureGroundCrater(test, test.absolutePos(new BlockPos(28, 22, 34)), HEAVY);
            int[] large = measureGroundCrater(test, test.absolutePos(new BlockPos(89, 22, 38)), SUPER);
            test.assertTrue(large[0] > small[0] * 1.5 && large[1] > small[1] + 1, "500kg wider and deeper");
        } finally {
            ModConfigs.DESTRUCTION_DROP_CHANCE.set(original);
        }
        test.succeed();
    }

    private static int[] measureGroundCrater(GameTestHelper test, BlockPos top, StrikeImpactVfxPreset preset) {
        var level = test.getLevel();
        boolean big = preset == SUPER;
        int reach = big ? 35 : 16;
        int thickness = big ? 18 : 12;
        fill(level, top.offset(-reach, -thickness, -reach), top.offset(reach, 0, reach), Blocks.STONE_BRICKS);
        BlockPos shield = top.east(2), unbreakable = top.west(2);
        set(level, shield, Blocks.BARRIER);
        set(level, unbreakable, Blocks.BEDROCK);
        // The chest's synchronous onRemove inventory drops share the same stack cap as block loot.
        set(level, top.north(), Blocks.CHEST);
        var chest = (ChestBlockEntity) level.getBlockEntity(top.north());
        for (int slot = 0; slot < chest.getContainerSize(); slot++) chest.setItem(slot, Items.BRICK.getDefaultInstance());
        double rc = triggerEvent(level, center(top), preset).craterRadius();
        test.assertTrue(level.getBlockState(shield).is(Blocks.BARRIER) && level.getBlockState(unbreakable).is(Blocks.BEDROCK),
                "both immune blocks survive");
        test.assertTrue(level.getBlockState(top.east(4).below()).is(Blocks.STONE_BRICKS), "hard cover casts a shadow");
        int depth = 0, radius = 0, excavated = 0, weathered = 0;
        for (BlockPos pos : BlockPos.betweenClosed(top.offset(-reach, -thickness, -reach), top.offset(reach, 3, reach))) {
            var state = level.getBlockState(pos);
            if (state.isAir() && pos.getY() <= top.getY()) {
                excavated++;
                if (pos.getZ() == top.getZ() && pos.getX() == top.getX()) depth++;
                if (pos.getY() == top.getY()) radius = Math.max(radius, (int) Math.hypot(pos.getX() - top.getX(), pos.getZ() - top.getZ()));
            } else if (pos.getY() <= top.getY() && (state.is(Blocks.CRACKED_STONE_BRICKS)
                    || state.is(Blocks.STONE) || state.is(Blocks.COBBLESTONE))) {
                weathered++;
            } else {
                test.assertTrue(pos.getY() > top.getY() ? state.isAir()
                                : state.is(Blocks.STONE_BRICKS) || pos.equals(shield) || pos.equals(unbreakable),
                        "unexpected " + state + " at " + pos + " relative to " + preset + " surface " + pos.subtract(top));
            }
        }
        test.assertTrue(weathered > 0, preset + " transforms surviving stone bricks");
        int drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(top).inflate(reach)).size();
        test.assertTrue(depth >= rc * .22 && depth <= rc * .52
                && radius + 1 >= rc * .45 && radius <= rc, "instant stone crater r=" + radius + " d=" + depth);
        test.assertTrue(drops > 0 && drops <= (big ? 64 : 48) && excavated > drops * 5,
                "stack cap: " + drops + " drops for " + excavated + " blocks");
        return new int[]{radius, depth};
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_weathering")
    public static void nuclearCoresPreserveSurvivingWallMaterial(GameTestHelper test) {
        var level = test.getLevel();
        var top = test.absolutePos(new BlockPos(55, 25, 36));
        var low = top.offset(-26, -16, -26);
        var high = top.offset(26, 0, 26);
        for (var preset : List.of(StrikeImpactVfxPreset.FISSION, StrikeImpactVfxPreset.FUSION)) {
            // The test datapack gives this block a guaranteed CBC transformation.
            fill(level, low, high, Blocks.POLISHED_BASALT);
            var blast = new NuclearDestruction(level, center(top), preset, null, null,
                    level.getGameTime() - 500, 721, .25);
            try {
                blast.impact(3000);
                while (blast.ready(500)) blast.advance(64, 512);
                test.assertTrue(blast.finished() && level.isEmptyBlock(top), preset + " excavated the pad");
                int retained = 0;
                for (var p : BlockPos.betweenClosed(low, high)) {
                    var state = level.getBlockState(p);
                    if (state.isAir()) continue;
                    test.assertTrue(state.is(Blocks.POLISHED_BASALT), preset + " altered the surviving pad at " + p);
                    retained++;
                }
                test.assertTrue(retained > 0, preset + " left surviving walls");
            } finally {
                blast.close();
            }
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_soil")
    public static void surfaceSoilPenetration(GameTestHelper test) {
        var level = test.getLevel();
        for (var preset : List.of(HEAVY, SUPER)) {
            boolean big = preset == SUPER;
            BlockPos top = test.absolutePos(new BlockPos(big ? 88 : 28, 30, 36));
            int edge = big ? 35 : 16;
            fill(level, top.offset(-edge, -29, -edge), top.offset(edge, -1, edge), Blocks.DIRT);
            fill(level, top.offset(-edge, 0, -edge), top.offset(edge, 0, edge), Blocks.GRASS_BLOCK);
            double radius = triggerEvent(level, center(top), preset).craterRadius();
            int depth = 0;
            while (depth <= 29 && level.isEmptyBlock(top.below(depth))) depth++;
            int width = 0;
            for (var face : Direction.Plane.HORIZONTAL) {
                int run = 0;
                while (run < edge && level.isEmptyBlock(top.relative(face, run + 1))) run++;
                width = Math.max(width, run);
            }
            test.assertTrue(depth >= (big ? 18 : 7) && depth <= (big ? 30 : 15)
                            && width >= radius * .68 && width <= radius,
                    preset + " dirt crater has surface reach " + width + " and depth " + depth + " at Rc=" + radius);
        }
        // Replay identical rays on the same flat bed so radius, orientation and shields cannot
        // account for the material differences. Surface area includes the entire irregular rim.
        BlockPos bed = test.absolutePos(new BlockPos(55, 32, 38));
        for (int radius : new int[]{12, 29}) {
            int[] soil = measureMaterial(test, bed, Blocks.DIRT, radius, 721);
            int[] wood = measureMaterial(test, bed, Blocks.OAK_PLANKS, radius, 721);
            int[] stone = measureMaterial(test, bed, Blocks.STONE, radius, 721);
            int[] obsidian = measureMaterial(test, bed, Blocks.OBSIDIAN, radius, 721);
            test.assertTrue(soil[0] >= 1.5 * stone[0] && soil[1] >= 2 * stone[1]
                            && soil[0] > wood[0] && wood[0] > stone[0] && soil[1] > wood[1] && wood[1] > stone[1],
                    "depth/area at Rc=" + radius + " dirt " + Arrays.toString(soil)
                            + ", planks " + Arrays.toString(wood) + ", stone " + Arrays.toString(stone));
            test.assertTrue(obsidian[1] == 0, "grazing rays fractured the obsidian bed");
            CBCStratagems.LOGGER.info("Crater depth/area Rc={} dirt {} planks {} stone {} obsidian {}",
                    radius, Arrays.toString(soil), Arrays.toString(wood), Arrays.toString(stone), Arrays.toString(obsidian));
            measureMaterial(test, bed, Blocks.DIRT, radius, 1531);
            measureMaterial(test, bed, Blocks.DIRT, radius, 9843);
        }
        test.succeed();
    }

    private static int[] measureMaterial(GameTestHelper test, BlockPos top, Block material, int radius, long seed) {
        var level = test.getLevel();
        fill(level, top.offset(-radius, -radius, -radius), top.offset(radius, 0, radius), material);
        Vec3 center = center(top);
        var context = new Explosion(level, null, center.x, center.y, center.z, radius, false,
                Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(seed), 0, 0);
        new CraterExcavation(blocks, center, radius, seed).carve(null);
        int depth = 0, area = 0, asymmetric = 0;
        while (depth <= radius && level.isEmptyBlock(top.below(depth))) depth++;
        for (var pos : BlockPos.betweenClosed(top.offset(-radius, 0, -radius), top.offset(radius, 0, radius))) {
            if (!level.isEmptyBlock(pos)) continue;
            area++;
            if (!level.isEmptyBlock(top.subtract(pos.subtract(top)))) asymmetric++;
        }
        if (material == Blocks.DIRT) {
            // A disk (even off-center) cuts each row and column in one run. An additional
            // air run in a scanline measures a re-entrant notch independently of asymmetry.
            int notches = 0;
            for (Direction along : List.of(Direction.EAST, Direction.SOUTH)) {
                for (int row = -radius; row <= radius; row++) {
                    boolean inside = false, crossed = false;
                    var start = top.relative(along.getClockWise(), row);
                    for (int n = -radius; n <= radius; n++) {
                        boolean open = level.isEmptyBlock(start.relative(along, n));
                        if (open && !inside && crossed) notches++;
                        crossed |= open;
                        inside = open;
                    }
                }
            }
            CBCStratagems.LOGGER.info("Soil rim Rc={} seed={} re-entrant scanline runs={}", radius, seed, notches);
            test.assertTrue(notches >= 2, "soil rim has too few re-entrant notches: " + notches);
            for (var p : BlockPos.betweenClosed(top.offset(-radius, -radius, -radius), top.offset(radius, 0, radius))) {
                if (level.isEmptyBlock(p) || !level.isEmptyBlock(p.above())) continue;
                int tip = 0;
                var cell = p.immutable();
                while (!level.isEmptyBlock(cell) && level.isEmptyBlock(cell.north()) && level.isEmptyBlock(cell.south())
                        && level.isEmptyBlock(cell.east()) && level.isEmptyBlock(cell.west())) {
                    tip++;
                    cell = cell.below();
                }
                test.assertTrue(tip == 0 || !level.isEmptyBlock(cell), "detached soil at " + p.subtract(top));
                test.assertTrue(tip <= 2, "thin soil spike of height " + tip + " at " + p.subtract(top));
            }
            int maxDifference = 0;
            for (var pos : BlockPos.betweenClosed(top.offset(-radius, 0, 0), top.offset(radius, 0, radius))) {
                var opposite = top.subtract(pos.subtract(top));
                int here = 0, there = 0;
                while (here <= radius && level.isEmptyBlock(pos.below(here))) here++;
                while (there <= radius && level.isEmptyBlock(opposite.below(there))) there++;
                maxDifference = Math.max(maxDifference, Math.abs(here - there));
            }
            test.assertTrue(maxDifference >= 2, "soil walls differ by at least two blocks across the center");
        }
        if (material == Blocks.STONE) test.assertTrue(asymmetric >= radius,
                "stone rim lacks opposite-direction variation at Rc=" + radius + ", unmatched cells=" + asymmetric);
        return new int[]{depth, area};
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_airburst")
    public static void airburstCarvesTowerAndCastsHardShadows(GameTestHelper test) {
        var level = test.getLevel();
        var burst = test.absolutePos(new BlockPos(38, 38, 38));
        var open = new ConventionalDestruction(level, Vec3.atCenterOf(burst), SUPER, null, null);
        int rim = (int) (.95 * open.radius);
        // A thin, suspended shell samples all octants without intervening cover.
        var shell = new ArrayList<BlockPos>();
        for (var p : BlockPos.betweenClosed(burst.offset(-rim, -rim, -rim), burst.offset(rim, rim, rim))) {
            double distance = Math.sqrt(p.distSqr(burst));
            if (distance >= rim - .6 && distance <= rim) {
                set(level, p, Blocks.STONE);
                shell.add(p.immutable());
            }
        }
        open.impact();
        open.close();
        for (var p : shell) {
            test.assertTrue(level.isEmptyBlock(p), "suspended shell at " + p.subtract(burst) + ", Rc=" + open.radius);
        }

        var origin = burst.east(51);
        var blast = new ConventionalDestruction(level, Vec3.atCenterOf(origin), SUPER, null, null);
        int height = (int) (.9 * blast.radius);
        fill(level, origin.offset(-1, 0, -2), origin.offset(1, height, -2), Blocks.STONE);
        for (int sign : new int[]{-1, 1}) {
            fill(level, origin.offset(sign * 3, -1, -1), origin.offset(sign * 3, 1, 1),
                    sign < 0 ? Blocks.BEDROCK : Blocks.BARRIER);
            set(level, origin.offset(sign * 7, 0, 0), Blocks.STONE);
            set(level, origin.offset(sign * 7, 0, 6), Blocks.STONE);
        }
        fill(level, origin.offset(-2, -2, 3), origin.offset(2, 2, 3), Blocks.OBSIDIAN);
        set(level, origin.south(7), Blocks.OAK_PLANKS);
        blast.impact();
        blast.close();
        test.assertTrue(level.getBlockState(origin.south(3)).is(Blocks.OBSIDIAN)
                && level.getBlockState(origin.south(7)).is(Blocks.OAK_PLANKS), "obsidian protects the block behind it");
        for (int y = 0; y <= height; y++) {
            boolean cleared = false;
            for (int x = -1; x <= 1; x++) cleared |= level.isEmptyBlock(origin.offset(x, y, -2));
            test.assertTrue(cleared, "continuous wall excavation at height " + y);
        }
        for (int sign : new int[]{-1, 1}) {
            test.assertTrue(level.getBlockState(origin.offset(sign * 3, 0, 0)).is(sign < 0 ? Blocks.BEDROCK : Blocks.BARRIER)
                    && level.getBlockState(origin.offset(sign * 7, 0, 0)).is(Blocks.STONE)
                    && level.isEmptyBlock(origin.offset(sign * 7, 0, 6)), "directional shadow from immune panel " + sign);
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_cavity")
    public static void buriedStoneCavityIsSphericalAndConnected(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(57, 23, 37));
        int edge = 20;
        BlockPos low = origin.offset(-edge, -edge, -edge), high = origin.offset(edge, edge, edge);
        fill(level, low, high, Blocks.STONE);
        double radius = triggerEvent(level, Vec3.atCenterOf(origin), SUPER).craterRadius();
        int shortest = edge, longest = 0;
        for (var face : Direction.values()) {
            int reach = 0;
            while (reach < edge && level.isEmptyBlock(origin.relative(face, reach + 1))) reach++;
            shortest = Math.min(shortest, reach);
            longest = Math.max(longest, reach);
        }
        // Reach counts whole voxel centers; stone resistance and 3D lobes yield a rougher rock cavity.
        test.assertTrue(shortest + .5 >= radius * .22 && longest <= radius * .54 && longest - shortest <= 6,
                "six stone radii span " + shortest + ".." + longest + " at Rc=" + radius);
        var cavity = new HashSet<BlockPos>();
        for (var p : BlockPos.betweenClosed(low, high)) {
            if (level.isEmptyBlock(p)) cavity.add(p.immutable());
            else test.assertTrue(p.distSqr(origin) > Math.pow(radius * .20, 2), "solid island in cavity at " + p.subtract(origin));
        }
        // Check the rim as well as the central volume for single floating stone blocks.
        for (var p : cavity) {
            var above = p.above();
            if (cavity.contains(above)) continue;
            test.assertTrue(!cavity.contains(above.above()) || !cavity.contains(above.north()) || !cavity.contains(above.south())
                    || !cavity.contains(above.east()) || !cavity.contains(above.west()), "floating stone at " + above.subtract(origin));
        }
        var queue = new ArrayDeque<BlockPos>();
        queue.add(origin);
        cavity.remove(origin);
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            for (var face : Direction.values()) {
                var neighbor = p.relative(face);
                if (cavity.remove(neighbor)) queue.addLast(neighbor);
            }
        }
        test.assertTrue(cavity.isEmpty(), "disconnected excavated cells: " + cavity.size());
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_wave_caps")
    public static void superHeavyOuterWaveVisitsSphericalCaps(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(52, 42, 36));
        int start = level.getServer().getTickCount();
        var blast = new ConventionalDestruction(level, Vec3.atCenterOf(origin), SUPER, null, null);
        try {
            double rc = blast.radius;
            test.assertTrue(rc >= 26.91 && rc < 31.05 && Math.abs(blast.outerRadius() - 1.25 * rc) < 1.e-6,
                    "500kg core and outer radius");
            int first = (int) rc + 1;
            var glass = origin.above(first);
            var leaves = origin.offset(2, first, 2);
            var lower = origin.below(first);
            var outside = origin.east((int) blast.outerRadius() + 1);
            var buried = origin.west(first);
            var core = origin.north((int) (.8 * rc));
            fill(level, origin, glass.below(), Blocks.STONE_BRICKS);
            set(level, glass, Blocks.GLASS);
            set(level, lower, Blocks.GLASS);
            level.setBlock(leaves, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), FLAGS);
            set(level, outside, Blocks.GLASS);
            set(level, buried, Blocks.GLASS);
            set(level, core, Blocks.GLASS);
            fill(level, buried.above(), buried.above(4), Blocks.DIRT);
            var besideEdge = cow(level, Vec3.atCenterOf(origin).add(rc * 1.225, 0, 1));
            var beyondEdge = cow(level, Vec3.atCenterOf(origin).add(rc * 1.26, 0, 1));
            blast.impact();
            test.assertTrue(level.isEmptyBlock(core) && level.getBlockState(glass).is(Blocks.GLASS)
                    && level.getBlockState(leaves).is(Blocks.OAK_LEAVES) && level.getBlockState(lower).is(Blocks.GLASS),
                    "initial states: core=" + level.getBlockState(core) + ", caps=" + level.getBlockState(glass)
                            + ", " + level.getBlockState(leaves) + ", " + level.getBlockState(lower));
            // Reproduce the native stone-bricks -> stone outcome even when CBC rolled cracked bricks.
            set(level, glass.below(2), Blocks.STONE);
            for (int step = 1; step <= 5; step++) {
                test.assertTrue(!blast.finished() && !blast.ready(start + step - 1) && blast.ready(start + step),
                        "shell opens on tick " + step);
                test.assertTrue(besideEdge.getHealth() == 200, "edge entity waits for the fifth shell");
                blast.advance(Integer.MAX_VALUE, Integer.MAX_VALUE);
            }
            test.assertTrue(besideEdge.getHealth() < 200 && beyondEdge.getHealth() == 200,
                    "entity contact ends at the compact outer radius");
            test.assertTrue(blast.finished() && level.isEmptyBlock(glass) && level.isEmptyBlock(leaves)
                    && level.isEmptyBlock(lower), "five shells clear upper and lower caps");
            test.assertTrue(level.getBlockState(outside).is(Blocks.GLASS) && level.getBlockState(buried).is(Blocks.GLASS),
                    "glass beyond the wave and under natural terrain survived");
        } finally {
            blast.close();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_boundary")
    public static void boundaryWakesSandAndWater(GameTestHelper test) {
        var level = test.getLevel();
        var top = test.absolutePos(new BlockPos(40, 15, 35));
        var blast = new ConventionalDestruction(level, Vec3.atCenterOf(top), HEAVY, null, null);
        // Both fixtures sit just outside the sphere with a one-block support just inside it.
        BlockPos sand = top.above(1 + (int) blast.radius);
        BlockPos water = top.east(5).above(1 + (int) Math.sqrt(blast.radius * blast.radius - 25));
        set(level, sand.below(), Blocks.STONE);
        set(level, sand, Blocks.SAND);
        for (var face : Direction.Plane.HORIZONTAL) set(level, water.relative(face), Blocks.STONE);
        set(level, water.below(), Blocks.STONE);
        set(level, water, Blocks.WATER);
        test.runAfterDelay(10, () -> {
            test.assertTrue(!level.getBlockTicks().hasScheduledTick(sand, Blocks.SAND), "sand initially settled");
            blast.impact();
            blast.close();
            test.assertTrue(level.getBlockState(sand.below()).isAir() && level.getBlockState(water.below()).isAir(), "support cleared");
            test.assertTrue(level.getBlockTicks().hasScheduledTick(sand, Blocks.SAND), "exposed sand rescheduled");
            test.assertTrue(level.getFluidTicks().hasScheduledTick(water, net.minecraft.world.level.material.Fluids.WATER), "water rescheduled");
        });
        test.runAfterDelay(25, () -> {
            test.assertTrue(!level.getBlockState(sand).is(Blocks.SAND) && !level.getFluidState(water.below()).isEmpty(), "sand fell and water flowed");
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_cover")
    public static void heavySingleStageImpact(GameTestHelper test) {
        var level = test.getLevel();
        var top = test.absolutePos(new BlockPos(40, 14, 36));
        fill(level, top.offset(-13, -1, -4), top.offset(13, 0, 4), Blocks.STONE);
        Vec3 center = center(top).subtract(0, .2, 0);
        Cow exposed = cow(level, center(top).add(-7, 0, 0)), covered = cow(level, center(top).add(7, 0, 0));
        double distance = exposed.getBoundingBox().getCenter().distanceTo(center);
        double halfHeight = exposed.getBoundingBox().getYsize() / 2;
        Cow overhead = cow(level, center.add(0, distance - halfHeight, 0));
        Cow outer = cow(level, center(top).add(0, 0, 17));
        double outerDistance = outer.getBoundingBox().getCenter().distanceTo(center);
        Cow highOuter = cow(level, center.add(0, outerDistance - halfHeight, 0));
        var glass = top.west(16).above();
        var trunk = top.offset(3, 1, 4);
        var crown = trunk.above(16);
        set(level, glass, Blocks.GLASS);
        fill(level, trunk, crown.below(), Blocks.OAK_LOG);
        level.setBlock(crown, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), FLAGS);
        fill(level, top.offset(3, 1, -3), top.offset(5, 5, 3), Blocks.STONE_BRICKS);
        double radius;
        boolean previous = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
        try {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(true);
            var event = triggerEvent(level, center, HEAVY);
            radius = event.craterRadius();
            test.assertTrue(radius >= 11.385 && radius < 13.455 && event.outerRadius() == radius, "380mm terrain radius");
        } finally {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(previous);
        }
        float full = 200 - exposed.getHealth(), shielded = 200 - covered.getHealth();
        double expected = 60 * Math.pow(1 - distance / (2 * radius), 2);
        test.assertTrue(Math.abs(full - expected) < .001 && Math.abs(200 - overhead.getHealth() - expected) < .001,
                "open horizontal and vertical damage at distance " + distance + ": " + full + ", " + (200 - overhead.getHealth()));
        test.assertTrue(Math.abs(shielded / full - .3) < .001, "cover damage " + shielded + " vs " + full);
        test.assertTrue(exposed.getDeltaMovement().x < 0 && exposed.getDeltaMovement().y > 0, "radial core impulse");
        double outerDamage = 60 * Math.pow(1 - outerDistance / (2 * radius), 2);
        test.assertTrue(Math.abs(200 - outer.getHealth() - outerDamage) < .001
                && Math.abs(200 - highOuter.getHealth() - outerDamage) < .001 && outer.getDeltaMovement().z > 0,
                "outer entities receive distance-scaled damage and knockback at ignition");
        test.assertTrue(level.isEmptyBlock(top) && level.isEmptyBlock(trunk)
                && StrikeDestructionManager.activeTasks(level) == 0, "core carved and task closed on impact");
        test.runAfterDelay(12, () -> {
            test.assertTrue(level.getBlockState(glass).is(Blocks.GLASS) && level.getBlockState(crown).is(Blocks.OAK_LEAVES),
                    "glass outside the core and the crown above the cut trunk survive");
            test.succeed();
        });
    }

    private static Cow cow(ServerLevel level, Vec3 pos) {
        var cow = EntityType.COW.create(level);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.moveTo(pos);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        cow.setHealth(200);
        level.addFreshEntity(cow);
        return cow;
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_budget", timeoutTicks = 220)
    public static void fairBudgetAndWaveMaterials(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(30, 13, 36));
        // A previous batch can leave a high stone roof over only one wave's starting rows.
        int terrain = highestSurface(level, anchor.offset(-25, 0, -25), anchor.offset(62 + 25, 0, 25));
        var left = anchor.atY(Math.max(anchor.getY(), terrain + 25));
        var right = left.east(62);
        List<BlockPos> origins = List.of(left, right);
        var glass = new ArrayList<List<BlockPos>>();
        var leaves = new ArrayList<List<BlockPos>>();
        double[] radii = new double[2];
        // Place each ring after its radius is sampled and before the core takes its snapshot.
        Consumer<StrikeDestructionEvent> prepareRing = event -> {
            int i = glass.size();
            var origin = origins.get(i);
            double rc = event.craterRadius();
            radii[i] = rc;
            test.assertTrue(Math.abs(event.outerRadius() - 1.25 * rc) < 1.e-6, "published outer radius");
            var panes = new ArrayList<BlockPos>();
            var foliage = new ArrayList<BlockPos>();
            for (var p : BlockPos.betweenClosed(origin.offset(-25, 0, -25), origin.offset(25, 0, 25))) {
                double r = Math.sqrt(p.distSqr(origin));
                if (r <= rc || r > 1.32 * rc) continue;
                set(level, p.below(), Blocks.STONE);
                set(level, p, Blocks.RED_STAINED_GLASS);
                level.setBlock(p.above(), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), FLAGS);
                panes.add(p.immutable());
                foliage.add(p.above());
            }
            glass.add(panes);
            leaves.add(foliage);
        };
        int previous = ModConfigs.destructionMaxBlocksPerTick();
        double previousScale = ModConfigs.destructionRadiusMultiplier();
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, prepareRing);
        try {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(.56);
            origins.forEach(pos -> trigger(level, pos, SUPER));
        } finally {
            NeoForge.EVENT_BUS.unregister(prepareRing);
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(previousScale);
        }
        ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(250);
        int[] last = new int[2];
        AtomicInteger maxChanges = new AtomicInteger(), progressTicks = new AtomicInteger();
        var firstProgress = new int[2];
        for (int tick = 1; tick <= 155; tick++) {
            int age = tick;
            test.runAfterDelay(age, () -> {
                int delta = 0;
                for (int i = 0; i < 2; i++) {
                    int gone = air(level, glass.get(i)) + air(level, leaves.get(i));
                    if (gone > 0 && firstProgress[i] == 0) firstProgress[i] = age;
                    delta += gone - last[i];
                    last[i] = gone;
                }
                if (delta > 0) progressTicks.incrementAndGet();
                maxChanges.accumulateAndGet(delta, Math::max);
            });
        }
        test.runAfterDelay(156, () -> {
            try {
                test.assertTrue(maxChanges.get() <= 250, "maximum combined wave edits per tick: " + maxChanges.get());
                test.assertTrue(progressTicks.get() > 4 && firstProgress[0] > 0 && firstProgress[1] > 0 && Math.abs(firstProgress[0] - firstProgress[1]) <= 2,
                        "both tasks made early progress across multiple ticks: " + Arrays.toString(firstProgress));
                for (int i = 0; i < 2; i++) {
                    int index = i;
                    var outerGlass = glass.get(i).stream().filter(p -> p.distSqr(origins.get(index)) > Math.pow(1.15 * radii[index], 2)).toList();
                    var outerLeaves = outerGlass.stream().map(BlockPos::above).toList();
                    test.assertTrue(air(level, outerGlass) > 0 && air(level, outerGlass) < outerGlass.size()
                            && air(level, outerLeaves) > 0, "outer glass/foliage thinned");
                    test.assertTrue(glass.get(i).stream().allMatch(p -> level.getBlockState(p.below()).is(Blocks.STONE)), "stone base intact");
                }
                test.assertTrue(StrikeDestructionManager.activeTasks(level) == 0, "completed waves released");
            } finally {
                ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(previous);
            }
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_instant_budget")
    public static void instantCoreSpendsWaveAllowance(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos ring = test.absolutePos(new BlockPos(28, 14, 35)), core = ring.east(68);
        fill(level, core.offset(-6, -6, -6), core.offset(6, 0, 6), Blocks.STONE);
        fill(level, ring.east(27), ring.east(32), Blocks.GLASS);
        double radius = triggerEvent(level, Vec3.atCenterOf(ring), SUPER).craterRadius();
        BlockPos firstShell = ring.east((int) radius + 1);
        int previous = ModConfigs.destructionMaxBlocksPerTick();
        test.runAfterDelay(1, () -> {
            ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(250);
            trigger(level, core, HEAVY);
        });
        test.runAfterDelay(2, () -> {
            ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(previous);
            test.assertTrue(level.getBlockState(firstShell).is(Blocks.GLASS), "over-budget core deferred a ready wave");
        });
        test.runAfterDelay(6, () -> {
            test.assertTrue(level.getBlockState(firstShell).isAir(), "ready wave resumed after the core tick");
            test.succeed();
        });
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strike_unloaded")
    public static void unloadedChunksStayAbsent(GameTestHelper test) {
        var level = test.getLevel();
        var chunks = level.getChunkSource();
        int cx = test.absolutePos(BlockPos.ZERO).getX() >> 4, cz = test.absolutePos(BlockPos.ZERO).getZ() >> 4;
        while (chunks.getChunkNow(cx + 1, cz) != null) cx++;
        final int absent = cx + 1;
        trigger(level, new BlockPos((absent << 4) - 2, level.getSeaLevel(), (cz << 4) + 8), SUPER);
        test.assertTrue(chunks.getChunkNow(absent, cz) == null, "instant carve did not acquire neighbor");
        test.runAfterDelay(50, () -> {
            test.assertTrue(chunks.getChunkNow(absent, cz) == null && StrikeDestructionManager.activeTasks(level) == 0,
                    "scheduled wave completed without acquiring neighbor");
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_latency", timeoutTicks = 120)
    public static void barrageLatency(GameTestHelper test) {
        var level = test.getLevel();
        test.assertTrue(level.tickRateManager().tickrate() == 20 && ModConfigs.destructionPowerMultiplier() == 1
                && ModConfigs.destructionRadiusMultiplier() == 1, "benchmark requires 20 TPS and default multipliers");
        var bomb = test.absolutePos(new BlockPos(30, 14, 38));
        var barrage = List.of(bomb.offset(46, 0, -17), bomb.offset(46, 0, 17), bomb.offset(77, 0, -17), bomb.offset(77, 0, 17));
        fill(level, bomb.offset(-28, -15, -28), bomb.offset(28, 0, 28), Blocks.STONE);
        for (var p : barrage) fill(level, p.offset(-15, -10, -15), p.offset(15, 0, 15), Blocks.STONE);
        var start = new AtomicLong();
        var count = new AtomicInteger();
        long[] ticks = new long[40];
        var cadence = new BenchmarkClock();
        int[] workDone = {-1};
        Consumer<ServerTickEvent.Pre> pre = e -> start.set(System.nanoTime());
        Consumer<ServerTickEvent.Post> post = e -> {
            if (start.get() == 0) return;
            int i = count.getAndIncrement();
            if (i < ticks.length) {
                ticks[i] = System.nanoTime() - start.get();
                cadence.afterTick(e.getServer(), start.get());
            }
            // Sample 2 is the bomb, sample 5 adds the barrage. Measure age from the first impact.
            if (i >= 5 && workDone[0] < 0 && StrikeDestructionManager.activeTasks(level) == 0) workDone[0] = i - 2;
        };
        test.runAfterDelay(9, () -> {
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerTickEvent.Pre.class, pre);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, post);
        });
        long[] core = new long[2];
        test.runAfterDelay(12, () -> {
            long begin = System.nanoTime();
            trigger(level, bomb, SUPER);
            core[0] = System.nanoTime() - begin;
        });
        test.runAfterDelay(15, () -> {
            long begin = System.nanoTime();
            barrage.forEach(p -> trigger(level, p, HEAVY));
            core[1] = System.nanoTime() - begin;
        });
        test.runAfterDelay(51, () -> {
            NeoForge.EVENT_BUS.unregister(pre);
            NeoForge.EVENT_BUS.unregister(post);
            double tps = cadence.measuredTps();
            CBCStratagems.LOGGER.info("Measured cadence barrage {} TPS", tps);
            test.assertTrue(tps >= 19 && tps <= 20.5, "wall-clock benchmark cadence " + tps);
            long bombTick = ticks[2], barrageTick = ticks[5];
            Arrays.sort(ticks);
            CBCStratagems.LOGGER.info("Strike benchmark (ms), 500kg core {} / tick {}, four 380mm cores {} / tick {}, 40 ticks p50 {} p95 {} p99.9 {} max {} workDone {}",
                    ms(core[0]), ms(bombTick), ms(core[1]), ms(barrageTick), ms(ticks[19]), ms(ticks[37]),
                    ms(ticks[39]), ms(ticks[39]), workDone[0]);
            test.assertTrue(count.get() >= ticks.length && ticks[0] > 0 && ticks[39] < 35_000_000L,
                    "40 whole server ticks under 35 ms, worst " + ms(ticks[39]));
            test.assertTrue(core[0] > 0 && core[1] > 0 && workDone[0] >= 3 && StrikeDestructionManager.activeTasks(level) == 0, "timed all strikes through completion");
            test.succeed();
        });
    }

    private static double ms(long nanos) { return Math.round(nanos / 1000.0) / 1000.0; }

    private static int air(ServerLevel level, List<BlockPos> positions) {
        int count = 0;
        for (var p : positions) if (level.getBlockState(p).isAir()) count++;
        return count;
    }

    static int highestSurface(ServerLevel level, BlockPos from, BlockPos to) {
        int highest = level.getMinBuildHeight();
        for (var column : BlockPos.betweenClosed(from, to)) {
            highest = Math.max(highest, level.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()));
        }
        return highest;
    }

    private static Vec3 center(BlockPos top) { return Vec3.atBottomCenterOf(top.above()); }

    private static StrikeDestructionEvent triggerEvent(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset) {
        var events = new ArrayList<StrikeDestructionEvent>();
        Consumer<StrikeDestructionEvent> listener = events::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        try {
            StrikeDestructionManager.trigger(level, center, preset, null, null);
            return events.getFirst();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    private static void trigger(ServerLevel level, BlockPos top, StrikeImpactVfxPreset preset) {
        StrikeDestructionManager.trigger(level, center(top), preset, null, null);
    }

    private static void fill(ServerLevel level, BlockPos min, BlockPos max, Block block) {
        for (var p : BlockPos.betweenClosed(min, max)) set(level, p, block);
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), FLAGS);
    }
}
