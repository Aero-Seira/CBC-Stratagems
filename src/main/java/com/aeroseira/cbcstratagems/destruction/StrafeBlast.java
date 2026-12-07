package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

public final class StrafeBlast {
    private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, CBCStratagems.id("strafe"));

    private static final float DIRT_HARDNESS = 0.5F;
    private static final float DIRT_RESISTANCE = 0.5F;

    private StrafeBlast() {}

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos);
    }

    static boolean fragile(ServerLevel level, BlockPos pos, BlockState state, Explosion blast) {
        if (state.isAir() || state.liquid() || !state.getFluidState().isEmpty() || state.is(BlockTags.DIRT)) return false;
        float hardness = state.getDestroySpeed(level, pos);
        return hardness >= 0 && hardness < DIRT_HARDNESS
                && state.getExplosionResistance(level, pos, blast) < DIRT_RESISTANCE;
    }

    private static boolean exposed(ServerLevel level, Vec3 center, Vec3 end, Explosion blast) {
        return BlockGetter.traverseBlocks(center, end, level, (world, pos) -> {
            if (!loaded(world, pos)) return false;
            var state = world.getBlockState(pos);
            if (state.isAir() || fragile(world, pos, state, blast)) return null;
            return state.getCollisionShape(world, pos).clip(center, end, pos) == null ? null : Boolean.FALSE;
        }, world -> true);
    }

    private static Set<BlockPos> exposedBlocks(ServerLevel level, Vec3 center, double radius, Explosion blast) {
        var blocks = new HashSet<BlockPos>();
        var min = BlockPos.containing(center.subtract(radius, radius, radius));
        var max = BlockPos.containing(center.add(radius, radius, radius));
        for (var pos : BlockPos.betweenClosed(min, max)) {
            Vec3 end = pos.getCenter();
            if (end.distanceToSqr(center) <= radius * radius && loaded(level, pos)
                    && fragile(level, pos, level.getBlockState(pos), blast) && exposed(level, center, end, blast)) {
                blocks.add(pos.immutable());
            }
        }
        return blocks;
    }

    public static void detonate(ServerLevel level, Vec3 center, Entity direct, Entity owner) {
        new TacticalImpactPacket(TacticalImpactPacket.Kind.STRAFE, center, List.of(), 0, 0, 0,
                ProjectileAudio.explosion(direct)).send(level);
        if (!ModConfigs.DESTRUCTION_ENABLED.get()) return;

        double radius = ModConfigs.STRAFE_RADIUS.get();
        double peak = ModConfigs.STRAFE_DAMAGE.get();
        var area = AABB.ofSize(center, 2 * radius, 2 * radius, 2 * radius);
        var targets = new ArrayList<Entity>(level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && !e.isSpectator() && e.getBoundingBox().getCenter().distanceToSqr(center) <= radius * radius));
        boolean breakBlocks = ModConfigs.STRAFE_BREAK_BLOCKS.get();
        var blast = new Explosion(level, direct, center.x, center.y, center.z, (float)radius, false,
                breakBlocks ? Explosion.BlockInteraction.DESTROY : Explosion.BlockInteraction.KEEP);
        Set<BlockPos> exposed = breakBlocks ? exposedBlocks(level, center, radius, blast) : Set.of();
        blast.getToBlow().addAll(exposed);
        EventHooks.onExplosionDetonate(level, blast, targets, radius * 2);
        if (breakBlocks) {
            for (var pos : blast.getToBlow()) {
                if (exposed.contains(pos) && loaded(level, pos) && fragile(level, pos, level.getBlockState(pos), blast)) {
                    level.removeBlock(pos, false);
                }
            }
        }
        var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DAMAGE), direct, owner);
        for (var entity : targets) {
            double distance = entity.getBoundingBox().getCenter().distanceTo(center);
            if (distance <= radius && peak > 0) entity.hurt(source, (float)(peak * (1 - (2.0 / 3) * distance / radius)));
        }
    }
}
