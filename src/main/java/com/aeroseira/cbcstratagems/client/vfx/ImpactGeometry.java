// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL30;

final class ImpactGeometry extends RenderType {
    private static final double TAU = Math.PI * 2;
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();
    private static final ImpactSceneCopy SCENE_COPY = new ImpactSceneCopy();
    private static VertexBuffer screenTriangle;
    private static final MultiBufferSource.BufferSource BUFFER =
            MultiBufferSource.immediate(new ByteBufferBuilder(262144));
    private static ShaderInstance cloudShader, opticalShader, shockShader;
    // Back-to-front quads preserve every layer behind a fading wisp, including in Fabulous.
    private static final RenderType PARTICLES = create("cbc_impact_particles", DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 262144, false, false, CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> cloudShader))
                    .setTextureState(new TextureStateShard(TextureAtlas.LOCATION_PARTICLES, false, false))
                    .setLightmapState(LIGHTMAP).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL).createCompositeState(false));
    private static final RenderType WARM = optical("glare_warm");
    private static final RenderType SOLAR = optical("glare_fusion_blue");
    private static final RenderType CRIMSON = optical("glare_fusion_violet");
    private static final RenderType SHOCK = create("cbc_impact_shockwave", DefaultVertexFormat.POSITION,
            VertexFormat.Mode.TRIANGLES, 256, false, false, CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> shockShader)).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));

    private ImpactGeometry(String name, VertexFormat format, VertexFormat.Mode mode, int size,
            boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    static void registerShader(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CBCStratagems.id("impact_shockwave"),
                    DefaultVertexFormat.POSITION), loaded -> shockShader = loaded);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CBCStratagems.id("impact_cloud"),
                    DefaultVertexFormat.NEW_ENTITY), loaded -> cloudShader = loaded);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CBCStratagems.id("impact_optical"),
                    DefaultVertexFormat.POSITION_TEX_COLOR), loaded -> opticalShader = loaded);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static RenderType optical(String name) {
        return create("cbc_"+name, DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 8192, false, false,
                CompositeState.builder().setShaderState(new ShaderStateShard(() -> opticalShader))
                        .setTextureState(new TextureStateShard(CBCStratagems.id("textures/vfx/"+name+".png"), true, false))
                        .setTransparencyState(LIGHTNING_TRANSPARENCY).setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE).setCullState(NO_CULL)
                        .createCompositeState(false));
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (SCENE_COPY.resized(Minecraft.getInstance().getMainRenderTarget())) releaseSceneCopy();
        if (StrikeImpactVfx.active.isEmpty() && !StrikeImpactVfx.hasParticles()) return;
        var renderer = event.getLevelRenderer();
        var scene = renderer.getParticlesTarget();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            if (scene == null) {
                setForegroundLayers(null, null);
                draw(event);
                RenderSystem.depthMask(false);
            } else {
                fogStart = RenderSystem.getShaderFogStart();
                fogEnd = RenderSystem.getShaderFogEnd();
            }
        }
        if (scene == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

        // Fabulous resolves its clouds after weather and replaces main depth with a blit quad.
        // Pair the resolved color with the intact world depth for this color-only pass.
        var main = Minecraft.getInstance().getMainRenderTarget();
        var view = RenderSystem.getModelViewStack();
        float previousStart = RenderSystem.getShaderFogStart(), previousEnd = RenderSystem.getShaderFogEnd();
        scene.bindWrite(false);
        attachColor(main.getColorTextureId());
        view.pushMatrix().mul(event.getModelViewMatrix());
        try {
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            setForegroundLayers(renderer.getCloudsTarget(), renderer.getTranslucentTarget());
            draw(event);
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderFogStart(previousStart);
            RenderSystem.setShaderFogEnd(previousEnd);
            attachColor(scene.getColorTextureId());
            main.bindWrite(false);
        }
    }

    private static float fogStart, fogEnd;

    private static void attachColor(int texture) {
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL30.GL_TEXTURE_2D, texture, 0);
    }

    private static void setForegroundLayers(RenderTarget clouds, RenderTarget translucent) {
        // Vanilla leaves the previous cloud target intact when the player disables clouds.
        if (Minecraft.getInstance().options.getCloudsType() == CloudStatus.OFF) clouds = null;
        setForegroundLayers(cloudShader, clouds, translucent);
        setForegroundLayers(opticalShader, clouds, translucent);
        setForegroundLayers(shockShader, clouds, translucent);
    }

    private static void setForegroundLayers(ShaderInstance shader, RenderTarget clouds, RenderTarget translucent) {
        shader.safeGetUniform("ResolvedScene").set(clouds != null ? 1 : translucent != null ? 2 : 0);
        shader.setSampler("CloudDepth", clouds == null ? null : clouds.getDepthTextureId());
        shader.setSampler("CloudColor", clouds == null ? null : clouds.getColorTextureId());
        shader.setSampler("TranslucentDepth", translucent == null ? null : translucent.getDepthTextureId());
        shader.setSampler("TranslucentColor", translucent == null ? null : translucent.getColorTextureId());
    }

    private static void draw(RenderLevelStageEvent event) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var poses = event.getPoseStack();
        int depth = 0;
        if (StrikeImpactVfx.collectVisible(event.getCamera(), event.getFrustum(), partial)) {
            depth = SCENE_COPY.captureDepth(Minecraft.getInstance().getMainRenderTarget());
            cloudShader.setSampler("WorldDepth", depth != 0 ? depth : null);
            cloudShader.safeGetUniform("HasWorldDepth").set(depth != 0 ? 1 : 0);
            StrikeImpactVfx.renderParticles(BUFFER.getBuffer(PARTICLES), event.getCamera(), partial);
            BUFFER.endBatch(PARTICLES);
        }
        for (var fx : StrikeImpactVfx.active) {
            if (!event.getFrustum().isVisible(fx.bounds)) continue;
            double age = fx.age+partial;
            Vec3 offset = fx.pos.subtract(event.getCamera().getPosition());
            poses.pushPose();
            poses.translate(offset.x, offset.y, offset.z);
            boolean fusion = fx.preset == StrikeImpactVfxPreset.FUSION;
            double gain = fx.intensity * ImpactFeedback.flashScale();
            double radius = fx.radius;
            if (fx.preset.nuclear()) {
                if (fusion && age < 9 && gain > .001) ignition(poses.last().pose(), fx, age, gain);
                else fx.ignitionArcs = null;
                double hold = fusion ? 155 : 118;
                double fade = 1 - ImpactPlume.smooth((age - hold) / (fx.preset.glareTicks - hold));
                double energy = gain * Math.pow(Math.max(0, fade), 1.15);
                if (energy > .001) {
                    Vec3 near = offset.lengthSqr() > 1e-4 ? offset.normalize().scale(-radius * .35) : Vec3.ZERO;
                    poses.translate(near.x, fx.fireballHeight(age) + near.y, near.z);
                    poses.mulPose(event.getCamera().rotation());
                    nuclearGlare(poses.last().pose(), fx, age, energy, fusion);
                }
            } else {
                double energy = ImpactFeedback.pulse(fx.preset, age)*gain;
                if (energy > .001) {
                    double u = age/fx.preset.glareTicks;
                    double scale = radius*(.65 + .45*(1-ImpactPlume.smooth(u)));
                    double height = radius*.18;
                    Vec3 near = offset.normalize().scale(-Math.min(radius*.05, offset.length()*.1));
                    poses.translate(near.x, height+near.y, near.z);
                    poses.mulPose(event.getCamera().rotation());
                    var m = poses.last().pose();
                    boolean superHeavy = fx.preset == StrikeImpactVfxPreset.SUPER_HEAVY;
                    if (superHeavy) scale *= 1.5;
                    flare(m, fx.variation, WARM, scale, energy);
                    if (superHeavy) flare(m, fx.variation, WARM, scale * .35, energy);
                    // Brief, low-contrast glints within the conventional flash.
                    rays(m, fx.variation, age, scale * .32, energy * .27, false, .55f);
                    ignitionBurst(m, fx.variation, age, superHeavy ? 4.5 : 4, scale * .60, gain, false);
                }
            }
            poses.popPose();
        }
        BUFFER.endBatch();
        // The snapshot now includes the fireball, suspended dust, glare and clouds.
        for (int i = 0; i < StrikeImpactVfx.active.size(); i++) {
            var fx = StrikeImpactVfx.active.get(i);
            if (fx.preset.nuclear() && event.getFrustum().isVisible(fx.bounds)) {
                double radius = fx.shockRadius(Math.max(0, fx.age-1+partial));
                if (radius < .05 || radius >= fx.shockRange) continue;
                if (depth == 0) depth = SCENE_COPY.captureDepth(Minecraft.getInstance().getMainRenderTarget());
                dome(event, fx, radius, depth);
            }
        }
    }

    private static void nuclearGlare(Matrix4f m, ImpactPlume fx, double age, double energy, boolean fusion) {
        // The initial white-out contracts into the lingering corona.
        double handoff = 1.0 - ImpactPlume.smooth(age / (fusion ? 115.0 : 84.0));
        double shrink = .68 + .32 * Math.sqrt(Math.max(0, energy));
        double r = fx.radius * (.85 + .30 * ImpactPlume.easeOut(age / 10.0) + 1.05 * handoff) * shrink;
        // Leave terrain landmarks visible through the early refraction, then open up the corona.
        r *= .38 + .62*ImpactPlume.smooth((age-6)/16);
        var primary = fusion ? SOLAR : WARM;
        var secondary = fusion ? CRIMSON : WARM;
        float whiteMix = (float) Math.clamp(.28 + .72 * handoff, 0, 1);

        rays(m, fx.variation, age, r, energy, fusion, whiteMix);
        // Layer the corona behind its white-hot heart.
        flare(m, fx.variation, secondary, r * (3.15 + 1.35 * handoff), Math.min(1.0, energy * (.62 + .35 * handoff)));
        flare(m, fx.variation, primary, r * (2.05 + .75 * handoff), Math.min(1.0, energy * (.88 + .12 * handoff)));
        flare(m, fx.variation, primary, r * 1.18, Math.min(1.0, energy));
        flare(m, fx.variation, primary, r * .62, Math.min(1.0, energy));
        ignitionBurst(m, fx.variation, age, fusion ? 7.5 : 6.5, fx.radius * 2.35, energy, fusion);
    }

    private static void ignitionBurst(Matrix4f m, ImpactVariation variation, double age, double duration,
            double scale, double gain, boolean fusion) {
        if (age >= duration) return;
        double remaining = 1 - Math.max(0, age - 1) / (duration - 1);
        double energy = gain * remaining * remaining;
        var out = BUFFER.getBuffer(fusion ? SOLAR : WARM);
        for (var ray : variation.burstRays) {
            double length = scale * ray.length(), width = scale * ray.width();
            float light = (float) (energy * ray.alpha());
            burstStreak(out, m, ray, length, width, fusion ? .25f : .78f, fusion ? .12f : .47f, .76f * light);
            burstStreak(out, m, ray, length * .96, width * .32, 1f, .97f, light);
        }
    }

    private static void burstStreak(VertexConsumer out, Matrix4f m, ImpactVariation.BurstRay ray,
            double length, double width, float green, float blue, float alpha) {
        // Join the two halves at the hot texel so the core stays centered all the way to the tip.
        for (int edge = -1; edge <= 1; edge += 2) {
            for (int k = 0; k < 4; k++) {
                boolean tip = k == 1 || k == 2;
                int side = k < 2 ? edge : 0;
                double along = tip ? length : 0;
                double across = side * width * (tip ? .06 : 1);
                out.addVertex(m, (float) (along * ray.dx() - across * ray.dy()),
                                (float) (along * ray.dy() + across * ray.dx()), 0)
                        .setUv(.5f, .5f + .5f * side).setColor(1f, green, blue, tip ? 0 : alpha);
            }
        }
    }

    private static void rays(Matrix4f m, ImpactVariation variation, double age, double r,
            double energy, boolean fusion, float whiteMix) {
        var out = BUFFER.getBuffer(fusion ? SOLAR : WARM);
        float green = fusion ? .41f + .24f * whiteMix : .85f + .15f * whiteMix;
        float blue = fusion ? .13f + .18f * whiteMix : .56f + .44f * whiteMix;
        for (var ray : variation.rays) {
            double angle = ray.angle() + ray.drift() * age;
            double dx = Math.cos(angle), dy = Math.sin(angle);
            float alpha = (float) Math.min(1, energy * ray.alpha());
            // Stretch the corona texture along the ray so both ends and edges fade out.
            for (int k = 0; k < 4; k++) {
                boolean tip = k == 1 || k == 2;
                double along = r * ray.length() * (tip ? 1 : -.25);
                double side = r * ray.width() * (tip ? .60 : 1) * (k < 2 ? -1 : 1);
                out.addVertex(m, (float) (along * dx - side * dy), (float) (along * dy + side * dx), 0)
                        .setUv(tip ? 1 : 0, k < 2 ? 0 : 1)
                        .setColor(variation.glintRed, green, blue * variation.glintBlue, alpha);
            }
        }
    }

    record ArcPulse(int index, List<ArcPath> paths) {}
    private record ArcPath(Vec3[] knots, double sideX, double sideZ, float width) {}

    private static void ignition(Matrix4f m, ImpactPlume fx, double age, double gain) {
        // Three strikes at 0, 3 and 6 ticks, the last trailing off as the plasma crack ends.
        int pulse = (int) age / 3;
        if (fx.ignitionArcs == null || fx.ignitionArcs.index != pulse) fx.ignitionArcs = arcPulse(fx, pulse);
        double decay = ImpactPlume.smooth((age - 3 * pulse - .45) / 2.55);
        float light = (float) (gain * (1 - .78 * decay) * (1 - ImpactPlume.smooth((age - 6) / 3)));
        var out = BUFFER.getBuffer(SOLAR);
        for (var path : fx.ignitionArcs.paths) {
            arcShell(out, m, path, 1f, .14f, .065f, .25f * light);
            arcShell(out, m, path, .59f, .58f, .12f, .49f * light);
            arcShell(out, m, path, .28f, .99f, .96f, light);
        }
    }

    private static ArcPulse arcPulse(ImpactPlume fx, int pulse) {
        long seed = Double.doubleToLongBits(fx.bearing);
        var anchors = new SplittableRandom(seed);
        var bends = new SplittableRandom(seed + pulse + 1);
        int leaders = anchors.nextInt(5, 9);
        var paths = new ArrayList<ArcPath>(leaders * 2);
        var core = new Vec3(0, fx.fireballHeight(0), 0);
        for (int i = 0; i < leaders; i++) {
            // Hold the endpoints through all three flashes. Only the channel and its fork restrike.
            double angle = fx.bearing + TAU * (i + anchors.nextDouble(-.22, .22)) / leaders;
            double reach = fx.radius * anchors.nextDouble(1.24, 1.96);
            double x = reach * Math.cos(angle), z = reach * Math.sin(angle);
            double y = fx.radius * anchors.nextDouble(.67, 1.42);
            if ((i & 1) == 0) {
                double ground = fx.ground.surfaceHeight(Minecraft.getInstance().level, fx.pos, x, z);
                y = Double.isFinite(ground) && Math.abs(ground) < fx.radius
                        ? ground : -y * .58;
            }
            float width = (float) (fx.radius * anchors.nextDouble(.026, .042));
            var leader = arcPath(core, new Vec3(x, y, z), 8, reach * .28, width, bends);
            paths.add(leader);
            var fork = leader.knots[bends.nextInt(3, 6)];
            double forkAngle = angle + (bends.nextBoolean() ? 1 : -1) * bends.nextDouble(.48, .96);
            double length = reach * bends.nextDouble(.22, .40);
            paths.add(arcPath(fork, fork.add(length * Math.cos(forkAngle), .48 * length,
                    length * Math.sin(forkAngle)), 3, 0, width * .56f, bends));
        }
        return new ArcPulse(pulse, paths);
    }

    private static ArcPath arcPath(Vec3 from, Vec3 to, int segments, double arch, float width, SplittableRandom bends) {
        double dx = to.x - from.x, dz = to.z - from.z;
        double span = Math.hypot(dx, dz);
        double sideX = -dz / span, sideZ = dx / span;
        var knots = new Vec3[segments + 1];
        knots[0] = from;
        knots[segments] = to;
        for (int i = 1; i < segments; i++) {
            double u = (i + bends.nextDouble(-.20, .20)) / segments;
            double side = span * bends.nextDouble(-.105, .105);
            double lift = 4 * u * (1 - u) * arch + span * bends.nextDouble(-.083, .083);
            knots[i] = from.lerp(to, u).add(sideX * side, lift, sideZ * side);
        }
        return new ArcPath(knots, sideX, sideZ, width);
    }

    private static void arcShell(VertexConsumer out, Matrix4f m, ArcPath path, float scale,
            float green, float blue, float alpha) {
        // Joined square cross-sections. Sample the white texel so each face stays flat and blocky.
        int segments = path.knots.length - 1;
        for (int i = 0; i < segments; i++) {
            for (int face = 0; face < 4; face++) {
                for (int vertex = 0; vertex < 4; vertex++) {
                    int knot = vertex == 1 || vertex == 2 ? i + 1 : i;
                    int corner = (face + (vertex >= 2 ? 1 : 0)) % 4;
                    double width = path.width * scale * (1 - .70 * knot / segments);
                    double side = corner < 2 ? width : -width;
                    var p = path.knots[knot];
                    out.addVertex(m, (float) (p.x + side * path.sideX),
                                    (float) (p.y + (corner == 0 || corner == 3 ? width : -width)),
                                    (float) (p.z + side * path.sideZ))
                            .setUv(.5f, .5f).setColor(1f, green, blue, alpha);
                }
            }
        }
    }

    private static void flare(Matrix4f m, ImpactVariation variation, RenderType type, double radius, double energy) {
        var out = BUFFER.getBuffer(type);
        for (int k = 0; k < 4; k++) {
            int u = k == 1 || k == 2 ? 1 : 0;
            int v = k >= 2 ? 1 : 0;
            out.addVertex(m, (float)((2*u-1)*radius), (float)((1-2*v)*radius), 0)
                    .setUv(u, v).setColor(variation.glintRed, 1f, variation.glintBlue, (float)energy);
        }
    }

    private static void releaseSceneCopy() {
        if (cloudShader != null) cloudShader.setSampler("WorldDepth", null);
        if (shockShader != null) {
            shockShader.setSampler("SceneDepth", null);
            shockShader.setSampler("SceneColor", null);
        }
        SCENE_COPY.release();
    }

    static void releaseShockwave() {
        releaseSceneCopy();
        if (screenTriangle != null) screenTriangle.close();
        screenTriangle = null;
    }

    private static void dome(RenderLevelStageEvent event, ImpactPlume fx, double radius, int depth) {
        var eye = event.getCamera().getPosition();
        double inside = radius - eye.distanceTo(fx.pos);
        double opacity = fx.intensity * (1-ImpactPlume.smooth(inside/6))
                * (1-ImpactPlume.smooth((radius/fx.shockRange-.90)/.10));
        if (opacity <= 0) return;
        var target = Minecraft.getInstance().getMainRenderTarget();
        int color = depth != 0 ? SCENE_COPY.captureColor() : 0;
        shockShader.setSampler("SceneDepth", depth != 0 ? depth : null);
        shockShader.setSampler("SceneColor", color != 0 ? color : null);
        if (screenTriangle == null) {
            var vertices = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
            vertices.addVertex(-1, -1, 0);
            vertices.addVertex(3, -1, 0);
            vertices.addVertex(-1, 3, 0);
            screenTriangle = new VertexBuffer(VertexBuffer.Usage.STATIC);
            screenTriangle.bind();
            screenTriangle.upload(vertices.buildOrThrow());
        } else {
            screenTriangle.bind();
        }
        SHOCK.setupRenderState();
        try {
            shockShader.safeGetUniform("ViewProjection").set(event.getProjectionMatrix()
                    .mul(event.getModelViewMatrix(), VIEW_PROJECTION));
            shockShader.safeGetUniform("Shell").set((float)(fx.pos.x-eye.x), (float)(fx.pos.y-eye.y),
                    (float)(fx.pos.z-eye.z), (float)radius);
            shockShader.safeGetUniform("Viewport").set((float)target.viewWidth, (float)target.viewHeight);
            shockShader.safeGetUniform("GrainPhase").set(fx.variation.grainX, fx.variation.grainY);
            shockShader.safeGetUniform("Strength").set((float)opacity);
            shockShader.safeGetUniform("Fusion").set(fx.preset == StrikeImpactVfxPreset.FUSION ? 1f : 0f);
            shockShader.safeGetUniform("HasScene").set(color != 0 ? 1 : 0);
            shockShader.apply();
            screenTriangle.draw();
        } finally {
            shockShader.clear();
            SHOCK.clearRenderState();
            VertexBuffer.unbind();
        }
    }
}
