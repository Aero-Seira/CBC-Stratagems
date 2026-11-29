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
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
