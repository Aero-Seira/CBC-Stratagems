package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import rbasamoyai.createbigcannons.config.CBCCfgMunitions.GriefState;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.network.CBCNeoForgePacket;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

final class BlockImpactChecks {
    private BlockImpactChecks() {}

    static void stoppedShellBlockCallbackAndPacket(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(8);
        for (String id : List.of("super_heavy_bomb", "fission_shell", "fusion_shell", "strafe_autocannon_round")) {
            for (var effect : StratagemImpactEffect.values()) {
                var shot = (AbstractCannonProjectile) BuiltInRegistries.ENTITY_TYPE.get(CBCStratagems.id(id)).create(level);
                boolean strafe = shot instanceof StrafeAutocannonProjectile;
                var ballistics = strafe ? ((StrafeAutocannonProjectile)shot).getBallisticProperties()
                        : ((StrikeShellProjectile)shot).getBallisticProperties();
                test.assertTrue(ballistics.penetration() == 0, id + " contact ballistics");
                var settings = new StratagemLaunchSpec(64, 0, 8, 0, StratagemMotionMode.BALLISTIC, false, true, effect);
                var modifiers = (CbcLaunchModifiers) (Object) shot;
                modifiers.cbcStratagems$apply(settings);
                // A fresh target for each impact also detects a missing block callback with NONE.
                pos = pos.above();
                var state = Blocks.TARGET.defaultBlockState();
                var previous = level.getBlockState(pos);
                try {
                    level.setBlockAndUpdate(pos, state);
                    var at = Vec3.atBottomCenterOf(pos.above());
                    shot.setPos(at.add(0, 2, 0));
                    var motion = new Vec3(1, -8, 2);
                    shot.setDeltaMovement(motion);
                    var expected = motion.add(modifiers.cbcStratagems$forces(shot.position(), motion)).reverse();
                    var context = new ProjectileContext(shot, GriefState.NO_DAMAGE);
                    var hitResult = new BlockHitResult(at, Direction.UP, pos, false);
                    var result = strafe ? ((StrafeAutocannonProjectile)shot).calculateBlockPenetration(context, state, hitResult)
                            : ((StrikeShellProjectile)shot).calculateBlockPenetration(context, state, hitResult);
                    test.assertTrue(result.kinematics() == AbstractCannonProjectile.ImpactResult.KinematicOutcome.STOP, id + " stopped");
                    test.assertTrue(level.getBlockState(pos).getValue(BlockStateProperties.POWER) == 15, id + " callback " + effect);
                    var effects = context.getPlayedEffects();
                    test.assertTrue(effects.size() == (effect == StratagemImpactEffect.NONE || strafe && effect == StratagemImpactEffect.DEFAULT ? 0 : 1), id + " packet count " + effect);
                    for (var hit : effects) {
                        test.assertTrue(hit.equals(new ClientboundPlayBlockHitEffectPacket(state, shot.getType(), false, true,
                                at.x, at.y, at.z, (float) expected.x, (float) expected.y, (float) expected.z)), id + " STOP hit fields");
                    }
                } finally {
                    level.setBlockAndUpdate(pos, previous);
                }
            }
        }
    }

