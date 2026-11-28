package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ImpactPlume {
    private static final double TAU = Math.PI * 2;
    private enum Layer { FIREBALL, SPARKS, SKIRT, BASE, COLUMN, CROWN, WILSON }
    private static final Layer[] LAYERS = Layer.values();

    private final ClientLevel level;
    final Vec3 pos;
    final StrikeImpactVfxPreset preset;
    final float intensity;
    final ImpactGround ground;
    final AABB bounds;
    // The visible shell dissipates here. Its acoustic front continues at sound speed.
    private static final double SOUND_SPEED = 17.15;
    final double shockRange;
    private final double machExcess, sonicTick;
    int arrivalTick;
    private boolean shedShear;
    private int stemRequests, shearRequests;
    private double shearRadius, shearAngle;
    final double bearing;
    // Constructed on the client thread. Do not reset the sequence on a world or resource reload.
    private static long nextInstance;
    final ImpactVariation variation;
    private final SplittableRandom random;
    final double radius, height;
    final int duration;
    private final double capRadius, groundRing, fireTicks;
    private final int fireballVerticalRadius;
    private final double[] weights = new double[LAYERS.length];
    private final double windX, windZ;
    private final ImpactTrail[] trails;
    private final ImpactFireRain fireRain;
    ImpactGeometry.ArcPulse ignitionArcs;
    private final int[] ringSamples = new int[3];
    private final double[] ringWeights = new double[3];
    private int trailRequests, diffuseRequests;
    private double weightSum, remainder;
    int age;

    ImpactPlume(ClientboundStratagemImpactFxPacket packet, Minecraft mc) {
        level = mc.level;
        pos = new Vec3(packet.x(), packet.y(), packet.z());
        preset = packet.preset();
        intensity = packet.intensity();
        random = new SplittableRandom(instanceSeed(pos, level.getGameTime(), preset.id, nextInstance++));
        variation = new ImpactVariation(preset, random);
        radius = preset.radius * variation.widthScale;
        fireballVerticalRadius = switch (preset) {
            case FISSION -> 28;
            case FUSION -> 38;
            default -> preset.radius;
        };
        height = preset.height * variation.heightScale;
        capRadius = preset.capRadius * variation.widthScale;
        duration = variation.duration;
        groundRing = preset.ring * variation.ringScale;
        fireTicks = preset.fireTicks * variation.burnScale;
        bearing = random.nextDouble() * TAU;
        double wind = preset == StrikeImpactVfxPreset.HEAVY ? .20 : .11;
        windX = wind * Math.cos(bearing);
        windZ = wind * Math.sin(bearing);
        boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
        shockRange = preset.nuclear() ? (fusion ? 220 : 155) * variation.ringScale : 0;
        machExcess = fusion ? 1.35 : 1.0;
        sonicTick = shockRange / (SOUND_SPEED * (1 + machExcess / 3));
        ground = new ImpactGround(mc.level, mc.player, pos, groundRing);
        int count = variation.trailCount;
        trails = new ImpactTrail[count];
        for (int i=0; i<count; i++) trails[i] = new ImpactTrail(i,count,this,random);
        fireRain = preset.nuclear() ? new ImpactFireRain(new SplittableRandom(Double.doubleToLongBits(bearing))) : null;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        arrivalTick = preset.nuclear() ? Integer.MAX_VALUE : (int) Math.ceil(pos.distanceTo(eye) / SOUND_SPEED);
        checkArrival(eye);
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
        Vec3 top = preset.nuclear() ? pos.add(variation.leanX * height, height, variation.leanZ * height)
                : pos.add(0, height, 0);
        bounds = new AABB(pos, top).inflate(extent);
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
        double u = Math.clamp(t, 0, 1);
        return u*u*(3-2*u);
    }

    static double easeOut(double t) {
        double rest = 1 - Math.clamp(t, 0, 1);
        return 1 - rest * rest;
    }

    double shockRadius(double tick) {
        if (tick <= 0) return 0;
        if (tick >= sonicTick) return shockRange + SOUND_SPEED * (tick - sonicTick);
        // Integral of c * (1 + excess * (1 - t/T)^2), with continuous speed at T.
        double u = tick / sonicTick;
        return SOUND_SPEED * tick * (1 + machExcess * (1 - u + u*u/3));
    }

    void checkArrival(Vec3 eye) {
        if (arrivalTick == Integer.MAX_VALUE && pos.distanceTo(eye) <= shockRadius(age)) arrivalTick = age;
    }

    double front(double tick) {
        // A hard initial shove hands off to a long, decelerating ground roll.
        return groundRing * (.25*easeOut(tick/26) + .75*easeOut(tick/waveTicks()));
    }

    double waveTicks() {
        return preset == StrikeImpactVfxPreset.HEAVY ? 46 * variation.durationScale : duration * .70;
    }

    double debrisFloor(double angle, double distance) {
        // The large landing arcs continue beyond the dust ring's sampled terrain.
        if (preset != StrikeImpactVfxPreset.HEAVY && distance > groundRing) {
            double surface = ground.surfaceHeight(level, pos, Math.cos(angle)*distance, Math.sin(angle)*distance);
            if (Double.isFinite(surface)) return surface;
        }
        return ground.offset(angle, distance);
    }

    private double superHeavyBaseDecay() {
        return smooth(((double) age / duration - .32) / .48);
    }

    double peakTick() {
        return .50 * duration;
    }

    double rise(double tick) {
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            return .42*easeOut(tick/60) + .58*easeOut(tick/(duration*.64));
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
        weights[Layer.SPARKS.ordinal()] = 11*(1-easeOut(age/19.));
        if (fireRain != null) weights[Layer.SPARKS.ordinal()] += fireRain.weight(this, t);
        double dust = mushroom ? 12*(1-easeOut(age/waveTicks())) : 12*(1-easeOut(plumeAge/35.));
        weights[Layer.SKIRT.ordinal()] = ground.connected ? dust : 0;
        // 380mm sends most residual smoke upward in a tall rising plume instead of pooling in a flat heap on the ground.
        double base = superHeavy ? 4.2*(1-superHeavyBaseDecay()) : 2.5;
        weights[Layer.BASE.ordinal()] = heavy ? 3.5*(1-easeOut(plumeAge/30.)) : (ground.connected && mushroom ? base*release : 0);
        weights[Layer.COLUMN.ordinal()] = heavy ? 17*smooth((age-1)/6.)*(1-easeOut(plumeAge/42.))
                : mushroom ? afterStrike*((superHeavy ? 11 : 7)+10*fire)*release : 0;
        weights[Layer.CROWN.ordinal()] = superHeavy ? (5.5+4*fire)*smooth((t-.05)/.11)*(1-smooth((t-.38)/.42))
                : preset.nuclear() ? (9.5+5*fire)*smooth((t-.056)/.12)*release : 0;
        weights[Layer.WILSON.ordinal()] = condensationDemand();
        weightSum = 0;
        for (double weight : weights) weightSum += weight;
        double distance = pos.distanceTo(eye);
        double lod = Mth.clampedLerp(1, .24, (distance - groundRing - 45) / 135);
        double requested = weightSum * intensity * lod * .59 / qualityDivisor + remainder;
        diffuseRequests = (int) requested;
        remainder = requested - diffuseRequests;
        trailRequests = 0;
        for (var trail : trails) {
            if (trail.active(this)) trailRequests += trail.steps(age);
        }
        trailRequests = (int)Math.ceil(trailRequests*lod/qualityDivisor);
        stemRequests = shearRequests = 0;
        if (ground.connected && shockRange > 0 && age < sonicTick) {
            stemRequests = (int)Math.ceil(20 * lod * intensity / qualityDivisor);
            var player = Minecraft.getInstance().player;
            if (player != null && !shedShear) {
                double dx = player.getX() - pos.x, dz = player.getZ() - pos.z;
                shearRadius = Math.hypot(dx, dz);
                shearAngle = Math.atan2(dz, dx);
                double height = player.getY() - pos.y;
                double distanceToFeet = Math.hypot(shearRadius, height);
                if (distanceToFeet >= shockRadius(age)-3 && distanceToFeet <= Math.min(shockRange, shockRadius(age+1))
                        && Math.abs(height - ground.sweepHeight(level, pos, shearAngle, shearRadius)) < 7) {
                    shearRequests = (int)Math.ceil(4 * intensity / qualityDivisor);
                }
            }
        }
        return diffuseRequests + trailRequests + stemRequests + shearRequests;
    }

    void emit(int count) {
        int requests = trailRequests + diffuseRequests;
        if (stemRequests > 0 && count > 0) {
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
        if (trailBudget>0) {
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
                case COLUMN -> column(angle);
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
        return particle(type, angle, radius, y, speed, lift, wind, Math.min(preset.nuclear() ? 38 : 24, size*scale), ticks);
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

    double fireballHeight(double tick) {
        return fireballVerticalRadius * variation.heightScale * (.28 + .84*easeOut(tick/fireTicks));
    }

    double nuclearCoreHeight(double tick) {
        return Mth.lerp(rise(tick), fireballHeight(0), .78 * height);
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
            case HEAVY -> 2.5;
            case SUPER_HEAVY -> 3.8;
            case FISSION, FUSION -> 2.2; // 2.32 times the initial head radius.
        };
    }

    double burstTicks() {
        return switch (preset) {
            case HEAVY -> 4.0;
            case SUPER_HEAVY -> 4.5;
            case FISSION -> 6.0;
            case FUSION -> 7.0;
        };
    }

    static double detonationSurge(double age, double burstTicks) {
        return Math.pow(1 - smooth((age - .5) / (burstTicks - .5)), 1.4);
    }

    private double haloSurgeTicks() {
        return switch (preset) {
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
            var p = puff(type, angle, between(.30, 2.1) * variation.widthScale, between(1.0, 4.6) * variation.heightScale,
                    speed * variation.widthScale, lift,
                    .52, between(1.85, 3.55), life);
            if (type == ModParticleTypes.SMOKE.get()) {
                float soot = (float) between(.34, .48);
                variation.tint(p, soot, soot * .97f, soot * .95f);
            }
            p.skyward(.89f, 0);
            p.expandFrom(.54f, .90f);
            return;
        }
        double burn = (double) age / fireTicks;
        double shellRadius = radius * (.14 + .86*easeOut(age/32.0));
        double h = between(-.42, 1);
        double shell = shellRadius * between(.35, 1);
        double lift = preset.nuclear() ? nuclearCoreHeight(age) : fireballHeight(age);
        double y = Math.max(.35, lift + shell*h * ((double) fireballVerticalRadius / preset.radius));
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            // Keep the core continuous as it narrows into the rising smoke.
            double level = random.nextDouble();
            double coreHeight = (.88*rise(age) + .36*(1-easeOut(burn))*smooth((age-6)/14.))*height;
            y = level*coreHeight;
            shell = shellRadius*(.32 + .39*(1-level) + .06*Math.sin(level*3+bearing));
        }
        double size = radius * (preset.nuclear() ? between(.32, .54) : between(.23, .46));
        size *= .40 + .60*smooth(age/28.);
        double handoff = smooth((burn-.53)/.47);
        size *= 1-.57*handoff;
        var p = puff(flame(), angle, shell*Math.sqrt(1-h*h), y,
                radius*between(.002, .012), between(.045, .22), .22, size,
                (int)((preset.nuclear() ? 39 : 22)*(1-.28*handoff)));
        p.tilt(variation, y);
        p.coolFrom(.38*handoff);
        p.curl(Math.cos(angle), Math.sin(angle), size*.57, between(-2.4, -.7), 2.8);
        if (preset.nuclear()) p.followCrown(this, .78 * height - fireballHeight(0), 0);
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
        return height*rise(tick)*(.38+.16*ring);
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
        if (fireRain != null && fireRain.started(this)) {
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
        double r = front(age)*fraction;
        double size = between(.037, .066)*groundRing;
        var type = preset.nuclear() && (age > 26 || bank > .48) ? ModParticleTypes.BRIGHT_CLOUD
                : preset == StrikeImpactVfxPreset.HEAVY && random.nextDouble() < .52 ? ModParticleTypes.SMOKE
                : ModParticleTypes.DUST;
        var p = puff(type.get(), angle, r, ground.offset(angle, r) + size*(.38+.46*bank),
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
        p.followFront(this, fraction, (float) between(1.03, 1.5));
    }

    private void machWisp(double angle, double radius, boolean shear) {
        double y = ground.sweepHeight(level, pos, angle, radius);
        if (!Double.isFinite(y)) return;
        if (!shear) {
            if (Math.abs(y) >= radius) return;
            // Intersect the spherical shell with the sampled ground elevation.
            radius = Math.sqrt(radius*radius - y*y);
            y = ground.surfaceHeight(level, pos, Math.cos(angle)*radius, Math.sin(angle)*radius);
            if (!Double.isFinite(y)) return;
        }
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
            double oldY = ground.surfaceHeight(level, pos, Math.cos(angle)*previous, Math.sin(angle)*previous);
            if (Double.isFinite(oldY)) {
                p.sweptFrom(pos.x + Math.cos(angle)*previous, pos.y + oldY + size*.35,
                        pos.z + Math.sin(angle)*previous);
            }
        }
    }

    private void groundDust(double angle) {
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            // Light, rising crater-rim smoke collar that lifts off the ground instead of clumping flat.
            double r = radius * between(.22, .85) * Math.sqrt(random.nextDouble());
            double y = (ground.connected ? ground.offset(angle, r) : 0) + between(1.2, 4.8);
            var type = random.nextDouble() < .82 ? ModParticleTypes.SMOKE.get() : ModParticleTypes.DUST.get();
            var p = puff(type, angle, r, y, between(.06, .22), between(.16, .42), .55,
                    between(1.85, 3.4), (int) between(78, 117));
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
        double size = radius*between(.19, .37)*(1-.32*wake);
        boolean superHeavy = preset == StrikeImpactVfxPreset.SUPER_HEAVY;
        if (superHeavy) {
            double decay = superHeavyBaseDecay();
            r *= 1 - .55*decay;
            size *= 1 - .40*decay;
        }
        boolean soot = (superHeavy && random.nextDouble() < .68)
                || (wake < .35 && age < fireTicks && random.nextDouble() < .34);
        var p = puff(soot ? ModParticleTypes.SMOKE.get() : ModParticleTypes.DUST.get(), angle, r,
                ground.offset(angle,r)+size*.25, between(.013, .081), between(.009, .039), .2, size,
                (int)(preset.tailTicks*.62));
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

    private void column(double angle) {
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            // Tall, vertically expanding dark artillery smoke plume rising 20-34 blocks into the sky.
            double h = random.nextDouble();
            double riseTop = (10.0 + 21.0 * easeOut(age / (40 * variation.durationScale))) * variation.heightScale;
            double spread = (.16 + .62 * Math.pow(h, .85)) * radius * (.72 + .45 * easeOut(age / 48.0));
            double r = spread * (1 + .13 * variation.scallop(angle, age)) * Math.sqrt(random.nextDouble());
            double y = (ground.connected ? ground.offset(angle, r) : 0) + 2.2 + h * riseTop;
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
        double h = random.nextDouble();
        double columnHeight = rise(age)*height*.94;
        boolean superHeavy = preset == StrikeImpactVfxPreset.SUPER_HEAVY;
        boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
        double neck, offsetX, offsetZ;
        double y = h*columnHeight;
        double lowerStem = 0;
        double pinch = 0;
        if (superHeavy) {
            // The head leans downwind while the lowest rolls thin out and lift away.
            double decay = superHeavyBaseDecay();
            lowerStem = 1-smooth(h/.68);
            pinch = decay*lowerStem;
            neck = (.54 + .25*(1-h) + .05*Math.sin(3*h+bearing))*(1-.65*pinch);
            offsetX = radius*.08*h*Math.cos(bearing);
            offsetZ = radius*.08*h*Math.sin(bearing);
            y += columnHeight*.14*decay*(1-h);
        } else {
            neck = .27 + .25*h*h*h + .32*(1-h)*(1-h);
            offsetX = radius*.14*Math.sin(6*h - variation.swirl*age*.023 + bearing);
            offsetZ = radius*.11*Math.cos(5*h+bearing);
        }
        double stemRadius = radius * neck * (1 + .06 * variation.scallop(angle, age));
        double r = stemRadius * Math.sqrt(random.nextDouble());
        double px = Math.cos(angle)*r + offsetX;
        double pz = Math.sin(angle)*r + offsetZ;
        double hotCore = 1-smooth((double)age/fireTicks);
        boolean burning = r < stemRadius*(superHeavy ? .76 : .71) && random.nextDouble() < hotCore*(superHeavy ? .78 : .72);
        boolean underlit = superHeavy && !burning && hotCore > .18 && random.nextDouble() < .36 * hotCore;
        double whiteThreshold = fusion ? -.42 : -.18;
        boolean sun = preset.nuclear() && Math.cos(angle-bearing) > whiteThreshold && age > fireTicks*.35;
        var type = burning ? flame()
                : underlit ? ModParticleTypes.UNDERLIT_SMOKE.get()
                : sun ? ModParticleTypes.BRIGHT_CLOUD.get() : ModParticleTypes.SMOKE.get();
        double size = radius*(superHeavy ? between(.18, .36)*(1-.50*pinch) : between(.15, .32));
        double lift = burning ? .22 : .072 + .055*lowerStem + .085*pinch;
        int life = burning ? 26 : (int)(preset.tailTicks*.77*(1-.30*lowerStem-.30*pinch));
        var p = puff(type, Math.atan2(pz, px), Math.hypot(px, pz), y, between(.004, .045),
                lift, h+.2, size, life);
        p.tilt(variation, y);
        if (superHeavy && type == ModParticleTypes.SMOKE.get()) {
            tintSuperHeavySmoke(p);
        }
    }

    private void crown(double angle) {
        double rise = rise(age);
        double t = (double) age/duration;
        if (preset == StrikeImpactVfxPreset.SUPER_HEAVY) {
            // Broad lobes share a filled center and roll down gently at the shoulders.
            double burst = .34 + .66 * rise;
            double lobe = .65*Math.cos(angle-bearing) + .35*variation.scallop(angle, age);
            double outer = capRadius * burst * (1 + .12*lobe);
            double fraction = Math.pow(random.nextDouble(), .62);
            double r = outer * fraction;
            double y = height * rise * (.74 + .26*random.nextDouble() - .08*fraction*fraction + .03*lobe);
            double size = radius * between(.24, .44);
            double hot = 1.0 - smooth((double) age / (fireTicks * 1.45));
            boolean glowing = random.nextDouble() < .52 * hot;
            boolean paleAsh = !glowing && random.nextDouble() < .10;
            var type = glowing ? ModParticleTypes.UNDERLIT_SMOKE
                    : paleAsh ? ModParticleTypes.DUST : ModParticleTypes.SMOKE;
            var p = puff(type.get(), angle, r, y, between(.015, .065), between(.025, .09), .52, size,
                    (int) (preset.tailTicks * .82));
            if (type == ModParticleTypes.SMOKE) {
                tintSuperHeavySmoke(p);
            } else if (glowing) {
                variation.tint(p, 1f, .82f, .64f);
            }
            p.tilt(variation, y);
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
        double y = height*rise*vault + .72*tube*Math.sin(phase);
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
        p.followCrown(this, height*vault, .76*capRadius*band);
        if (glowing) {
            variation.tint(p, 1, fusion ? .60f : .90f, fusion ? .41f : .78f);
        } else if (fusion && type == ModParticleTypes.BRIGHT_CLOUD) {
            variation.tint(p, 1f, .97f, .91f);
        }
    }
}
