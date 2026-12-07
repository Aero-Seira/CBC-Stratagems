package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class NuclearDestruction implements StrikeDestructionTask {
    final BlastBlocks blocks;
    private final BlastSight sight;
    private final Vec3 center, surfaceOrigin;
    private final IntOpenHashSet hit = new IntOpenHashSet();
    private final IntOpenHashSet sustainedHit = new IntOpenHashSet();
    private final DamageSource shock, heat;
    private final boolean fusion;
    private final ModConfigs.NuclearDamage damageCurve;
    private final long emission;
    final double craterRadius, outerRadius;
    private final double fragileRange, shockRange, excess, thermalRange, innerHeight;
    private NuclearCrater crater;
    private ThermalFlash flash;
    private FusionEmp emp;
    private NuclearMachWave mach;
    private final CraterProfile profile;
    private final long seed;
    private IgnitionTerrain terrain;
    private TerrainTransmission transmission;
    BlastSurfaces surfaces;
    private int age = -1;
    private boolean craterTurn;
    private double machFront;

    NuclearDestruction(
            ServerLevel level,
            Vec3 center,
            StrikeImpactVfxPreset preset,
            @Nullable Entity direct,
            @Nullable Entity owner,
            long emission,
            long seed,
            double scale) {
        this.center = center;
        this.emission = emission;
        fusion = preset == StrikeImpactVfxPreset.FUSION;
        damageCurve = fusion ? ModConfigs.FUSION_DAMAGE : ModConfigs.FISSION_DAMAGE;
        var random = new SplittableRandom(seed);
        var dimensions = StrikeWaveMath.Variation.sample(preset, random);
        double groundRing = dimensions.groundRing(preset, scale);
        double waveTicks = StrikeWaveMath.nuclearWaveTicks(dimensions.duration());
        excess = StrikeWaveMath.machExcess(preset);
        innerHeight = (fusion ? 48 : 34) * scale;
        craterRadius = CraterProfile.coreRadius(fusion, scale);
        this.seed = seed;
        var context = new Explosion(
                level,
                direct,
                center.x,
                center.y,
                center.z,
                (float) craterRadius,
                false,
                Explosion.BlockInteraction.DESTROY);
        blocks = new BlastBlocks(level, context, random, 0, 0);
        profile = new CraterProfile(fusion, scale, groundRing, waveTicks, seed, blocks.powerMultiplier,
                IgnitionTerrain.overburden(blocks, center));
        surfaceOrigin = center.add(0, profile.ventLift, 0);
        sight = new BlastSight(blocks, center, profile.ventLift > 0 ? surfaceOrigin : null);
        shockRange = dimensions.shockRange(preset, scale) * profile.surfaceBreakout;
        fragileRange = dimensions.fragileRange(preset, scale) * profile.surfaceBreakout;
        outerRadius = Math.max(profile.range, fragileRange);
        thermalRange = (fusion ? 160 : 115) * scale * profile.surfaceBreakout;
        shock = damage("strike_shock", direct, owner);
        heat = damage("strike_flash", direct, owner);
        if (fusion) emp = new FusionEmp(blocks, new BlastSight(blocks, center), center, 76 * scale, damage("strike_emp", direct, owner));
    }

    private DamageSource damage(String name, @Nullable Entity direct, @Nullable Entity owner) {
        var type = blocks.level
                .registryAccess()
                .registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, CBCStratagems.id(name)));
        return new DamageSource(type, direct, owner);
    }

    int impact(int editLimit) {
        BlastParticles.detonate(blocks, center, craterRadius, true);
        terrain = new IgnitionTerrain(blocks, surfaceOrigin, Math.max(Math.max(fragileRange, thermalRange), profile.range * 1.054) + 18);
        transmission = terrain.rays;
        mach = new NuclearMachWave(terrain, surfaceOrigin, fragileRange, seed);
        flash = new ThermalFlash(terrain, sight, surfaceOrigin, thermalRange, profile.surfaceBreakout);
        crater = new NuclearCrater(terrain, center, profile, flash, this::contact, surfaces);
        try (var drops = blocks.limitDrops()) {
            burnExposedEntities();
        }
        return clock(editLimit);
    }

    private void burnExposedEntities() {
        for (var entity :
                blocks.level.getEntitiesOfClass(LivingEntity.class, new AABB(surfaceOrigin, surfaceOrigin).inflate(thermalRange))) {
            double distance = entity.getBoundingBox().getCenter().distanceTo(surfaceOrigin);
            if (entity.isSpectator() || entity.ignoreExplosion(blocks.context) || distance >= thermalRange) continue;
            double exposure = profile.surfaceBreakout * sight.blastExposure(entity.getBoundingBox());
            double fluence = exposure * (1 - distance / thermalRange);
            if (fluence <= 0) continue;
            entity.hurt(heat, (float) (damageCurve.flash().at(distance, thermalRange, thermalRange) * exposure * blocks.powerMultiplier));
            entity.igniteForSeconds((float) (1 + 5 * fluence));
        }
    }

    /** Runs once per game tick, even if every scheduled edit/probe has already been spent. */
    int clock(int editLimit) {
        int now = (int) Math.min(Integer.MAX_VALUE, blocks.level.getGameTime() - emission);
        if (now <= age) return 0;
        craterFront();
        age = now;
        int edits = 0;
        try (var drops = blocks.limitDrops()) {
            if (emp != null) {
                if (age <= 9) edits += emp.pulse(age, editLimit);
                if (age >= 9) emp = null;
            }
            double next = Math.min(fragileRange, StrikeWaveMath.shockRadius(age, shockRange, excess));
            if (next > machFront && machFront < shockRange) hitShell(machFront, Math.min(next, shockRange));
            if (next > machFront && !mach.ready(machFront)) craterTurn = false;
            machFront = next;
        }
        return edits;
    }

    private void hitShell(double inner, double outer) {
        for (var entity : blocks.level.getEntities((Entity) null, new AABB(surfaceOrigin, surfaceOrigin).inflate(outer),
                e -> !e.isSpectator() || e instanceof ServerPlayer)) {
            if (entity instanceof ItemEntity || hit.contains(entity.getId())) continue;
            Vec3 observer = entity instanceof Player
                    ? entity.getEyePosition()
                    : entity.getBoundingBox().getCenter();
            Vec3 offset = observer.subtract(surfaceOrigin);
            double distance = offset.length();
            if (distance > outer || (inner > 0 && distance <= inner) || !hit.add(entity.getId())) continue;
            if (entity instanceof ServerPlayer player && surfaces != null) surfaces.arrival(player, age);
            if (entity == blocks.context.getDirectSourceEntity() || entity.isSpectator() || entity.ignoreExplosion(blocks.context))
                continue;
            double transmission = profile.surfaceBreakout * (.3 + .7 * sight.blastExposure(entity.getBoundingBox())) * blocks.powerMultiplier;
            double falloff = 1 - distance / shockRange;
            double strength = transmission * falloff;
            entity.hurt(shock, (float) (damageCurve.machDamage().get() * Math.pow(falloff, damageCurve.machExponent().get()) * transmission));
            if (entity instanceof Player player && player.getAbilities().flying && player.getAbilities().instabuild)
                continue;
            Vec3 impulse = offset.normalize().scale(3.5 * strength);
            entity.push(impulse.x, Math.max(0, impulse.y) + .7 * strength, impulse.z);
            entity.hurtMarked = true;
        }
    }

    private void contact(int blockX, int blockY, int blockZ, double power, boolean excavation) {
        int tileX = Mth.floor(center.x) - 2 + ((blockX - (Mth.floor(center.x) - 2)) & ~3);
        int tileZ = Mth.floor(center.z) - 2 + ((blockZ - (Mth.floor(center.z) - 2)) & ~3);
        var area = new AABB(tileX, blockY - innerHeight, tileZ, tileX + 4, blockY + innerHeight + 3, tileZ + 4);
        for (var entity : blocks.level.getEntities(blocks.context.getDirectSourceEntity(), area)) {
            if (entity instanceof ItemEntity
                    || entity.isSpectator()
                    || entity.ignoreExplosion(blocks.context)
                    || sustainedHit.contains(entity.getId())) continue;
            Vec3 offset = entity.getBoundingBox().getCenter().subtract(surfaceOrigin);
            double distance = offset.length();
            if (distance >= profile.surfaceWaveRange || entity.getX() < tileX
                    || entity.getX() >= tileX + 4
                    || entity.getZ() < tileZ
                    || entity.getZ() >= tileZ + 4) continue;
            double u = distance / profile.surfaceWaveRange;
            double reach = StrikeWaveMath.sustainedVerticalReach(u, innerHeight);
            if (entity.getBoundingBox().maxY < blockY - reach || entity.getY() > blockY + 1 + reach) continue;
            double localPower = StrikeWaveMath.sustainedPower(u);
            if (blocks.entityShielding && !transmission.reaches(net.minecraft.core.BlockPos.containing(entity.getBoundingBox().getCenter()),
                    profile.transmissionAllowance(localPower))) continue;
            double exposure = profile.surfaceBreakout * sight.blastExposure(entity.getBoundingBox()) * blocks.powerMultiplier;
            double strength = exposure * localPower;
            if (strength <= 0 || !sustainedHit.add(entity.getId())) continue;
            entity.hurt(shock, (float) (damageCurve.sustainedDamage().get() * Math.pow(localPower, damageCurve.sustainedExponent().get()) * exposure));
            if (entity instanceof Player player && player.getAbilities().flying && player.getAbilities().instabuild)
                continue;
            entity.push(
                    3.2 * strength * offset.x / Math.max(.01, distance),
                    1.05 * strength,
                    3.2 * strength * offset.z / Math.max(.01, distance));
            entity.hurtMarked = true;
        }
    }

    boolean carved(boolean coreOnly) {
        return crater == null || (coreOnly ? crater.coreComplete() : crater.carved());
    }

    boolean coreReady() {
        return crater != null && crater.ready(age);
    }

    Work carve(int editLimit, int probeLimit) {
        try (var drops = blocks.limitDrops()) {
            return crater.advance(age, editLimit, probeLimit);
        }
    }

    @Override
    public boolean ready(int serverTick) {
        return coreReady()
                || crater != null && crater.surfaceReady() && flash == null
                || flash != null
                || mach != null && mach.ready(machFront);
    }

    @Override
    public Work advance(int editLimit, int probeLimit) {
        try (var drops = blocks.limitDrops()) {
            boolean due = mach.ready(machFront);
            if (due && (!craterTurn || !coreReady())) {
                craterTurn = true;
                return mach.advance(machFront, editLimit, probeLimit);
            }
            if (coreReady() && (craterTurn || flash == null)) {
                craterTurn = false;
                return crater.advance(age, editLimit, probeLimit);
            }
            if (flash != null) {
                craterTurn = true;
                var work = flash.advance(editLimit, probeLimit);
                if (flash.finished()) flash = null;
                return work;
            }
            if (crater != null && crater.surfaceReady()) {
                var work = crater.finishSurface(editLimit, probeLimit);
                if (crater.finished()) crater = null;
                return work;
            }
        }
        throw new IllegalStateException("No nuclear work due");
    }

    @Override public void terrainBudget(long deadline, int waterBudget) {
        blocks.terrainDeadline = deadline;
        blocks.waterBudgetRemaining = waterBudget;
    }

    int waterBudgetRemaining() {
        return blocks.waterBudgetRemaining;
    }

    void craterFront() {
        if (crater != null) crater.emitFront(age);
    }

    @Override public void close() {
        if (terrain != null) {
            terrain.close();
            terrain = null;
        }
    }

    @Override
    public boolean finished() {
        return crater == null && flash == null && emp == null && machFront >= fragileRange && mach.finished();
    }
}
