package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import javax.annotation.Nullable;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class BlastExposure {
    private final BlastBlocks blocks;
    private final Vec3 center;
    private final DamageSource damage;
    private final BlastSight sight;
    @Nullable private final Entity direct;
    private final double outerRadius, coreRadius;
    private final ModConfigs.DamageCurve curve;
    private final IntOpenHashSet hit = new IntOpenHashSet();

    BlastExposure(BlastBlocks blocks, Vec3 center, double outerRadius, double coreRadius, ModConfigs.DamageCurve curve,
            @Nullable Entity direct, @Nullable Entity owner) {
        this.blocks = blocks;
        this.center = center;
        this.sight = new BlastSight(blocks, center);
        this.outerRadius = outerRadius;
        this.coreRadius = coreRadius;
        this.curve = curve;
        this.direct = direct;
        this.damage = blocks.level.damageSources().explosion(direct, owner);
    }

    void hitShell(double inner, double outer) {
        var area = new AABB(center, center).inflate(outer);
        for (Entity entity : blocks.level.getEntities(direct, area)) {
            if (entity instanceof ItemEntity || entity.isSpectator() || entity.ignoreExplosion(blocks.context)
                    || hit.contains(entity.getId())) continue;
            AABB box = entity.getBoundingBox();
            Vec3 offset = box.getCenter().subtract(center);
            double distance = offset.length();
            if (distance > outer || (inner > 0 && distance <= inner)) continue;
            hit.add(entity.getId());
            double falloff = 1 - distance / outerRadius;
            double exposure = .3 + .7 * sight.blastExposure(box);
            entity.hurt(damage, (float) (curve.at(distance, outerRadius, coreRadius) * exposure * blocks.powerMultiplier));
            if (entity instanceof Player player && player.getAbilities().flying && player.getAbilities().instabuild) continue;
            Vec3 away = new Vec3(offset.x, 0, offset.z).normalize();
            double impulse = falloff * exposure * blocks.powerMultiplier;
            entity.push(away.x * 2.6 * impulse, (inner == 0 ? 1.0 : .4) * impulse, away.z * 2.6 * impulse);
            entity.hurtMarked = true;
        }
    }
}
