package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

abstract class TacticalDestruction implements StrikeDestructionTask {
    static final TagKey<Block> FRAGILE = TagKey.create(Registries.BLOCK, CBCStratagems.id("fragile_cover"));
    final ServerLevel level;
    final Vec3 center;
    final Explosion explosion;
    final DamageSource damage;
    final ModConfigs.TacticalSettings settings;
    final double radius;
    final java.util.Optional<net.minecraft.resources.ResourceLocation> explosionSound;
    final boolean destructive;

    TacticalDestruction(ServerLevel level, Vec3 center, Entity direct, Entity owner,
            ModConfigs.TacticalSettings settings, boolean destructive, boolean kinetic) {
        this.level = level;
        this.center = center;
        explosionSound = ProjectileAudio.explosion(direct);
        this.settings = settings;
        this.destructive = destructive;
        radius = settings.radius().get();
        explosion = new Explosion(level, direct, center.x, center.y, center.z, (float)radius, false, Explosion.BlockInteraction.DESTROY);
        damage = kinetic ? new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, CBCStratagems.id("railcannon"))), direct, owner)
                : level.damageSources().explosion(direct, owner);
    }

    static TacticalDestruction create(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset,
            Entity direct, Entity owner, boolean destructive) {
        return switch (preset) {
            case CLUSTER -> new ClusterDestruction(level, center, direct, owner, destructive);
            case AIRBURST -> new AirburstDestruction(level, center, direct, owner, destructive);
            case RAILCANNON -> new RailcannonDestruction(level, center, direct, owner, destructive);
            default -> throw new IllegalArgumentException("Unsupported tactical shell " + preset);
        };
    }

    abstract int impact();

    double outerRadius() { return radius; }

    void fx(TacticalImpactPacket.Kind kind, Vec3 pos, List<Vec3> points, int delay) {
        new TacticalImpactPacket(kind, pos, points, delay, 0L, 0L,
                kind == TacticalImpactPacket.Kind.BOMBLET ? java.util.Optional.empty() : explosionSound).send(level);
    }

    boolean loaded(BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    boolean eligible(BlockPos pos, BlockState state) {
        return settings.breakBlocks().get() && state.is(FRAGILE) && weak(pos, state);
    }

    boolean weak(BlockPos pos, BlockState state) {
        return !state.isAir() && !state.is(Blocks.OBSIDIAN) && state.getDestroySpeed(level, pos) >= 0
                && state.getExplosionResistance(level, pos, explosion) <= settings.resistanceCap().get();
    }

    /** Traverse loaded voxels, collecting exposed fragile cells until the first opaque collider. */
    Vec3 trace(Vec3 from, Vec3 end, Collection<BlockPos> fragments) {
        return BlockGetter.traverseBlocks(from, end, level, (world, pos) -> {
            if (!loaded(pos)) return pos.getCenter();
            var state = world.getBlockState(pos);
            if (eligible(pos, state)) {
                if (fragments != null) fragments.add(pos.immutable());
                return null;
            }
            var hit = state.getCollisionShape(world, pos).clip(from, end, pos);
            return hit == null ? null : hit.getLocation();
        }, world -> end);
    }

    List<BlockPos> filterAndDamage(Vec3 origin, double range, Collection<BlockPos> positions,
            AABB area, ToDoubleFunction<Entity> strength) {
        var candidates = new ArrayList<Entity>();
        var amounts = new java.util.HashMap<Entity, Double>();
        for (var target : level.getEntitiesOfClass(LivingEntity.class, area, e -> e.isAlive() && !e.isSpectator())) {
            double amount = strength.applyAsDouble(target);
            if (amount > 0) {
                candidates.add(target);
                amounts.put(target, amount);
            }
        }
        // Each delayed impact has its own world position and exact, mutable claim-filter lists.
        var event = new Explosion(level, explosion.getDirectSourceEntity(), origin.x, origin.y, origin.z,
                (float)range, false, Explosion.BlockInteraction.DESTROY);
        event.getToBlow().addAll(positions);
        EventHooks.onExplosionDetonate(level, event, candidates, range * 2);
        for (var target : candidates) {
            var amount = amounts.get(target);
            if (amount != null && target.hurt(damage, amount.floatValue())) onDamaged(target);
        }
        return event.getToBlow();
    }

    void onDamaged(Entity entity) {}

    boolean remove(BlockPos pos) {
        return loaded(pos) && eligible(pos, level.getBlockState(pos)) && level.removeBlock(pos, false);
    }

    int apply(Vec3 origin, double range, Collection<BlockPos> positions, AABB area, ToDoubleFunction<Entity> strength) {
        int edits = 0;
        for (var pos : filterAndDamage(origin, range, positions, area, strength)) {
            if (remove(pos)) edits++;
        }
        return edits;
    }

    @Override public boolean finished() { return true; }
    @Override public boolean ready(int tick) { return false; }
    @Override public Work advance(int edits, int probes) { return new Work(0, 0); }
    @Override public void terrainBudget(long deadline, int water) {}
    @Override public void close() {}
}
