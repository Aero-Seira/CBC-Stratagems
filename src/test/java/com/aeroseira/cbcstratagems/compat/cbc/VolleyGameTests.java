package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemOriginLock;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import rbasamoyai.createbigcannons.config.CBCConfigs;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public final class VolleyGameTests {
    private static final String EMPTY = "bastion/mobs/empty";
    private static final ResourceLocation TIP = ResourceLocation.parse("createbigcannons:tracer_tip");
    private static final StratagemLaunchSpec GLIDE = new StratagemLaunchSpec(16, 0, 2, 0,
            StratagemMotionMode.GLIDE, false, true, StratagemImpactEffect.SPARKS);

    private static StratagemProjectileStackSpec ammo(String name) {
        return new StratagemProjectileStackSpec(ResourceLocation.fromNamespaceAndPath("createbigcannons", name),
                1, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static StratagemDefinition definition(StratagemFireEntry volley) {
        var id = CBCStratagems.id("debug_test");
        return new StratagemDefinition(id, Component.literal("Test"), id, List.of(StratagemCommand.UP),
                0, 0, new StratagemFirePlan(List.of(volley)));
    }

    @GameTest(template = EMPTY)
    public static void tracerAndSubTickVolley(GameTestHelper test) {
        var path = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"vector_path","end_offset_x":8,"path_speed":20}
                """)).getOrThrow();
        var trajectory = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"mode":"fixed","spawn_distance":0}
                """)).getOrThrow();
        var round = ammo("ap_autocannon_round");
        test.assertTrue(CbcProjectileCatalog.tracerItemIds().equals(List.of(TIP)), "CBC recipe tracer catalog");
        for (var id : List.of(ResourceLocation.withDefaultNamespace("stone"), ResourceLocation.withDefaultNamespace("stick"), TIP)) {
            var stack = new StratagemProjectileStackSpec(round.id(), 1, Optional.empty(),
                    Optional.of(new StratagemProjectileStackSpec.TracerSpec(id)), Optional.empty());
            var volley = new StratagemFireEntry(stack, 0, 4, 0.25, 1, 0, path, trajectory, GLIDE);
            var errors = StratagemValidator.validateDefinitionMessages(definition(volley));
            if (!id.equals(TIP)) {
                test.assertTrue(errors.size() == 1 && errors.getFirst().getString().contains(id.toString()), "reject tracer " + id);
                continue;
            }
            test.assertTrue(errors.isEmpty(), "registered tracer accepted");
            for (double invalid : new double[]{-0.01, 6000.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                test.assertTrue(!StratagemValidator.validateDefinitionMessages(definition(volley.withTiming(0, 1, invalid, 1, 0))).isEmpty(),
                        "reject invalid shot interval " + invalid);
            }

            // Restore a marker with a volley snapshot, then exercise its normal single-tick dispatch.
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), test.getLevel());
            var origin = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(30));
            marker.configure(definition(volley).id(), null, origin, 0);
            var saved = marker.saveWithoutId(new CompoundTag());
            saved.putInt("remaining_ticks", 0);
            saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, definition(volley).firePlan()).getOrThrow());
            marker.load(saved);
            marker.tick();
            var spawn = origin.add(0, GLIDE.spawnHeight(), 0);
            var shots = test.getLevel().getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(spawn, 4, 2, 2));
            test.assertTrue(shots.size() == 4, "four launches in one marker tick");
            shots.sort(Comparator.comparingDouble(AbstractCannonProjectile::getX));
            for (int i = 0; i < shots.size(); i++) {
                var shot = shots.get(i);
                test.assertTrue(shot.position().distanceTo(spawn.add(i * 0.25, 0, 0)) < 1e-8, "fractional path position " + i);
                assertFlags(test, shot, GLIDE);
                shot.discard();
            }
            marker.discard();
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void cbcLaunchModifiers(GameTestHelper test) {
        var origin = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(25));
        var ballistic = new StratagemLaunchSpec(16, 0, 2, 0);
        for (String type : List.of("ap_shot", "ap_autocannon_round")) {
            for (var spec : List.of(ballistic, GLIDE, GLIDE.withModifiers(StratagemMotionMode.GLIDE, false, true, StratagemImpactEffect.NONE))) {
                var shot = launch(test, type, origin, new Vec3(1, 0, 0), spec);
                assertFlags(test, shot, spec);
                var replica = (AbstractCannonProjectile) shot.getType().create(test.getLevel());
                replica.load(shot.saveWithoutId(new CompoundTag()));
                assertFlags(test, replica, spec);
                ((CbcLaunchModifiers) replica).cbcStratagems$apply(StratagemLaunchSpec.DEFAULT);
                var values = shot.getEntityData().getNonDefaultValues();
                if (values != null) {
                    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
                    try {
                        ClientboundSetEntityDataPacket.STREAM_CODEC.encode(buf, new ClientboundSetEntityDataPacket(shot.getId(), values));
                        replica.getEntityData().assignValues(ClientboundSetEntityDataPacket.STREAM_CODEC.decode(buf).packedItems());
                    } finally {
                        buf.release();
                    }
                }
                assertFlags(test, replica, spec);
                shot.tick();
                if (spec.motionMode() == StratagemMotionMode.GLIDE) {
                    test.assertTrue(shot.position().distanceTo(origin.add(2, 0, 0)) < 1e-7, type + " glides on launch vector");
                    var hit = new ClientboundPlayBlockHitEffectPacket(Blocks.STONE.defaultBlockState(), shot.getType(),
                            false, true, 1, 2, 3, -2, 0, 0);
                    var packet = new CbcBlockImpactPacket(hit, spec.impactEffect());
                    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
                    try {
                        CbcBlockImpactPacket.STREAM_CODEC.encode(buf, packet);
                        test.assertTrue(packet.equals(CbcBlockImpactPacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "impact wire round trip");
                    } finally {
                        buf.release();
                    }
                } else {
                    test.assertTrue(shot.getY() < origin.y && shot.getDeltaMovement().y < 0, type + " retains CBC gravity");
                }
                shot.discard();
            }
        }
        verifyGrazingImpact(test, BlockPos.containing(origin));
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void granularPenetration(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos wall = test.absolutePos(BlockPos.ZERO).above(40);
        Vec3 spawn = Vec3.atCenterOf(wall.west(2));
        var base = GLIDE.withLaunchParameters(16, 0, 4, 0);
        var zero = base.withModifiers(StratagemMotionMode.GLIDE, false, false, StratagemImpactEffect.NONE)
                .withBallistics(Optional.of(0F), Optional.empty(), Optional.empty());
        var none = Optional.<Float>empty();
        for (float invalid : new float[]{-0.01F, 128.01F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            var value = Optional.of(invalid);
            for (var spec : List.of(base.withBallistics(value, none, none), base.withBallistics(none, value, none),
                    base.withBallistics(none, none, value))) {
                var entry = new StratagemFireEntry(ammo("ap_shot"), 0, 1, 0, 1, 0, StratagemTargetingSpec.DEFAULT,
                        StratagemTrajectorySpec.DEFAULT, spec);
                test.assertTrue(StratagemValidator.validateDefinitionMessages(definition(entry)).size() == 1, "reject " + spec);
            }
        }

        try {
            for (String type : List.of("ap_shot", "ap_autocannon_round")) {
                level.setBlockAndUpdate(wall, Blocks.IRON_BLOCK.defaultBlockState());
                var shot = reloadProjectile(test, launch(test, type, spawn, new Vec3(1, 0, 0), zero));
                test.assertTrue(shot.getProjectileMass() == 0, type + " mass survives save");
                shot.tick();
                test.assertTrue(Math.abs(shot.getX() - wall.getX()) < 1e-6 && level.getBlockState(wall).is(Blocks.IRON_BLOCK)
                        && shot.massLost == 0, type + " stopped at the first surface");
                shot.tick();
                test.assertTrue(shot.isRemoved() || shot.isInGround(), type + " remains stopped");
                shot.discard();
            }

            // CBC autocannon rounds transfer momentum to the hit block and expire.
            for (float penetration : List.of(0F, 128F)) {
                level.setBlockAndUpdate(wall, Blocks.OBSIDIAN.defaultBlockState());
                var spec = base.withBallistics(Optional.of(64F), Optional.of(penetration), Optional.of(0F));
                var shot = reloadProjectile(test, launch(test, "ap_autocannon_round", spawn, new Vec3(1, 0, 0), spec));
                shot.tick();
                test.assertTrue(level.getBlockState(wall).isAir() == (penetration > 0), "autocannon armor response " + penetration);
                shot.discard();
            }

            float fragile = fireThroughObsidian(test, wall, base, 0, 0, 1);
            float tough = fireThroughObsidian(test, wall, base, 0, 128, 3);
            float boosted = fireThroughObsidian(test, wall, base, 128, 128, 3);
            test.assertTrue(fragile > 0 && boosted > tough, "penetration reduces actual CBC mass loss at equal toughness");
            var ordinary = launch(test, "ap_shot", spawn, new Vec3(1, 0, 0), base);
            test.assertTrue(ordinary.getProjectileMass() == 8, "unmodified AP shot retains CBC mass");
            ordinary.discard();
        } finally {
            for (int i = 0; i < 3; i++) level.removeBlock(wall.east(i), false);
        }
        test.succeed();
    }

    private static float fireThroughObsidian(GameTestHelper test, BlockPos wall, StratagemLaunchSpec base,
                                         float penetration, float toughness, int expectedDepth) {
        var level = test.getLevel();
        // Obsidian survives CBC's impact explosion, so missing blocks measure direct penetration.
        for (int i = 0; i < 3; i++) level.setBlockAndUpdate(wall.east(i), Blocks.OBSIDIAN.defaultBlockState());
        var spec = base.withBallistics(Optional.of(64F), Optional.of(penetration), Optional.of(toughness));
        var shot = reloadProjectile(test, launch(test, "ap_shot", Vec3.atCenterOf(wall.west()), new Vec3(1, 0, 0), spec));
        test.assertTrue(shot.getProjectileMass() == 64, "initial mass override");
        shot.tick();
        for (int i = 0; i < 3; i++) {
            test.assertTrue(level.getBlockState(wall.east(i)).isAir() == (i < expectedDepth), "expected obsidian penetration depth " + expectedDepth + " at block " + i);
        }
        float remaining = shot.getProjectileMass();
        test.assertTrue(remaining < 64, "impact consumes mass");
        shot = reloadProjectile(test, shot);
        test.assertTrue(remaining == shot.getProjectileMass(), "reload preserves spent mass");
        shot.tick();
        test.assertTrue(shot.isRemoved() == (expectedDepth == 1), "CBC shatter outcome after reload");
        shot.discard();
        return remaining;
    }

    private static AbstractCannonProjectile reloadProjectile(GameTestHelper test, AbstractCannonProjectile shot) {
        var copy = (AbstractCannonProjectile) shot.getType().create(test.getLevel());
        copy.load(shot.saveWithoutId(new CompoundTag()));
        shot.discard();
        return copy;
    }

    @GameTest(template = EMPTY)
    public static void lockedOriginsAndFireSounds(GameTestHelper test) {
        var level = test.getLevel();
        var markerPos = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(30));
        var cbc = ResourceLocation.parse("createbigcannons:fire_big_cannon");
        var custom = ResourceLocation.parse("testpack:cannon/overhead");
        var volley = lockedVolley(StratagemOriginLock.VOLLEY, 16, 0, Optional.of(cbc));
        var strike = lockedVolley(StratagemOriginLock.STRIKE, 512, 0, Optional.of(custom));
        var other = lockedVolley(StratagemOriginLock.STRIKE, 8, 0, Optional.of(custom));
        var scattered = lockedVolley(StratagemOriginLock.STRIKE, 8, 2, Optional.empty());
        var plan = new StratagemFirePlan(List.of(volley, volley, strike, other, scattered));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(volley).id(), null, markerPos, 0);
        var state = marker.saveWithoutId(new CompoundTag());
        state.putInt("remaining_ticks", 0);
        state.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
        marker.load(state);
        var bases = checkBurst(test, marker, cbc, custom);
        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        restored.load(marker.saveWithoutId(new CompoundTag()));
        marker.discard();
        test.startSequence().thenExecuteAfter(1, () ->
                test.assertTrue(bases.equals(checkBurst(test, restored, cbc, custom)), "exact lock coordinates survive marker NBT"))
                .thenExecuteAfter(1, () ->
                        test.assertTrue(bases.equals(checkBurst(test, restored, cbc, custom)), "repeat uses locks and sounds play again next tick"))
                .thenSucceed();
    }

    private static StratagemFireEntry lockedVolley(StratagemOriginLock lock, int height, double scatter, Optional<ResourceLocation> sound) {
        var area = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"random_area","radius":5}
                """)).getOrThrow();
        var fixed = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"mode":"fixed","spawn_bearing_degrees":90,"spawn_distance":3}
                """)).getOrThrow();
        var spec = GLIDE.withLaunchParameters(height, scatter, 2, 0).withOriginLock(lock).withFireSound(sound);
        return new StratagemFireEntry(ammo("ap_autocannon_round"), 0, 4, 0.25, 3, 1, area, fixed, spec);
    }

    private static List<Vec3> checkBurst(GameTestHelper test, StratagemMarkerEntity marker, ResourceLocation cbc, ResourceLocation custom) {
        var shots = new ArrayList<AbstractCannonProjectile>();
        var sounds = new ArrayList<PlayLevelSoundEvent.AtPosition>();
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof AbstractCannonProjectile shot) shots.add(shot);
        };
        Consumer<PlayLevelSoundEvent.AtPosition> sound = event -> {
            if (event.getSound() != null && List.of(cbc, custom).contains(event.getSound().value().getLocation())) sounds.add(event);
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, join);
        NeoForge.EVENT_BUS.addListener(PlayLevelSoundEvent.AtPosition.class, sound);
        try {
            boolean first = marker.activeRemainingTicks() == 0;
            marker.tick();
            test.assertTrue(shots.size() == 20, "five interleaved four-shot bursts");
            var bases = List.of(shots.get(0).position(), shots.get(1).position(), shots.get(2).position());
            test.assertTrue(!bases.get(0).equals(bases.get(1)), "identical volley definitions have distinct indexed origins");
            test.assertTrue(bases.get(2).y == test.getLevel().getMaxBuildHeight() - 1, "strike locks a build-height clamped origin");
            for (int i = 0; i < shots.size(); i++) {
                var shot = shots.get(i);
                int volley = i % 5;
                Vec3 base = bases.get(Math.min(2, volley));
                if (volley == 4) {
                    double distance = shot.position().distanceTo(base);
                    test.assertTrue(shot.getY() == base.y && distance > 0 && distance <= 2, "scatter around shared strike origin");
                } else {
                    test.assertTrue(shot.position().equals(base), "exact launch position " + i);
                }
                Vec3 velocity = shot.getDeltaMovement();
                Vec3 target = shot.position().add(velocity.scale((marker.getY() - shot.getY()) / velocity.y));
                test.assertTrue(target.distanceTo(marker.position()) <= 5.00001, "aim at random_area on target plane");
                if (first && i < 3) {
                    test.assertTrue(Math.abs(base.x - target.x - 3) < 1e-6 && Math.abs(base.z - target.z) < 1e-6,
                            "first target plus fixed horizontal offset sets base");
                }
                if (i >= 5 && volley < 4) {
                    test.assertTrue(!velocity.equals(shots.get(i - 5).getDeltaMovement()), "shot independently acquires a target");
                }
            }
            test.assertTrue(sounds.size() == 2, "one playback per sound ID across all volleys in the tick");
            for (int i = 0; i < 2; i++) {
                var event = sounds.get(i);
                var id = i == 0 ? cbc : custom;
                test.assertTrue(event.getSound().value().getLocation().equals(id) && event.getPosition().equals(bases.get(i * 2)),
                        "sound originates at the successful shot " + id);
                test.assertTrue(event.getSound().unwrapKey().isPresent() == (i == 0), "registered and direct sound holders");
                test.assertTrue(event.getOriginalVolume() == 10 && event.getOriginalPitch() >= 0.94F
                        && event.getOriginalPitch() <= 1.06F, "long-range directional launch sound");
            }
            return bases;
        } finally {
            NeoForge.EVENT_BUS.unregister(join);
            NeoForge.EVENT_BUS.unregister(sound);
            shots.forEach(Entity::discard);
        }
    }

    private static void verifyGrazingImpact(GameTestHelper test, BlockPos surface) {
        var bounceChance = CBCConfigs.server().munitions.baseProjectileBounceChance;
        double previous = bounceChance.get();
        var level = test.getLevel();
        var previousState = level.getBlockState(surface);
        try {
            // At this angle CBC's iron/AP bounce bonus makes the control's probability exceed one.
            bounceChance.set(1.0);
            for (boolean noRicochet : List.of(false, true)) {
                level.setBlockAndUpdate(surface, Blocks.IRON_BLOCK.defaultBlockState());
                var spawn = Vec3.atBottomCenterOf(surface).add(-0.5, 1.015625, 0);
                var spec = GLIDE.withModifiers(StratagemMotionMode.GLIDE, false, noRicochet, StratagemImpactEffect.NONE);
                var shot = launch(test, "ap_shot", spawn, new Vec3(1, -0.0625, 0), spec);
                shot.tick();
                shot.tick();
                if (noRicochet) {
                    test.assertTrue(shot.isInGround() && shot.getDeltaMovement().lengthSqr() == 0, "no ricochet stops on iron");
                } else {
                    test.assertTrue(shot.getDeltaMovement().y > 0, "CBC control actually reflected off iron");
                }
                shot.discard();
            }
        } finally {
            level.setBlockAndUpdate(surface, previousState);
            bounceChance.set(previous);
        }
    }

    private static AbstractCannonProjectile launch(GameTestHelper test, String type, Vec3 origin, Vec3 direction, StratagemLaunchSpec spec) {
        var result = CbcProjectileLauncher.launch(test.getLevel(), ammo(type), origin, origin.add(direction), spec, null);
        test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "launch " + type);
        var entities = test.getLevel().getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(origin, 0.1, 0.1, 0.1));
        test.assertTrue(entities.size() == 1, "single projectile at origin");
        return entities.getFirst();
    }

    private static void assertFlags(GameTestHelper test, AbstractCannonProjectile projectile, StratagemLaunchSpec spec) {
        var flags = (CbcLaunchModifiers) projectile;
        test.assertTrue(flags.cbcStratagems$glides() == (spec.motionMode() == StratagemMotionMode.GLIDE)
                && flags.cbcStratagems$smokeTrail() == spec.smokeTrail()
                && flags.cbcStratagems$noRicochet() == spec.noRicochet()
                && flags.cbcStratagems$impactEffect() == spec.impactEffect(), "launch modifiers " + spec);
    }
}
