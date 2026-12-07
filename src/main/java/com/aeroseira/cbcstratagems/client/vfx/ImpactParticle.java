package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class ImpactParticle extends TextureSheetParticle {
    private static final Map<SimpleParticleType, SpriteSet> SPRITES = new IdentityHashMap<>();
    private final SpriteSet sprites;
    private final boolean spark;
    private final boolean emissive;
    // ParticleEngine owns command-spawned particles. Its render callback only enqueues
    // them; the same sorted late pass draws both those sprites and the plume's sprites.
    private static final ParticleRenderType DEFERRED = (tessellator, textures) ->
            tessellator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
    private final int frames;
    private final float spin;
    private double directionX, directionZ, tubeRadius, phase, angularSpeed;
    private ImpactPlume plume;
    private float skirtWidth;
    private ImpactGround.SkirtRoll skirtRoll;
    private ImpactGround rootGround;
    private ImpactGround.Support support;
    private int fadeOut;
    private float opacity = 1;
    private float fadeInTicks;
    private double windX, windZ;
    private float weathering, firstPage;
    private int emissionTick, ring = -1;
    private double riseHeight, spreadRadius;
    private int lightAge = -1;
    private int surfaceLight;
    private static long nextId;
    final long id = nextId++;
    private double viewDepth;
    private float previousDensity, density;
    private float initialScale = .78f;
    private ImpactGround falloutGround;
    private boolean canBounce;
    private double floor = Double.NEGATIVE_INFINITY;

    private ImpactParticle(ClientLevel level, SimpleParticleType type, SpriteSet sprites,
            double x, double y, double z, double vx, double vy, double vz) {
        super(level, x, y, z);
        this.sprites = sprites;
        spark = type == ModParticleTypes.SPARK.get();
        boolean fire = type == ModParticleTypes.FIRE.get() || type == ModParticleTypes.FUSION_FIRE.get();
        boolean underlit = type == ModParticleTypes.UNDERLIT_SMOKE.get();
        emissive = spark || fire || underlit || type == ModParticleTypes.BRIGHT_CLOUD.get();
        fadeInTicks = spark ? 1.5f : fire ? 2.5f : 7;
        frames = spark ? 4 : fire || underlit ? 10 : 12;
        spin = (random.nextFloat() - .5f) * (fire ? .027f : .005f);
        roll = oRoll = (random.nextFloat() - .5f) * (fire ? 2.8f : .68f);
        lifetime = spark ? 24 : fire ? 21 : 44;
        quadSize = spark ? .7f : 2;
        friction = spark ? .993f : .98f;
        gravity = spark ? 2.3f : 0;
        hasPhysics = false;
        setParticleSpeed(vx, vy, vz);
        setSprite(sprites.get(0, 1));
    }

    static ImpactParticle create(ClientLevel level, SimpleParticleType type, double x, double y, double z,
            double vx, double vy, double vz) {
        return new ImpactParticle(level, type, SPRITES.get(type), x, y, z, vx, vy, vz);
    }

    void configure(double size, int life, double windX, double windZ) {
        quadSize = (float) size;
        lifetime = Math.max(1, life);
        this.windX = windX;
        this.windZ = windZ;
    }

    void measureDepth(Camera camera, float partial) {
        Vec3 eye = camera.getPosition();
        var forward = camera.getLookVector();
        viewDepth = (Mth.lerp(partial, xo, x) - eye.x) * forward.x
                + (Mth.lerp(partial, yo, y) - eye.y) * forward.y
                + (Mth.lerp(partial, zo, z) - eye.z) * forward.z;
    }

    double viewDepth() {
        return viewDepth;
    }

    void deposit(ImpactDensity field) {
        if (!spark) field.deposit(x, y, z, getQuadSize(0), envelope(age) * opacity);
    }

    void sample(ImpactDensity field) {
        field.sample(this, x, y, z);
    }

    void disperse(float layers, float outwardX, float outwardZ) {
        previousDensity = density;
        density = Mth.lerp(age == 0 ? 1 : .25f, density, Math.max(0, layers - 1));
        if (spark || gravity != 0 || density == 0) return;
        double flow = density / (2 + density);
        // Gently entrain free smoke in the updraft. Attached crowns and rings keep their rise.
        double drag = (plume == null ? .075 : .019) * flow;
        double gradient = .33 / Math.max(1, Math.hypot(outwardX, outwardZ));
        xd += drag * (windX + outwardX * gradient - xd);
        zd += drag * (windZ + outwardZ * gradient - zd);
        yd += drag * Math.max(0, .24 - yd);
    }

    void expandFrom(float scale, float opacity) {
        initialScale = scale;
        this.opacity = opacity;
    }

    void fromSurface(ImpactGround ground, double height, double weight) {
        rootGround = ground;
        support = new ImpactGround.Support(height, weight);
        fadeInTicks = 4;
    }

    void fastFadeIn(float ticks) {
        fadeInTicks = ticks;
    }

    void shockRing(float drag) {
        friction = drag;
        fastFadeIn(1.5f);
    }

    void quickMist() {
        fadeInTicks = .65f;
    }

    void sweptFrom(double x, double y, double z) {
        xo = x;
        yo = y;
        zo = z;
    }

    void weather(double maturity) {
        weathering = (float)maturity;
    }

    void coolFrom(double fraction) {
        firstPage = (float)fraction;
    }

    void ballistic(double acceleration, double floor) {
        gravity = (float) (acceleration / .04);
        friction = 1;
        this.floor = floor;
    }

    void bounceAt(double surface) {
        ballistic(.095, surface);
        canBounce = true;
    }

    void skyward(float drag, double acceleration) {
        gravity = (float) (acceleration / .04);
        friction = drag;
        floor = Double.NEGATIVE_INFINITY;
    }

    void curl(double directionX, double directionZ, double tubeRadius, double phase, double sweep) {
        this.directionX = directionX;
        this.directionZ = directionZ;
        this.tubeRadius = tubeRadius;
        this.phase = phase;
        this.angularSpeed = sweep / lifetime;
    }

    void tilt(ImpactVariation variation, double height) {
        move(variation.leanX * height, 0, variation.leanZ * height);
        xo = x;
        zo = z;
    }

    void followCrown(ImpactPlume plume, double riseHeight, double spreadRadius) {
        this.plume = plume;
        emissionTick = plume.age;
        this.riseHeight = riseHeight;
        this.spreadRadius = spreadRadius;
    }

    void followRing(ImpactPlume plume, int ring, double angle) {
        this.plume = plume;
        this.ring = ring;
        emissionTick = plume.age;
        directionX = Math.cos(angle);
        directionZ = Math.sin(angle);
        opacity = .86f;
    }

    void followFront(ImpactPlume plume, double fraction, float width, ImpactGround.DustContact contact) {
        this.plume = plume;
        emissionTick = contact.tick();
        spreadRadius = fraction;
        skirtWidth = width;
        skirtRoll = new ImpactGround.SkirtRoll(plume.ground.tangent(x, z), -contact.fallSpeed());
        move(0, plume.pos.y + contact.y() + .62 * getQuadSize(0) - y, 0);
        yo = y;
        opacity = .83f;
        roll *= .36f;
        oRoll = roll;
    }

    Vec3 lastStep() {
        return new Vec3(x - xo, y - yo, z - zo);
    }

    void falling(double acceleration, float drag, ImpactGround ground) {
        gravity = (float) (acceleration / .04);
        friction = drag;
        falloutGround = ground;
    }

    @Override
    public void tick() {
        super.tick();
        if (!isAlive()) return;
        if (fadeOut > 0) {
            opacity *= (fadeOut - 1) / (float) fadeOut;
            if (--fadeOut == 0) {
                remove();
                return;
            }
        }
        if (yd < 0 && y < floor) {
            if (!canBounce) {
                remove();
                return;
            }
            canBounce = false;
            move(0, floor - y, 0);
            yd = -yd * .42;
            xd *= .62;
            zd *= .62;
        }
        if (ring >= 0) {
            int t = emissionTick+age;
            double dr = plume.ringRadius(t,ring)-plume.ringRadius(t-1,ring);
            double dy = plume.ringHeight(t,ring)-plume.ringHeight(t-1,ring);
            move(directionX*dr + plume.variation.leanX*dy, dy, directionZ*dr + plume.variation.leanZ*dy);
        }
        if (tubeRadius > 0) {
            double next = phase + angularSpeed;
            double lift = 0;
            double spread = 0;
            if (plume != null) {
                int tick = emissionTick + age;
                if (skirtWidth > 0) {
                    spread = spreadRadius * (plume.front(tick) - plume.front(tick-1));
                    if (skirtRoll.falling()) spread *= ImpactGround.AIRBORNE_ADVANCE;
                } else {
                    double delta = plume.rise(tick) - plume.rise(tick-1);
                    lift = riseHeight * delta;
                    move(plume.variation.leanX * lift, 0, plume.variation.leanZ * lift);
                    spread = spreadRadius * delta;
                }
            }
            double dr = spread + tubeRadius * (Math.cos(next) - Math.cos(phase));
            if (skirtRoll != null && skirtRoll.falling()) move(directionX * spread, 0, directionZ * spread);
            else move(directionX * dr, lift + .72 * tubeRadius * (Math.sin(next) - Math.sin(phase)), directionZ * dr);
            phase = next;
        }
        oRoll = roll;
        roll += skirtWidth > 0 ? spin*.16f : spin;
        double mist = ImpactPlume.smooth(((double)age/lifetime-.55)/.45);
        if (!spark) {
            double drift = mist + weathering*.65;
            move(windX*drift, .034*drift, windZ*drift);
        }
        if (falloutGround != null && y <= yo) {
            // Drift, curl and excavation can all change the surface under a falling ember.
            double surface = falloutGround.surface(x, z, Mth.floor(yo));
            if (Double.isFinite(surface) && y <= surface) {
                remove();
                return;
            }
        }
        if (rootGround != null) {
            double surface = rootGround.tangent(x, z);
            if (Double.isFinite(surface)) {
                move(0, support.follow(surface), 0);
            } else {
                fadeOut = 3;
                rootGround = null;
            }
        }
        if (skirtWidth > 0) {
            double surface = plume.ground.tangent(x, z);
            if (!Double.isFinite(surface)) {
                remove();
                return;
            }
            double foot = y - getQuadSize(0) * .62;
            move(0, skirtRoll.follow(foot, surface, Math.hypot(x - xo, z - zo)), 0);
        }
    }

    @Override
    public float getQuadSize(float partialTick) {
        float u = Math.min(1, (age + partialTick) / lifetime);
        float load = Mth.lerp(partialTick, previousDensity, density);
        float scale = initialScale + (1.1f-initialScale)*u*(2-u) + .13f*(float)ImpactPlume.smooth((u-.55)/.45);
        return quadSize * (spark ? 1 - .38f*u : scale * (1 - .18f*load/(2+load)));
    }

    private float envelope(float ticks) {
        double u = ticks / lifetime;
        double in = fadeInTicks == 0 ? 1 : ImpactPlume.smooth(ticks / Math.min(fadeInTicks, .25f*lifetime));
        double out = 1 - ImpactPlume.smooth((u - (spark ? .56 : .44)) / (spark ? .44 : .56));
        return (float)(in * out * (1 - .85 * weathering));
    }

    static float cameraFade(double depth, float radius) {
        // All four billboard vertices share view depth, including quads spanning the eye off-axis.
        return (float)ImpactPlume.smooth((depth - .08) / Math.max(.60, 1.35 * radius));
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTick) {
        StrikeImpactVfx.enqueue(this, camera, partialTick);
    }

    void draw(VertexConsumer buffer, Camera camera, float partialTick) {
        if (spark) {
            var left = camera.getLeftVector();
            var up = camera.getUpVector();
            double horizontal = left.x() * xd + left.y() * yd + left.z() * zd;
            double vertical = up.x() * xd + up.y() * yd + up.z() * zd;
            roll = oRoll = (float) Math.atan2(-horizontal, vertical);
        }
        super.render(buffer, camera, partialTick);
    }

    @Override
    protected void renderRotatedQuad(VertexConsumer out, Quaternionf rotation, float x, float y, float z, float partial) {

        float u = Math.clamp((age+partial)/lifetime, 0f, 1f);
        float page = (firstPage+(1-firstPage)*u)*(frames-1);
        int index = (int)page;
        var first = sprites.get(index, frames-1);
        var next = sprites.get(Math.min(frames-1, index+1), frames-1);
        float mist = (float)ImpactPlume.smooth((u-.40)/.60);
        float size = getQuadSize(partial);
        float near = cameraFade(viewDepth, size * Math.max(1, skirtWidth));
        float load = Mth.lerp(partial, previousDensity, density);
        float coverage = alpha * opacity * envelope(age+partial) * near / (1 + .58f*load);
        if (coverage < 1f/255) return; // NEW_ENTITY stores vertex alpha in an unsigned byte.
        var right = new Vector3f(size * (skirtWidth > 0 ? skirtWidth : 1), 0, 0).rotate(rotation);
        var up = new Vector3f(0, size * (skirtWidth > 0 ? .83f : 1), 0).rotate(rotation);
        int light = getLightColor(partial);
        for (int i = 0; i < 4; i++) {
            float sx = i < 2 ? 1 : -1;
            float sy = i == 1 || i == 2 ? 1 : -1;
            // UV1 carries the second atlas coordinate. Normal packs frame blend, sky fill and contact width.
            out.addVertex(x+sx*right.x+sy*up.x, y+sx*right.y+sy*up.y, z+sx*right.z+sy*up.z)
                    .setColor(rCol, gCol, bCol, coverage)
                    .setUv(sx > 0 ? first.getU1() : first.getU0(), sy > 0 ? first.getV0() : first.getV1())
                    .setUv1(Math.round(32767*(sx > 0 ? next.getU1() : next.getU0())),
                            Math.round(32767*(sy > 0 ? next.getV0() : next.getV1())))
                    .setLight(light).setNormal(page-index, spark ? 0 : mist + (1-mist)*weathering*.89f,
                            Math.min(1, size * .12f));
        }
    }

    @Override
    public AABB getRenderBoundingBox(float partial) {
        double cx = Mth.lerp(partial, xo, x), cy = Mth.lerp(partial, yo, y), cz = Mth.lerp(partial, zo, z);
        double extent = getQuadSize(partial) * Math.hypot(Math.max(1, skirtWidth), 1);
        return new AABB(cx-extent, cy-extent, cz-extent, cx+extent, cy+extent, cz+extent);
    }

    @Override
    public int getLightColor(float partialTick) {
        if (emissive) return LightTexture.FULL_BRIGHT;
        // Large, low billboards straddle the ground. Light their visible upper surface.
        if (age != lightAge) {
            var sample = BlockPos.containing(x, y + Math.max(.7, quadSize*.65), z);
            surfaceLight = level.hasChunkAt(sample) ? LevelRenderer.getLightColor(level, sample) : 0;
            lightAge = age;
        }
        return surfaceLight;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return DEFERRED;
    }

    static void register(RegisterParticleProvidersEvent event) {
        for (var holder : java.util.List.of(ModParticleTypes.FIRE, ModParticleTypes.FUSION_FIRE, ModParticleTypes.BRIGHT_CLOUD, ModParticleTypes.SMOKE,
                ModParticleTypes.UNDERLIT_SMOKE, ModParticleTypes.DUST, ModParticleTypes.SPARK)) {
            event.registerSpriteSet(holder.get(), sprites -> {
                SPRITES.put(holder.get(), sprites);
                return (type, level, x, y, z, vx, vy, vz) ->
                        new ImpactParticle(level, type, sprites, x, y, z, vx, vy, vz);
            });
        }
    }
}
