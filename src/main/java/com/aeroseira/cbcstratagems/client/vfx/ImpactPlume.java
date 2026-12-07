package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import java.util.SplittableRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ImpactPlume {
    private static final double TAU = Math.PI * 2;
    private enum Layer { FIREBALL, SPARKS, SKIRT, BASE, COLUMN, AIRBORNE_COLUMN, CROWN, WILSON }
    private static final Layer[] LAYERS = Layer.values();

    private final Minecraft client;
    private final ClientLevel level;
    final java.util.Optional<net.minecraft.resources.ResourceLocation> explosionSound;
    final Vec3 pos;
    final StrikeImpactVfxPreset preset;
    final float intensity;
    final ImpactGround ground;
    final double fireballCoupling, dustCoupling, machCoupling;
    private final double dustReach;
    AABB bounds;
    final long blastId;
    private final GroundSmoke groundSmoke = new GroundSmoke();
    int groundRequests;
    // The visible shell dissipates here. Its acoustic front continues at sound speed.
    final long emissionTick;
    final double shockRange;
    private final double machExcess, sonicTick;
    int arrivalTick;
    boolean arrivalSoundPlayed, plasmaSoundPlayed;
    private boolean shedShear;
    private int stemRequests, shearRequests;
    private double shearRadius, shearAngle;
    final double bearing;
    // Constructed on the client thread. Do not reset the sequence on a world or resource reload.
    private static long nextInstance;
    final ImpactVariation variation;
    private final SplittableRandom random;
    final double radius;
    final int duration;
    private final double capRadius, groundRing, fireTicks;
    private final int fireballVerticalRadius;
    private final double[] weights = new double[LAYERS.length];
    private final double windX, windZ;
    final ImpactTrail[] trails;
    private final ImpactFireRain fireRain;
    ImpactGeometry.ArcPulse ignitionArcs;
    private final int[] ringSamples = new int[3];
    private final double[] ringWeights = new double[3];
    private int trailRequests, diffuseRequests;
    private double weightSum, remainder;
    int age;
    int eruptionAge = -1;

    ImpactPlume(ClientboundStratagemImpactFxPacket packet, Minecraft mc) {
        explosionSound = packet.explosionSound();
        client = mc;
        level = mc.level;
        blastId = packet.blastId();
        pos = new Vec3(packet.x(), packet.y(), packet.z());
        preset = packet.preset();
        intensity = packet.intensity();
        emissionTick = packet.emissionTick();
        random = new SplittableRandom(emissionTick < 0 ? instanceSeed(pos, level.getGameTime(), preset.id, nextInstance++)
                : packet.variationSeed());
        variation = new ImpactVariation(preset, random);
        radius = preset.radius * variation.widthScale;
        fireballVerticalRadius = switch (preset) {
            case FISSION -> 28;
            case FUSION -> 38;
            default -> preset.radius;
        };
        capRadius = preset.capRadius * variation.widthScale;
        duration = variation.duration;
        groundRing = variation.dimensions.groundRing(preset, packet.radiusScale());
        fireTicks = preset.fireTicks * variation.burnScale;
        bearing = random.nextDouble() * TAU;
        double wind = preset.nuclear() ? .11 : .20;
        windX = wind * Math.cos(bearing);
        windZ = wind * Math.sin(bearing);
        shockRange = preset.nuclear() ? variation.dimensions.shockRange(preset, packet.radiusScale()) : 0;
        machExcess = StrikeWaveMath.machExcess(preset);
        sonicTick = StrikeWaveMath.sonicTick(shockRange, machExcess);
        double fireReach = preset.nuclear() ? 1.25 * fireballVerticalRadius * variation.widthScale : 1.4 * radius;
        dustReach = groundRing * (preset.nuclear() ? StrikeWaveMath.SUSTAINED_RANGE_PER_RING : 1.8);
        ground = new ImpactGround(level, pos, packet.groundClearance(), Math.max(fireReach, Math.max(dustReach, shockRange)));
        fireballCoupling = 1 - smooth(ground.clearance / fireReach);
        dustCoupling = 1 - smooth(ground.clearance / dustReach);
        machCoupling = preset.nuclear() ? 1 - smooth(ground.clearance / shockRange) : 0;
        var slots = variation.allocateTrails(preset, fireballCoupling, random);
        trails = new ImpactTrail[slots.length];
        for (int i = 0; i < slots.length; i++) trails[i] = new ImpactTrail(i, slots[i], this, random);
        fireRain = preset.nuclear() ? new ImpactFireRain(new SplittableRandom(Double.doubleToLongBits(bearing))) : null;
        Vec3 eye = emissionTick < 0 ? mc.gameRenderer.getMainCamera().getPosition() : mc.player.getEyePosition();
        if (emissionTick >= 0) age = syncedAge();
        arrivalTick = preset.nuclear() ? Integer.MAX_VALUE : (int) Math.ceil(pos.distanceTo(eye) / StrikeWaveMath.SOUND_SPEED);
        checkArrival(eye, 0);
        double extent = Math.max(groundRing + 10, radius * 4);
        if (preset.nuclear()) {
            // Enclose the outer billboard's diagonal even at maximum camera-facing magnification.
            double maxGlare = Math.max(initialGlareRadius(), nuclearGlareRadius(peakTick()));
            extent = Math.max(extent, Math.sqrt(2) * ImpactGeometry.GLARE_OUTER_SCALE
                    * maxGlare / (1 - ImpactGeometry.MAX_GLARE_PULL));
        } else {
            // Maximum quad diagonal plus the flash center's vertical and camera offsets.
            extent = Math.max(extent, Math.sqrt(2) * initialGlareRadius() + .23 * radius);
        }
        for (var trail : trails) extent = Math.max(extent, trail.extent());
        double height = height();
        Vec3 top = preset.nuclear() ? pos.add(variation.leanX * height, height, variation.leanZ * height)
                : pos.add(0, height, 0);
        bounds = new AABB(pos, top).inflate(extent);
        bounds = bounds.expandTowards(0, -(1 - fireballCoupling) * fireballVerticalRadius * variation.widthScale, 0);
    }

    static long instanceSeed(Vec3 pos, long gameTime, int presetId, long instance) {
        long context = mix(Double.doubleToLongBits(pos.x)) ^ Long.rotateLeft(mix(Double.doubleToLongBits(pos.y)), 21)
                ^ Long.rotateLeft(mix(Double.doubleToLongBits(pos.z)), 42);
        return mix(context ^ mix(gameTime + presetId * 0x9e3779b97f4a7c15L) ^ mix(instance));
    }

    // SplitMix64 finalizer is a permutation, including for adjacent same-context instance IDs.
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    static double smooth(double t) {
        return StrikeWaveMath.smooth(t);
    }

    static double easeOut(double t) {
        return StrikeWaveMath.easeOut(t);
    }

    int syncedAge() {
        return (int) Math.clamp(level.getGameTime() - emissionTick, 0L, (long) duration);
    }

    double shockRadius(double tick) {
        return StrikeWaveMath.shockRadius(tick, shockRange, machExcess);
    }

    void checkArrival(Vec3 eye, int firstTick) {
        if (arrivalTick != Integer.MAX_VALUE) return;
        double distance = pos.distanceTo(eye);
        if (distance > shockRadius(age)) return;
        // Inside the damaging shell use the server's pre-impulse eye position. A late start can
        // reconstruct a past crossing, and observers beyond the shell still hear its sonic continuation.
        if (blastId != 0 && firstTick > 0 && distance <= shockRange) return;
        int lastTick = age;
        while (firstTick < lastTick) {
            int mid = (firstTick + lastTick) / 2;
            if (shockRadius(mid) < distance) firstTick = mid + 1;
            else lastTick = mid;
        }
        arrivalTick = firstTick;
    }

    private double skirtRadius(double tick) {
        // A hard initial shove hands off to a long, decelerating ground roll.
        if (preset.nuclear()) return StrikeWaveMath.nuclearDustFront(tick, groundRing, waveTicks());
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY)
            return groundRing * (.14 + .36 * easeOut(tick / 10) + .50 * easeOut(tick / waveTicks()));
        return StrikeWaveMath.dustFront(tick, groundRing, waveTicks());
    }

    private double dustWaveRadius(double skirtRadius) {
        // The nuclear sustained wave follows the same clock as the server crater.
        return preset.nuclear() ? StrikeWaveMath.sustainedRadius(skirtRadius, dustReach) : 1.8 * skirtRadius;
    }

    double front(double tick) {
        double skirt = skirtRadius(tick);
        double wave = dustWaveRadius(skirt);
        if (wave <= ground.clearance) return 0;
        // Keep the surface skirt's original pace while projecting the sphere onto the ground.
        double ratio = ground.clearance / wave;
        return skirt * Math.sqrt(1 - ratio * ratio);
    }

    double groundDustWeight(double tick) {
        double penetration = dustWaveRadius(skirtRadius(tick)) - ground.clearance;
        return dustCoupling * smooth(penetration / (.08 * dustReach));
    }

    // The nearest cliff can couple the burst before the valley floor below a particular
    // emitter is reached. Test that emitter's live footprint against the same sphere.
    private boolean dustReached(double distance, double floorOffset) {
        double wave = dustWaveRadius(skirtRadius(age));
        double drop = Math.max(0, -floorOffset);
        return distance * distance + drop * drop <= wave * wave;
    }

    double waveTicks() {
        if (preset.nuclear()) return StrikeWaveMath.nuclearWaveTicks(duration);
        return preset == StrikeImpactVfxPreset.HEAVY ? 46 * variation.durationScale : duration * .70;
    }

    double debrisFloor(double angle, double distance) {
        // The large landing arcs continue beyond the dust ring's sampled terrain.
        double sampledRing = preset.nuclear() ? groundRing : StrikeImpactVfxPreset.HEAVY.ring * variation.ringScale;
        if (distance > sampledRing) {
            double surface = ground.surfaceHeight(level, pos, Math.cos(angle)*distance, Math.sin(angle)*distance);
            if (Double.isFinite(surface)) return surface;
        }
        double floor = ground.offset(angle, distance);
        // The far end of a nuclear arc can leave the client's loaded chunks.
        return preset.nuclear() && !Double.isFinite(floor) ? -ground.clearance : floor;
    }

    private double superHeavyBaseDecay() {
        return smooth(((double) age / duration - .08) / .50);
    }

    double peakTick() {
        return .50 * duration;
    }

    double rise(double tick) {
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            return .63 + .34 * easeOut(tick / 16) + .03 * easeOut(tick / (duration * .40));
        }
        if (preset.nuclear()) {
            // Regularized thermal rise: displacement starts quadratic and grows like sqrt(time)
            // after spin-up. Slow the thermal clock to rest as the cap stabilizes at its apex.
            double u = Math.clamp(tick / peakTick(), 0, 1);
            double s = u * (2 - u);
            return (Math.sqrt(Math.sqrt(1 + 5*s*s)) - 1) / (Math.sqrt(Math.sqrt(6)) - 1);
        }
        return easeOut(tick / (duration * .51));
    }

    double crownRadius(double rise) {
        return capRadius * (.24 + .76 * rise);
    }

    int demand(int qualityDivisor, Vec3 eye) {
        bounds = ImpactGround.encloseRoot(bounds, ground.lowest, radius);
        double t = (double) age / duration;
        boolean mushroom = capRadius > 0;
        boolean heavy = preset == StrikeImpactVfxPreset.HEAVY;
        boolean superHeavy = preset == StrikeImpactVfxPreset.SUPER_HEAVY;
        double fire = Math.clamp(1.0 - (double) age/fireTicks, 0, 1);
        double release = .09 + .91*(1-smooth((t-.46)/.52));
        if (superHeavy) release = 1 - smooth((t-.46)/.54);
        double plumeAge = age / variation.durationScale;
        double afterStrike = smooth((age-6)/13.);
        weights[Layer.FIREBALL.ordinal()] = mushroom ? (9+36*afterStrike)*fire : 24*(1-easeOut(age/(24*variation.burnScale)));
        if (superHeavy) weights[Layer.FIREBALL.ordinal()] = 40 * fire;
        weights[Layer.SPARKS.ordinal()] = fireRain != null ? fireRain.weight(this, t) : 11*(1-easeOut(age/19.));
        double persistence = GroundSmoke.persistence(t);
        double dust = preset.nuclear() ? 12 * persistence : mushroom ? 12*(1-easeOut(age/waveTicks())) : 12*(1-easeOut(plumeAge/35.));
        double onGround = groundDustWeight(age);
        weights[Layer.SKIRT.ordinal()] = onGround * dust * (superHeavy ? 1 + .7 * (1 - smooth(age / 12.)) : 1);
        // 380mm sends most residual smoke upward in a tall rising plume instead of pooling in a flat heap on the ground.
        double base = superHeavy ? 4.2*(1-superHeavyBaseDecay()) : 6 * persistence;
        weights[Layer.BASE.ordinal()] = onGround * (heavy ? 3.5*(1-easeOut(plumeAge/30.)) : base*release);
        double column = heavy ? 17*smooth((age-1)/6.)*(1-easeOut(plumeAge/42.))
                : superHeavy ? (11 + 19 * fire) * release : mushroom ? afterStrike*(7+10*fire)*release : 0;
        weights[Layer.COLUMN.ordinal()] = column * (preset.nuclear() ? onGround : 1);
        weights[Layer.AIRBORNE_COLUMN.ordinal()] = preset.nuclear() ? column * (1 - fireballCoupling) : 0;
        weights[Layer.CROWN.ordinal()] = superHeavy ? (9 + 35 * fire) * (1 - smooth((t-.38)/.42))
                : preset.nuclear() ? (9.5+5*fire)*smooth((t-.056)/.12)*release : 0;
        weights[Layer.WILSON.ordinal()] = condensationDemand();
        weightSum = 0;
        for (double weight : weights) weightSum += weight;
        double distance = pos.distanceTo(eye);
        double lod = Mth.clampedLerp(1, .24, (distance - groundRing - 45) / 135);
        groundRequests = preset.nuclear() ? groundSmoke.quota(age, duration, lod * intensity, qualityDivisor, onGround) : 0;
        double eruption = superHeavy ? 1 + 1.15 * (1 - smooth(age / 4.)) : 1;
        double requested = weightSum * eruption * intensity * lod * .59 / qualityDivisor + remainder;
        diffuseRequests = (int) requested;
        remainder = requested - diffuseRequests;
        trailRequests = 0;
        for (var trail : trails) {
            if (trail.active(this)) trailRequests += trail.steps(age);
        }
        trailRequests = (int)Math.ceil(trailRequests*lod/qualityDivisor);
        stemRequests = shearRequests = 0;
        if (machCoupling > 0 && age < sonicTick && shockRadius(age + 1) > ground.clearance) {
            stemRequests = (int) (20 * lod * intensity * machCoupling / qualityDivisor + random.nextDouble());
            var player = client.player;
            if (player != null && !shedShear) {
                double dx = player.getX() - pos.x, dz = player.getZ() - pos.z;
                shearRadius = Math.hypot(dx, dz);
                shearAngle = Math.atan2(dz, dx);
                double height = player.getY() - pos.y;
                double distanceToFeet = Math.hypot(shearRadius, height);
                if (distanceToFeet >= shockRadius(age)-3 && distanceToFeet <= Math.min(shockRange, shockRadius(age+1))
                        && Math.abs(height - ground.offset(shearAngle, shearRadius)) < 7) {
                    shearRequests = (int) (4 * intensity * machCoupling / qualityDivisor + random.nextDouble());
                }
            }
        }
        return diffuseRequests + trailRequests + stemRequests + shearRequests + groundRequests;
    }

    void emitGround() {
        var sample = groundSmoke.next(random.nextDouble());
        double angle = random.nextDouble() * TAU;
        switch (sample.layer()) {
            case COLUMN -> column(angle, sample.height());
            case BASE -> groundDust(angle);
            case SKIRT -> skirt(angle);
        }
    }

    void emit(int count) {
        int requests = trailRequests + diffuseRequests;
        if (stemRequests + shearRequests > 0 && count > 0) {
            int frontBudget = Math.min(count, Math.round((float)count * (stemRequests + shearRequests)
                    / (requests + stemRequests + shearRequests)));
            int shear = Math.min(shearRequests, frontBudget);
            for (int i = 0; i < shear; i++) {
                double a = shearAngle + between(-3, 3) / Math.max(3, shearRadius);
                machWisp(a, Math.max(0, shearRadius - between(2, 6)), true);
            }
            shedShear |= shear > 0;
            int stems = frontBudget - shear;
            for (int i = 0; i < stems; i++) {
                double a = bearing + 2.39996*age + TAU*(i + between(-.22, .22))/stems;
                machWisp(a, Math.min(shockRange, shockRadius(age+1)), false);
            }
            count -= frontBudget;
        }
        int trailBudget = requests == 0 ? 0 : (count*trailRequests + requests/2)/requests;
        if (trails.length > 0 && trailBudget > 0) {
            int slot = age%trails.length;
            // Give each live streak one sample before filling in its wake.
            for (int pass=0; pass<3 && trailBudget>0; pass++) {
                for (int i=0; i<trails.length && trailBudget>0; i++) {
                    var trail = trails[(slot+i)%trails.length];
                    if (trail.active(this) && pass < trail.steps(age)) {
                        trail.shed(this, random, pass);
                        trailBudget--;
                        count--;
                    }
                }
            }
        }
        // Stratified sampling keeps even small LOD shares spread across concurrent layers.
        double step = weightSum / Math.max(1, count);
        double sample = random.nextDouble() * step;
        int layer = 0;
        double end = weights[0];
        for (int i = 0; i < count; i++, sample += step) {
            while (sample >= end && layer + 1 < weights.length) end += weights[++layer];
            double angle = random.nextDouble() * TAU;
            switch (LAYERS[layer]) {
                case FIREBALL -> fireball(angle);
                case SPARKS -> sparks(angle);
                case SKIRT -> skirt(angle);
                case BASE -> groundDust(angle);
                case COLUMN -> column(angle,random.nextDouble());
                case AIRBORNE_COLUMN -> airborneColumn(angle, random.nextDouble());
                case CROWN -> crown(angle);
                case WILSON -> condensation();
            }
        }
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private ImpactParticle puff(SimpleParticleType type, double angle, double radius, double y,
            double speed, double lift, double wind, double size, int life) {
        // Occasional larger rolls break the silhouette of the plume.
        double scale = .55 + 1.35*Math.pow(random.nextDouble(), 2.1);
        int ticks = preset == StrikeImpactVfxPreset.HEAVY ? life : (int)Math.round(life*between(.65,1.35));
        var p = particle(type, angle, radius, y, speed, lift, wind, Math.min(preset.nuclear() ? 38 : 24, size*scale), ticks);
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY && age <= 3 && type != ModParticleTypes.SPARK.get())
            p.fastFadeIn(0);
        return p;
    }

    private int gunpowderLife() {
        // Share a strike-wide clearing time. Later column births get the remainder of the tail.
        return duration - age - random.nextInt(preset.tailTicks / 2);
    }

    ImpactParticle particle(SimpleParticleType type, double angle, double radius, double y,
            double speed, double lift, double wind, double size, int life) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return particleAt(type, pos.x + c*radius, pos.y + y, pos.z + s*radius,
                c*speed + windX*wind, lift, s*speed + windZ*wind, size, life);
    }

    ImpactParticle particleAt(SimpleParticleType type, double x, double y, double z,
            double vx, double vy, double vz, double size, int life) {
        // The shared ember flipbook bakes orange into its shadows. Fusion uses the
        // emissive ivory flipbook for every underlit birth, including fire rain.
        if (preset == StrikeImpactVfxPreset.FUSION && type == ModParticleTypes.UNDERLIT_SMOKE.get())
            type = ModParticleTypes.BRIGHT_CLOUD.get();
        var p = ImpactParticle.create(level, type, x, y, z, vx, vy, vz);
        if (preset == StrikeImpactVfxPreset.HEAVY) life = Math.min(life, duration - age);
        else if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) life = Math.min(life, duration + 56 - age);
        p.configure(size, life, windX, windZ);
        variation.tint(p, 1, 1, 1);
        double maturity = (double) age / duration;
        p.weather(preset == StrikeImpactVfxPreset.SUPER_HEAVY
                ? smooth((maturity-.42)/.51) : smooth((maturity-.48)/.52));
        StrikeImpactVfx.track(p);
        return p;
    }

    SimpleParticleType flame() {
        return preset == StrikeImpactVfxPreset.FUSION ? ModParticleTypes.FUSION_FIRE.get() : ModParticleTypes.FIRE.get();
    }

    double height() {
        return preset.height * variation.heightScale * Mth.lerp(fireballCoupling, 1.20, 1.0);
    }

    double fireballHeight(double tick) {
        return fireballVerticalRadius * variation.heightScale * (.28 * fireballCoupling + .84 * easeOut(tick / fireTicks));
    }

    double fireballY(double lift, double shell, double verticalFactor) {
        return Math.max(.35 - ground.clearance, lift + shell * verticalFactor * fireballVerticalRadius / preset.radius);
    }

    double fireballLowerFactor() {
        return Mth.lerp(fireballCoupling, -1, -.42);
    }

    double nuclearCoreHeight(double tick) {
        return Mth.lerp(rise(tick), fireballHeight(0), .78 * height());
    }

    double nuclearGlareGain(double tick) {
        double ascent = smooth((tick - 10) / (peakTick() - 10));
        return (1 - .42 * ascent) * (1 - smooth(nuclearGlareFade(tick)));
    }

    private double nuclearGlareFade(double tick) {
        double dwellEnd = peakTick() + (preset == StrikeImpactVfxPreset.FUSION ? 52 : 44);
        return (tick - dwellEnd) / (preset.glareTicks - dwellEnd);
    }

    double initialGlareRadius() {
        return radius * switch (preset) {
            case CLUSTER, AIRBURST, RAILCANNON -> throw new IllegalArgumentException("Tactical impact in plume renderer");
            case HEAVY -> 2.5;
            case SUPER_HEAVY -> 4.9;
            case FISSION, FUSION -> 2.2; // 2.32 times the initial head radius.
        };
    }

    double burstTicks() {
        return switch (preset) {
            case CLUSTER, AIRBURST, RAILCANNON -> throw new IllegalArgumentException("Tactical impact in plume renderer");
            case HEAVY -> 4.0;
            case SUPER_HEAVY -> 6.0;
            case FISSION -> 6.0;
            case FUSION -> 7.0;
        };
    }

    static double detonationSurge(double age, double burstTicks) {
        return Math.pow(1 - smooth((age - .5) / (burstTicks - .5)), 1.4);
    }

    private double haloSurgeTicks() {
        return switch (preset) {
            case CLUSTER, AIRBURST, RAILCANNON -> throw new IllegalArgumentException("Tactical impact in plume renderer");
            case HEAVY -> 5.5;
            case SUPER_HEAVY -> 9.0;
            case FISSION -> 20.0;
            case FUSION -> 25.0;
        };
    }

    double haloSurge(double age) {
        double hold = switch (preset) {
            case FISSION -> 5.0;
            case FUSION -> 6.0;
            default -> .5;
        };
        return 1 - smooth((age - hold) / (haloSurgeTicks() - hold));
    }

    double nuclearGlareRadius(double tick) {
        double growth = crownRadius(rise(tick)) - crownRadius(0);
        double radiusAtHead = radius * (.95 + .25 * easeOut(tick / 10)) + growth;
        // Keep the full footprint through the first half of the fade.
        return radiusAtHead * (1 - .14 * smooth(2 * nuclearGlareFade(tick) - 1));
    }

    private void fireball(double angle) {
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            boolean hot = age < 11 * variation.burnScale && random.nextDouble() < .42;
            var type = hot ? flame() : random.nextDouble() < .86 ? ModParticleTypes.SMOKE.get() : ModParticleTypes.DUST.get();
            // Blast upward strongly into a vertical smoke fountain rather than pooling horizontally on the floor.
            double speed = hot ? between(.45, 1.15) : between(.25, .82);
            double lift = (hot ? between(.45, 1.35) : between(.85, 2.35)) * variation.heightScale;
            int life = hot ? 18 : gunpowderLife();
            double shell = between(.30, 2.1) * variation.widthScale;
            double h = between(fireballLowerFactor(), 1);
            double y = Mth.lerp(fireballCoupling, fireballY(fireballHeight(age), shell, h),
                    between(1.0, 4.6) * variation.heightScale);
            var p = puff(type, angle, shell, y, speed * variation.widthScale,
                    Mth.lerp(fireballCoupling, h * lift, lift),
                    .52, between(1.85, 3.55), life);
            if (type == ModParticleTypes.SMOKE.get()) {
                float soot = (float) between(.34, .48);
                variation.tint(p, soot, soot * .97f, soot * .95f);
            }
            p.skyward(.89f, 0);
            p.expandFrom(.54f, .90f);
            return;
        }
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            // A narrow incandescent interior leaves the rolling, underlit outer stem visible.
            double h = random.nextDouble();
            double top = height() * rise(age);
            double y = top * (.035 + .86 * h);
            double r = radius * (.18 + .16 * (1 - h)) * Math.sqrt(random.nextDouble());
            var p = puff(flame(), angle, r, y, between(.025, .12), between(.20, .55), .22,
                    radius * between(.17, .30), 17);
            p.tilt(variation, y);
            p.coolFrom(.52 * smooth(age / fireTicks));
            p.curl(Math.cos(angle), Math.sin(angle), .12 * radius, -.8, 1.8);
            p.followCrown(this, height() * h * .75, 0);
            return;
        }
        double burn = (double) age / fireTicks;
        double shellRadius = radius * (.14 + .86*easeOut(age/32.0));
        double h = between(fireballLowerFactor(), 1);
        double shell = shellRadius * between(.35, 1);
        double lift = nuclearCoreHeight(age);
        double y = fireballY(lift, shell, h);
        double size = radius * between(.32, .54);
        size *= .40 + .60*smooth(age/28.);
        double handoff = smooth((burn-.53)/.47);
        size *= 1-.57*handoff;
        double verticalSpeed = between(.045, .22) + (1 - fireballCoupling) * h * .018 * radius * (1 - handoff);
        var p = puff(flame(), angle, shell*Math.sqrt(1-h*h), y,
                radius*between(.002, .012), verticalSpeed, .22, size, (int)(39*(1-.28*handoff)));
        p.tilt(variation, y);
        p.coolFrom(.38*handoff);
        p.curl(Math.cos(angle), Math.sin(angle), size*.57, between(-2.4, -.7), 2.8);
        p.followCrown(this, .78 * height() - fireballHeight(0), 0);
        variation.tint(p, 1, .98f, .99f);
    }

    private double condensationDemand() {
        if (!preset.nuclear()) return 0;
        double total = 0;
        int rings = preset == StrikeImpactVfxPreset.FUSION ? 3 : 2;
        for (int i=0; i<rings; i++) {
            double t = ringAge(age,i);
            ringWeights[i] = smooth(t/.06)*(1-smooth((t-.58)/.42))*7;
            total += ringWeights[i];
        }
        return total;
    }

    private double ringAge(double tick, int ring) {
        return (tick/duration-.075-.073*ring)/.39;
    }

    double ringRadius(double tick, int ring) {
        return preset.radius * variation.ringScale * (.91+.14*ring+1.10*easeOut(ringAge(tick,ring)/.58));
    }

    double ringHeight(double tick, int ring) {
        return height()*rise(tick)*(.38+.16*ring);
    }

    private void condensation() {
        double pick = random.nextDouble()*weights[Layer.WILSON.ordinal()];
        int ring = 0;
        while (ring < 2 && pick >= ringWeights[ring]) pick -= ringWeights[ring++];
        double a = bearing + ringSamples[ring]++ * 2.3999632297 + between(-.03,.03);
        double r = ringRadius(age,ring)*(1+.042*variation.scallop(a, age)+between(-.024,.024));
        double h = ringHeight(age,ring) + radius*(.046*Math.sin(3*a + variation.scallopPhase)+between(-.024,.024));
        var p = puff(ModParticleTypes.BRIGHT_CLOUD.get(), a,r,h,.015,.016,.14,
                radius*between(.062,.11), 33);
        p.tilt(variation, h);
        p.followRing(this,ring,a);
    }

    private void sparks(double angle) {
        if (fireRain != null) {
            fireRain.emit(this);
            return;
        }
        double r = radius;
        double speed = r*between(.055, .17);
        var p = puff(ModParticleTypes.SPARK.get(), angle, r*between(.03, .42), r*between(.08, .42),
                speed, Math.sqrt(r)*between(.48, 1.25), 0, between(.37, 1.05), (int) between(10, 22));
        p.skyward(.89f, .024);
    }

    private void skirt(double angle) {
        double bank = .5 + .5 * variation.scallop(angle, age);
        double fraction = between(.71+.09*bank, .98);
        double size = between(.037, .066) * groundRing * Mth.lerp(dustCoupling, .62, 1);
        var type = preset.nuclear() && (age > 26 || bank > .48)
                ? ModParticleTypes.BRIGHT_CLOUD
                : preset == StrikeImpactVfxPreset.HEAVY && random.nextDouble() < .52
                        ? ModParticleTypes.SMOKE
                        : ModParticleTypes.DUST;
        var contact = ground.dust(angle, age, fraction, this::front);
        if (contact == null || !dustReached(contact.distance(), contact.y())) return;
        double r = contact.distance();
        double surface = contact.y();
        var p = puff(type.get(), angle, r, surface + size*.54,
                between(.001, .025), between(.012, .054), .22, size,
                (capRadius==0 ? (int) between(58, 86) : (int)(preset.tailTicks*.56)));
        if (type == ModParticleTypes.SMOKE) {
            float soot = (float) between(.38, .52);
            variation.tint(p, soot, soot * .96f, soot * .93f);
        } else if (!preset.nuclear()) {
            float ash = (float) between(.68, .82);
            variation.tint(p, ash, ash * .94f, ash * .88f);
        }
        p.curl(Math.cos(angle), Math.sin(angle), size*.58, -1.3, 4.1);
        p.followFront(this, fraction, (float) between(1.03, 1.5), contact);
    }

    private void machWisp(double angle, double radius, boolean shear) {
        if (!shear) radius = ground.machRadius(angle, radius);
        if (!Double.isFinite(radius)) return;
        double y = ground.offset(angle, radius);
        if (!Double.isFinite(y)) return;
        boolean vapor = random.nextBoolean();
        double size = shear ? between(.45, 1.05) : between(1.35, 3.2);
        var p = particle(vapor ? ModParticleTypes.BRIGHT_CLOUD.get() : ModParticleTypes.DUST.get(),
                angle, radius, y + size*.35, shear ? between(1.6, 2.5) : between(.65, 1.35),
                between(.06, .22), .10, size, shear ? 6 : 5);
        p.expandFrom(.80f, vapor ? .78f : .65f);
        p.quickMist();
        // Interpolate the first sweep over the same simulation interval as the dome.
        if (!shear) {
            double previous = shockRadius(age);
            previous = Math.sqrt(Math.max(0, previous*previous - y*y));
            double oldY = ground.offset(angle, previous);
            if (Double.isFinite(oldY) && !ImpactGround.cliff(oldY, y, Math.abs(radius - previous))) {
                p.sweptFrom(pos.x + Math.cos(angle)*previous, pos.y + oldY + size*.35,
                        pos.z + Math.sin(angle)*previous);
            }
        }
    }

    private void groundDust(double angle) {
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            // Light, rising crater-rim smoke collar that lifts off the ground instead of clumping flat.
            double r = Math.min(radius, front(age)) * between(.22, .85) * Math.sqrt(random.nextDouble());
            double floor = ground.offset(angle, r);
            if (!dustReached(r, floor)) return;
            double y = floor + between(1.2, 4.8);
            var type = random.nextDouble() < .82 ? ModParticleTypes.SMOKE.get() : ModParticleTypes.DUST.get();
            var p = puff(type, angle, r, y, between(.06, .22), between(.16, .42), .55,
                    between(1.85, 3.4) * Mth.lerp(dustCoupling, .62, 1), (int) between(78, 117));
            if (type == ModParticleTypes.SMOKE.get()) {
                float soot = (float) between(.34, .48);
                variation.tint(p, soot, soot * .98f, soot * .96f);
            }
            p.skyward(.94f, 0);
            p.expandFrom(.50f, .86f);
            return;
        }
        double wake = random.nextDouble();
        double r = front(age)*wake*wake*.79;
        double size = radius*between(.19, .37)*(1-.32*wake) * Mth.lerp(dustCoupling, .62, 1);
        boolean superHeavy = preset == StrikeImpactVfxPreset.SUPER_HEAVY;
        if (superHeavy) {
            double decay = superHeavyBaseDecay();
            r *= 1 - .55 * decay;
            size *= 1 - .40 * decay;
        }
        boolean soot = (superHeavy && random.nextDouble() < .68)
                || (wake < .35 && age < fireTicks && random.nextDouble() < .34);
        double floor = ground.offset(angle, r);
        if (!dustReached(r, floor)) return;
        var p = puff(soot ? ModParticleTypes.SMOKE.get() : ModParticleTypes.DUST.get(), angle, r,
                floor+size*.50, between(.013, .081), between(.009, .039), .2, size,
                (int)(preset.tailTicks*.62));
        if (preset.nuclear()) p.fromSurface(ground, pos.y + floor, 1);
        p.curl(Math.cos(angle), Math.sin(angle), size*.47, -.85, 2.8);
        if (soot && superHeavy) {
            tintSuperHeavySmoke(p);
        } else {
            float shade = (float) between(.90, 1);
            variation.tint(p, shade, shade, shade);
        }
    }

    private void tintSuperHeavySmoke(ImpactParticle p) {
        float grey = (float) between(.49, .64);
        variation.tint(p, grey, grey * .98f, grey * .95f);
    }

    private void column(double angle,double h) {
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            // Tall, vertically expanding dark artillery smoke plume rising 20-34 blocks into the sky.
            double riseTop = (10.0 + 21.0 * easeOut(age / (40 * variation.durationScale))) * variation.heightScale;
            double spread = (.16 + .62 * Math.pow(h, .85)) * radius * (.72 + .45 * easeOut(age / 48.0));
            double r = spread * (1 + .13 * variation.scallop(angle, age)) * Math.sqrt(random.nextDouble());
            double floor = fireballCoupling > 0 ? ground.offset(angle, r) : 0;
            double y = (Double.isFinite(floor) ? fireballCoupling * floor : 0) + 2.2 + h * riseTop;
            boolean ember = age < 18 * variation.burnScale && h < .28 && random.nextDouble() < .26;
            var type = ember ? ModParticleTypes.UNDERLIT_SMOKE.get() : ModParticleTypes.SMOKE.get();
            double lift = between(.20, .58) * (.65 + .70 * h);
            double speed = between(.04, .18) * (.45 + .85 * h);
            var p = puff(type, angle, r, y, speed, lift, .55 + .55 * h,
                    between(2.0, 4.1) * (.85 + .35 * h), gunpowderLife());
            if (!ember) {
                float soot = (float) between(.34, .50);
                variation.tint(p, soot, soot * .98f, soot * .96f);
            }
            p.tilt(variation, h * riseTop);
            p.skyward(.955f, 0);
            p.expandFrom(.52f, .88f);
            return;
        }
        double columnHeight = rise(age)*height()*.94;
        if (preset.nuclear()) {
            double underside = nuclearCoreHeight(age) - .72 * undersideDepth();
            columnHeight = Mth.lerp(fireballCoupling, underside, columnHeight);
        }
        boolean superHeavy = preset == StrikeImpactVfxPreset.SUPER_HEAVY;
        boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
        double neck, offsetX, offsetZ;
        double y = h*columnHeight;
        double lowerStem = 0;
        double pinch = 0;
        if (superHeavy) {
            // The head leans downwind while the lowest rolls thin out and lift away.
            double decay = superHeavyBaseDecay();
            lowerStem = 1 - smooth(h / .68);
            pinch = decay * lowerStem;
            neck = (.54 + .25 * (1 - h) + .05 * Math.sin(3 * h + bearing)) * (1 - .65 * pinch);
            offsetX = radius * .08 * h * Math.cos(bearing);
            offsetZ = radius * .08 * h * Math.sin(bearing);
            y += columnHeight * .14 * decay * (1 - h);
        } else {
            neck = .27 + .25 * h * h * h + .32 * (1 - h) * (1 - h);
            offsetX = radius * .14 * h * Math.sin(6 * h - variation.swirl * age * .023 + bearing);
            offsetZ = radius * .11 * h * Math.cos(5 * h + bearing);
        }
        double stemRadius = radius * neck * (1 + .06 * variation.scallop(angle, age));
        if (preset.nuclear()) stemRadius *= Mth.lerp(dustCoupling, .38, 1);
        double r = stemRadius * Math.sqrt(random.nextDouble());
        // Keep a continuous core down in the bowl, tapering out to the original column width.
        if (preset.nuclear()) r *= 1 - .58 * GroundSmoke.supportWeight(h);
        double px = Math.cos(angle) * r + offsetX;
        double pz = Math.sin(angle) * r + offsetZ;
        Vec3 root = null;
        if (preset.nuclear()) {
            root = ground.root(pos.x + Math.cos(angle) * r, pos.z + Math.sin(angle) * r);
            if (root == null) root = ground.root(pos.x, pos.z);
            if (root == null || !dustReached(Math.hypot(root.x - pos.x, root.z - pos.z), root.y - pos.y)) return;

            Vec3 neckCenter = pos.add(
                    offsetX + variation.leanX * columnHeight, columnHeight, offsetZ + variation.leanZ * columnHeight);
            // The skirt can spread at the surface while the fireball is still rising through water.
            if (ground.belowWaterSurface(root, neckCenter.y)) return;
            var point = ImpactGround.stem(root, neckCenter, h);
            y = point.y - pos.y;
            px = point.x - pos.x;
            pz = point.z - pos.z;
            bounds = ImpactGround.encloseRoot(bounds, root.y, radius);
        }
        double hotCore = (1 - smooth((double)age/fireTicks)) * (superHeavy ? 1 : fireballCoupling);
        boolean burning = r < stemRadius*(superHeavy ? .76 : .71) && random.nextDouble() < hotCore*(superHeavy ? .78 : .72);
        boolean underlit = superHeavy && !burning && hotCore > .18 && random.nextDouble() < .82 * hotCore;
        double whiteThreshold = fusion ? -.42 : -.18;
        boolean sun = preset.nuclear() && Math.cos(angle-bearing) > whiteThreshold && age > fireTicks*.35;
        boolean paleDust = preset.nuclear() && random.nextDouble() < (1 - fireballCoupling) * (1 - h);
        var type = burning ? flame()
                : underlit ? ModParticleTypes.UNDERLIT_SMOKE.get()
                : paleDust ? ModParticleTypes.DUST.get()
                : sun ? ModParticleTypes.BRIGHT_CLOUD.get() : ModParticleTypes.SMOKE.get();
        double size = radius*(superHeavy ? between(.18, .36)*(1-.50*pinch) : between(.15, .32));
        if (preset.nuclear()) size *= Mth.lerp(dustCoupling, .48, 1);
        double lift = burning ? .22 : .072 + .055*lowerStem + .085*pinch;
        int life = burning ? 26 : (int)(preset.tailTicks*.77*(1-.30*lowerStem-.30*pinch));
        var p = puff(
                type,
                Math.atan2(pz, px),
                Math.hypot(px, pz),
                y,
                between(.004, .045),
                lift,
                preset.nuclear() ? h : h + .2,
                size,
                life);
        if (!preset.nuclear()) p.tilt(variation, y);
        double followWeight = GroundSmoke.supportWeight(h);
        if (root != null && followWeight > 0) {
            double surface = ground.tangent(pos.x + px, pos.z + pz);
            if (Double.isFinite(surface)) p.fromSurface(ground, surface, followWeight);
        }
        if (superHeavy && type == ModParticleTypes.SMOKE.get()) {
            tintSuperHeavySmoke(p);
        }
    }

    private double undersideDepth() {
        return radius * (.16 + .57 * easeOut(age / 30.));
    }

    private void airborneColumn(double angle, double h) {
        double rise = rise(age);
        double head = nuclearCoreHeight(age);
        double spread = crownRadius(rise) * (.92 + .05 * variation.scallop(angle, age));
        double depth = undersideDepth();
        if (random.nextDouble() < .50 * smooth(rise / .64)) {
            // The tip lifts off with the head and thins first. Its wisps live for less time.
            double base = head - depth;
            double length = .57 * height() * rise;
            double y = base - length * (1 - h);
            double r = spread * (.015 + .17 * h * h) * Math.sqrt(random.nextDouble());
            var p = puff(ModParticleTypes.SMOKE.get(), angle, r, y, .015, between(.08, .22),
                    1 - .5 * h, radius * between(.05, .13) * (.30 + h), (int)(22 + 52 * h));
            p.tilt(variation, y);
            p.expandFrom(.54f, (float)(.18 + .36 * h));
            return;
        }
        // Sample the whole lower hemisphere, then turn its underside inwards and upwards.
        double band = Math.sqrt(1 - h * h);
        double y = head - depth * h;
        var type = age < fireTicks && random.nextDouble() < .55 * (1 - smooth(age / fireTicks))
                ? flame() : ModParticleTypes.UNDERLIT_SMOKE.get();
        var p = puff(type, angle, spread * band, y, .02, .04, .36,
                radius * between(.12, .24), (int)(.36 * preset.tailTicks));
        p.tilt(variation, y);
        p.curl(Math.cos(angle), Math.sin(angle), spread * .19, -Math.acos(band), -2.9);
        p.followCrown(this, .78 * height(), .76 * capRadius * band);
    }

    private void crown(double angle) {
        double rise = rise(age);
        double t = (double) age/duration;
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            // Broad lobes share a filled center and roll down gently at the shoulders.
            double burst = .34 + .66 * rise;
            double lobe = .65*Math.cos(angle-bearing) + .35*variation.scallop(angle, age);
            double outer = 1.35 * capRadius * burst * (1 + .12*lobe);
            double fraction = Math.pow(random.nextDouble(), .62);
            double r = outer * fraction;
            double y = height() * rise * (.74 + .26*random.nextDouble() - .08*fraction*fraction + .03*lobe);
            double size = radius * between(.24, .44);
            double hot = 1 - smooth((age - 8) / (.78 * fireTicks));
            boolean flame = random.nextDouble() < hot * (.92 - .55 * fraction);
            boolean underlit = !flame && random.nextDouble() < .91 * hot;
            var type = flame ? ModParticleTypes.FIRE : underlit ? ModParticleTypes.UNDERLIT_SMOKE : ModParticleTypes.SMOKE;
            var p = puff(type.get(), angle, r, y, between(.015, .065), between(.025, .09), .52, size,
                    flame ? 20 : underlit ? 34 : (int) (preset.tailTicks * .82));
            if (type == ModParticleTypes.SMOKE) tintSuperHeavySmoke(p);
            p.tilt(variation, y);
            p.followCrown(this, y / rise, .66 * 1.35 * capRadius * fraction);
            p.curl(Math.cos(angle), Math.sin(angle), size * .45, between(-1.4, 1.8), 1.45);
            return;
        }
        double outer = crownRadius(rise);
        boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
        boolean lower = random.nextDouble() < (fusion ? .21 : .24);
        double scallop = variation.scallop(angle, age);
        // Most of the mass turns around the outside of a broad, closed crown.
        boolean rim = random.nextDouble() < .67;
        double band = (rim ? between(.66, .92) : .79*Math.sqrt(random.nextDouble())) + .034*scallop;
        double tube = outer*(rim ? between(.11, .17) : .08);
        double phase = lower ? between(-2.76, -1.20) : between(-.14, 2.65);
        double vault = .81 + .18*(1-band*band) + .026*scallop - (lower ? .075 : 0);
        double r = outer*band + tube*Math.cos(phase);
        double y = height()*rise*vault + .72*tube*Math.sin(phase);
        boolean hero = !lower && random.nextDouble() < .095;
        double size = outer*(hero ? between(.24, .33) : lower ? between(.095,.18) : between(.13,.24));
        // Let heat show through the filled center while the upper rim stays ivory.
        double hotShare = lower ? .92 : rim ? 0 : (fusion ? .18 : .32);
        boolean glowing = hotShare > 0 && random.nextDouble() < hotShare*(1-smooth((t-.42)/.56));
        double sunlight = .56*Math.sin(phase) + .29*Math.cos(angle-bearing) + .12*scallop;
        // Nuclear caps favor bright ivory/white cloud mass (highest on fusion).
        double whiteCut = fusion ? -.48 : -.28;
        var type = glowing ? ModParticleTypes.UNDERLIT_SMOKE
                : !lower && sunlight > whiteCut ? ModParticleTypes.BRIGHT_CLOUD : ModParticleTypes.SMOKE;
        var p = puff(type.get(), angle, r, y, .004, .014, .45, size, (int)(preset.tailTicks*.79));
        p.curl(Math.cos(angle), Math.sin(angle), tube, phase, lower ? 1.38 : 2.65);
        p.tilt(variation, y);
        p.followCrown(this, height()*vault, .76*capRadius*band);
        if (glowing) {
            variation.tint(p, 1, fusion ? .97f : .90f, fusion ? .92f : .78f);
        } else if (fusion && type == ModParticleTypes.BRIGHT_CLOUD) {
            variation.tint(p, 1f, .97f, .91f);
        }
    }
}