    static void fastRoundReachesImpactChunkWatcher(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(30, 0, 36)).atY(level.getMaxBuildHeight() - 2);
        var previous = level.getBlockState(pos);
        var chunk = new ChunkPos(pos);
        var at = Vec3.atBottomCenterOf(pos.above());
        var viewer = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ImpactObserver"));
        var packets = new ArrayList<CustomPacketPayload>();
        viewer.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), viewer,
                CommonListenerCookie.createInitial(viewer.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {
                if (!(packet instanceof ClientboundCustomPayloadPacket custom)) return;
                ClientboundPlayBlockHitEffectPacket hit;
                if (custom.payload() instanceof CbcBlockImpactPacket override) hit = override.hit();
                else if (custom.payload() instanceof CBCNeoForgePacket nativePacket
                        && nativePacket.pkt() instanceof ClientboundPlayBlockHitEffectPacket impact) hit = impact;
                else return;
                // AP can report more blocks beyond this face during the very same tick.
                if (at.distanceToSqr(hit.x(), hit.y(), hit.z()) < 1e-8) packets.add(custom.payload());
            }
        };
        viewer.setPos(pos.getCenter().add(0, 2, -6));
        // Register only a chunk subscriber. Joining a headless world as a player changes the
        // simulation tickets shared by subsequent GameTest batches. ChunkMap has no public accessor.
        var field = ChunkMap.class.getDeclaredField("playerMap");
        field.setAccessible(true);
        var subscribers = (PlayerMap) field.get(level.getChunkSource().chunkMap);
        viewer.setChunkTrackingView(ChunkTrackingView.of(chunk, 2));
        subscribers.addPlayer(viewer, true);
        try {
            test.assertTrue(level.getChunkSource().chunkMap.getPlayers(chunk, false).contains(viewer), "watching the target");
            for (String id : List.of("ap_shot", "ap_autocannon_round")) {
                for (var effect : List.of(StratagemImpactEffect.DEFAULT, StratagemImpactEffect.SPARKS)) {
                    // Advance the flight between tracker updates. The viewer tracks the impact, but never the launch.
                    var origin = at.add(64, 256, 0);
                    test.assertTrue(!viewer.getChunkTrackingView().contains(new ChunkPos(BlockPos.containing(origin))), "unseen launch");
                    var spec = new StratagemLaunchSpec(256, 0, 64, 0, StratagemMotionMode.GLIDE, false, true, effect)
                            .withBallistics(effect == StratagemImpactEffect.DEFAULT ? Optional.of(0f) : Optional.empty(),
                                    effect == StratagemImpactEffect.SPARKS ? Optional.of(0f) : Optional.empty(), Optional.empty());
                    level.setBlockAndUpdate(pos, Blocks.IRON_BLOCK.defaultBlockState());
                    var stack = BuiltInRegistries.ITEM.get(ResourceLocation.parse("createbigcannons:" + id)).getDefaultInstance();
                    var launched = new ArrayList<AbstractCannonProjectile>();
                    Consumer<EntityJoinLevelEvent> capture = event -> {
                        if (event.getLevel() == level && event.getEntity() instanceof AbstractCannonProjectile shell) launched.add(shell);
                    };
                    NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, capture);
                    try {
                        var result = CbcProjectileLauncher.launch(level, stack, origin, at, spec, null);
                        test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS && launched.size() == 1, id + " launch");
                    } finally {
                        NeoForge.EVENT_BUS.unregister(capture);
                    }
                    var shot = launched.getFirst();
                    packets.clear();
                    try {
                        for (int tick = 0; tick < 6 && packets.isEmpty() && !shot.isRemoved(); tick++) {
                            shot.tick();
                        }
                        test.assertTrue(packets.size() == 1, id + " expected one delivered hit, got " + packets);
                        ClientboundPlayBlockHitEffectPacket hit;
                        if (effect == StratagemImpactEffect.DEFAULT) {
                            hit = (ClientboundPlayBlockHitEffectPacket) ((CBCNeoForgePacket) packets.getFirst()).pkt();
                        } else {
                            var custom = (CbcBlockImpactPacket) packets.getFirst();
                            test.assertTrue(custom.effect() == effect, id + " spark override");
                            hit = custom.hit();
                        }
                        test.assertTrue(hit.blockState().is(Blocks.IRON_BLOCK) && hit.entityType() == shot.getType(), id + " hit identity");
                    } finally {
                        shot.discard();
                    }
                }
            }
        } finally {
            subscribers.removePlayer(viewer);
            level.setBlockAndUpdate(pos, previous);
        }
    }
}
