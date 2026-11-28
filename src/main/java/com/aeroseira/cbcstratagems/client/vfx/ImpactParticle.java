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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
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
    private float opacity = 1;
    private float fadeInTicks;
    private double windX, windZ;
    private float weathering, firstPage;
    private int emissionTick, ring = -1;
    private double riseHeight, spreadRadius;
    private int lightAge = -1;
    private int surfaceLight;
    private double sortDistance;
    private float initialScale = .78f;
    private double floor = Double.NEGATIVE_INFINITY;

    private ImpactParticle(ClientLevel level, SimpleParticleType type, SpriteSet sprites,
            double x, double y, double z, double vx, double vy, double vz) {
        super(level, x, y, z);
        this.sprites = sprites;
        spark = type == ModParticleTypes.SPARK.get();
        boolean fire = type == ModParticleTypes.FIRE.get() || type == ModParticleTypes.FUSION_FIRE.get();
        boolean underlit = type == ModParticleTypes.UNDERLIT_SMOKE.get();
        emissive = spark || fire || underlit || type == ModParticleTypes.BRIGHT_CLOUD.get();
        fadeInTicks = emissive ? 2 : 6;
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

    void measureDistance(Vec3 eye, float partial) {
        sortDistance = eye.distanceToSqr(Mth.lerp(partial, xo, x), Mth.lerp(partial, yo, y), Mth.lerp(partial, zo, z));
    }

    double sortDistance() {
        return sortDistance;
    }

    void expandFrom(float scale, float opacity) {
        initialScale = scale;
        this.opacity = opacity;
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

    void followFront(ImpactPlume plume, double fraction, float width) {
        this.plume = plume;
        emissionTick = plume.age;
        spreadRadius = fraction;
        skirtWidth = width;
        opacity = .83f;
        roll *= .36f;
        oRoll = roll;
    }

    void falling(double acceleration, double floor) {
        gravity = (float) (acceleration / .04);
        friction = .96f;
        this.floor = floor;
    }

    @Override
    public void tick() {
        super.tick();
        if (!isAlive()) return;
        if (yd < 0 && y < floor) {
            remove();
            return;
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
                    double distance = Math.hypot(x-plume.pos.x, z-plume.pos.z);
                    double angle = Math.atan2(directionZ, directionX);
                    lift = plume.ground.offset(angle, distance+spread) - plume.ground.offset(angle, distance);
                } else {
                    double delta = plume.rise(tick) - plume.rise(tick-1);
                    lift = riseHeight * delta;
                    move(plume.variation.leanX * lift, 0, plume.variation.leanZ * lift);
                    spread = spreadRadius * delta;
                }
            }
            double dr = spread + tubeRadius * (Math.cos(next) - Math.cos(phase));
            move(directionX * dr, lift + .72 * tubeRadius * (Math.sin(next) - Math.sin(phase)), directionZ * dr);
            phase = next;
        }
        oRoll = roll;
        roll += skirtWidth > 0 ? spin*.16f : spin;
        double mist = ImpactPlume.smooth(((double)age/lifetime-.55)/.45);
        if (!spark) {
            double drift = mist + weathering*.65;
            move(windX*drift, .034*drift, windZ*drift);
        }
    }

    @Override
    public float getQuadSize(float partialTick) {
        float u = Math.min(1, (age + partialTick) / lifetime);
        return quadSize * (spark ? 1 - .38f * u : (initialScale + (1.1f-initialScale)*u*(2-u) + .13f*(float)ImpactPlume.smooth((u-.55)/.45)));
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
        float mist = (float)ImpactPlume.smooth((u-.55)/.45);
        float fadeIn = (float)ImpactPlume.smooth((age+partial)/fadeInTicks);
        float coverage = alpha*opacity*fadeIn*(1-mist)*(1-.85f*weathering);
        float size = getQuadSize(partial);
        var right = new Vector3f(size * (skirtWidth > 0 ? skirtWidth : 1), 0, 0).rotate(rotation);
        var up = new Vector3f(0, size * (skirtWidth > 0 ? .83f : 1), 0).rotate(rotation);
        int light = getLightColor(partial);
        for (int i = 0; i < 4; i++) {
            float sx = i < 2 ? 1 : -1;
            float sy = i == 1 || i == 2 ? 1 : -1;
            // UV1 carries the second atlas coordinate. Normal.xy transports frame blend and sky fill.
            out.addVertex(x+sx*right.x+sy*up.x, y+sx*right.y+sy*up.y, z+sx*right.z+sy*up.z)
                    .setColor(rCol, gCol, bCol, coverage)
                    .setUv(sx > 0 ? first.getU1() : first.getU0(), sy > 0 ? first.getV0() : first.getV1())
                    .setUv1(Math.round(32767*(sx > 0 ? next.getU1() : next.getU0())),
                            Math.round(32767*(sy > 0 ? next.getV0() : next.getV1())))
                    .setLight(light).setNormal(page-index, spark ? 0 : Math.max(mist, weathering*.89f), 0);
        }
    }

    @Override
    public AABB getRenderBoundingBox(float partial) {
        var box = super.getRenderBoundingBox(partial);
        return skirtWidth > 1 ? box.inflate((skirtWidth-1)*getQuadSize(partial)) : box;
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
