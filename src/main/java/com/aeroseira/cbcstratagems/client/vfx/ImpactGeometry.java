// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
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
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL30;

public final class ImpactGeometry extends RenderType {
    private static final double TAU = Math.PI * 2;
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();
    private static final ImpactSceneCopy SCENE_COPY = new ImpactSceneCopy();
    private static TextureTarget fancyClouds;
    private static RenderLevelStageEvent beforeClouds;
    private static boolean drawnWithClouds;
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
    static final double GLARE_OUTER_SCALE = 3.45;
    static final double MAX_GLARE_PULL = .16;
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
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        var pass = IrisCompat.pass();
        if (pass == IrisCompat.Pass.SKIP) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            beforeClouds = null;
            drawnWithClouds = false;
        }
        if (SCENE_COPY.resized(Minecraft.getInstance().getMainRenderTarget())) releaseSceneCopy();
        if (StrikeImpactVfx.active.isEmpty() && !StrikeImpactVfx.hasParticles() && !TacticalImpactVfx.hasEffects()) return;
        var renderer = event.getLevelRenderer();
        var scene = renderer.getParticlesTarget();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            if (pass == IrisCompat.Pass.VANILLA && scene == null && Minecraft.getInstance().options.getCloudsType() != CloudStatus.OFF)
                beforeClouds = event;
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            beforeClouds = null;
            if (pass == IrisCompat.Pass.SHADER) return;
            if (scene == null) {
                if (drawnWithClouds) return;
                setForegroundLayers(null, null);
                draw(event, Minecraft.getInstance().getMainRenderTarget());
                RenderSystem.depthMask(false);
            } else {
                fogStart = RenderSystem.getShaderFogStart();
                fogEnd = RenderSystem.getShaderFogEnd();
            }
        }
        if (pass == IrisCompat.Pass.SHADER && event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // Iris has resolved the world color. The weather G-buffer is no longer the displayed target.
            var view = RenderSystem.getModelViewStack();
            boolean depthMask = GL30.glGetBoolean(GL30.GL_DEPTH_WRITEMASK);
            Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
            view.pushMatrix().mul(event.getModelViewMatrix());
            try {
                RenderSystem.applyModelViewMatrix();
                setForegroundLayers(null, null);
                draw(event, null);
            } finally {
                view.popMatrix();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.depthMask(depthMask);
            }
            return;
        }
        if (pass != IrisCompat.Pass.VANILLA || scene == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;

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
            draw(event, scene);
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderFogStart(previousStart);
            RenderSystem.setShaderFogEnd(previousEnd);
            scene.bindWrite(false);
            attachColor(scene.getColorTextureId());
            main.bindWrite(false);
        }
    }

    private static float fogStart, fogEnd;

    /** Run Fancy's normal cloud draw once, retaining its coverage separately from solid-world depth. */
    public static void renderCloudLayer(Runnable vanillaClouds) {
        var event = beforeClouds;
        if (event == null || IrisCompat.pass() != IrisCompat.Pass.VANILLA) {
            vanillaClouds.run();
            return;
        }
        beforeClouds = null;
        var main = Minecraft.getInstance().getMainRenderTarget();
        if (fancyClouds == null) {
            fancyClouds = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) fancyClouds.enableStencil();
            fancyClouds.setClearColor(0, 0, 0, 0);
        } else if (fancyClouds.width != main.width || fancyClouds.height != main.height) {
            fancyClouds.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        try {
            fancyClouds.clear(Minecraft.ON_OSX);
            fancyClouds.copyDepthFrom(main);
            fancyClouds.bindWrite(false);
            vanillaClouds.run();
            main.bindWrite(false);
            // The cloud target contains premultiplied color, including vanilla texture and fog alpha.
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            fancyClouds.blitToScreen(main.viewWidth, main.viewHeight, false);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            setForegroundLayers(fancyClouds, null);
            draw(event, main);
            drawnWithClouds = true;
            // Weather and the remaining vanilla passes see the original cloud depth as usual.
            main.copyDepthFrom(fancyClouds);
        } finally {
            main.bindWrite(false);
        }
    }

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
        shader.safeGetUniform("ResolvedScene").set((clouds != null ? 1 : 0) | (translucent != null ? 2 : 0));
        shader.setSampler("CloudDepth", clouds == null ? null : clouds.getDepthTextureId());
        shader.setSampler("CloudColor", clouds == null ? null : clouds.getColorTextureId());
        shader.setSampler("TranslucentDepth", translucent == null ? null : translucent.getDepthTextureId());
        shader.setSampler("TranslucentColor", translucent == null ? null : translucent.getColorTextureId());
    }

    private static void draw(RenderLevelStageEvent event, RenderTarget readTarget) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var poses = event.getPoseStack();
        int depth = 0;
        if (StrikeImpactVfx.collectVisible(event.getCamera(), event.getFrustum(), partial)) {
            if (readTarget != null) depth = SCENE_COPY.captureDepth(readTarget);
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
            double burstSurge = ImpactPlume.detonationSurge(age, fx.burstTicks());
            double haloSurge = fx.haloSurge(age);
            if (fx.preset.nuclear()) {
                double energy = gain * fx.nuclearGlareGain(age);
                if (energy > 0) {
                    double rise = fx.rise(age);
                    double y = fx.nuclearCoreHeight(age) + .12 * fx.height() * rise;
                    Vec3 head = new Vec3(fx.variation.leanX * y, y, fx.variation.leanZ * y);
                    Vec3 eyeToHead = offset.add(head);
                    double distance = eyeToHead.length();
                    double pull = Math.min(MAX_GLARE_PULL, .22 * fx.crownRadius(rise) / Math.max(.001, distance));
                    // The emitting face follows the near side of the crown as the viewer moves around it.
                    head = head.subtract(eyeToHead.scale(pull));
                    poses.pushPose();
                    poses.translate(head.x, head.y, head.z);
                    poses.mulPose(event.getCamera().rotation());
                    // The oblate crown looks round when viewed from above or below.
                    double vertical = event.getCamera().getLookVector().y();
                    double thickness = 1 - .35 * rise;
                    double aspect = Math.sqrt(vertical * vertical + (1 - vertical * vertical) * thickness * thickness);
                    poses.scale(1, (float) aspect, 1);
                    nuclearGlare(poses.last().pose(), fx, age, energy, fusion, haloSurge);
                    poses.popPose();
                }
                if (fusion && age < 9 && gain > .001) ignition(poses.last().pose(), fx, age, gain);
                else fx.ignitionArcs = null;
                if (burstSurge > 0 && gain > .001) {
                    Vec3 near = offset.lengthSqr() > 1e-4 ? offset.normalize().scale(-radius * .35) : Vec3.ZERO;
                    poses.pushPose();
                    poses.translate(near.x, fx.fireballHeight(age) + near.y, near.z);
                    poses.mulPose(event.getCamera().rotation());
                    ignitionBurst(poses.last().pose(), fx.variation, radius * 1.65, gain * burstSurge, fusion);
                    poses.popPose();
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
                    if (superHeavy) scale *= 1.85;
                    double spread = Mth.lerp(haloSurge, scale, fx.initialGlareRadius());
                    float white = (float) haloSurge;
                    float red = Mth.lerp(white, fx.variation.glintRed, 1f);
                    float green = Mth.lerp(white, .88f, 1f);
                    float blue = Mth.lerp(white, .68f * fx.variation.glintBlue, 1f);
                    flare(m, WARM, spread, .82 * energy, red, green, blue);
                    flare(m, WARM, spread * .35, energy * (superHeavy ? 1 : .48), red, green, blue);
                    // Brief, low-contrast glints within the conventional flash.
                    rays(m, fx.variation, age, scale * .32, energy * .27, false, .55f);
                    if (burstSurge > 0) ignitionBurst(m, fx.variation, scale * (superHeavy ? .68 : .44), gain * burstSurge, false);
                }
            }
            poses.popPose();
        }
        TacticalImpactVfx.draw(event, partial);
        BUFFER.endBatch();
        // The snapshot now includes the fireball, suspended dust, glare and clouds.
        for (int i = 0; i < StrikeImpactVfx.active.size(); i++) {
            var fx = StrikeImpactVfx.active.get(i);
            if (fx.preset.nuclear() && event.getFrustum().isVisible(fx.bounds)) {
                double radius = fx.shockRadius(Math.max(0, fx.age-1+partial));
                if (radius < .05 || radius >= fx.shockRange) continue;
                if (depth == 0 && readTarget != null) depth = SCENE_COPY.captureDepth(readTarget);
                dome(event, fx, radius, depth, readTarget);
            }
        }
    }

    private static void nuclearGlare(Matrix4f m, ImpactPlume fx, double age, double energy, boolean fusion, double surge) {
        double r = Mth.lerp(surge, fx.nuclearGlareRadius(age), fx.initialGlareRadius());
        float hot = (float)(1 - ImpactPlume.smooth((age - 10) / (.55 * fx.peakTick() - 10)));
        var primary = fusion ? SOLAR : WARM;
        var secondary = fusion ? CRIMSON : WARM;
        float green = fusion ? .94f : .77f;
        float blue = fusion ? .84f : .38f;
        green += (1 - green) * hot;
        blue += (1 - blue) * hot;
        float white = (float) surge;
        float red = Mth.lerp(white, fx.variation.glintRed, 1f);
        float coreBlue = Mth.lerp(white, fx.variation.glintBlue, 1f);
        green = Mth.lerp(white, green, 1f);
        blue = Mth.lerp(white, blue * fx.variation.glintBlue, 1f);
        // Keep the widest Gaussian faint at ignition so the Mach rim and arcs read through it.
        flare(m, secondary, r * GLARE_OUTER_SCALE, energy * Mth.lerp(surge, .92, .22), red, green, blue);
        flare(m, primary, r * 2.40, energy * (.78 + .06 * surge), red, green, blue);
        if (hot > 0) {
            rays(m, fx.variation, age, r, energy * hot * (1 - surge), fusion, hot);
            flare(m, primary, r * 1.18, energy * hot, red, 1f, coreBlue);
            flare(m, primary, r * .62, energy * hot * hot, red, 1f, coreBlue);
        }
    }

    private static void ignitionBurst(Matrix4f m, ImpactVariation variation, double scale, double energy, boolean fusion) {
        var out = BUFFER.getBuffer(fusion ? SOLAR : WARM);
        for (var ray : variation.burstRays) {
            double length = scale * ray.length(), width = scale * ray.width();
            float light = (float) (.84 * energy * ray.alpha());
            burstStreak(out, m, ray, length, width, fusion ? .95f : .78f, fusion ? .88f : .47f, .76f * light);
            burstStreak(out, m, ray, length * .96, width * .27, 1f, .97f, light);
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
                double across = side * width * (tip ? .035 : 1);
                out.addVertex(m, (float) (along * ray.dx() - across * ray.dy()),
                                (float) (along * ray.dy() + across * ray.dx()), 0)
                        .setUv(.5f, .5f + .5f * side).setColor(1f, green, blue, tip ? 0 : alpha);
            }
        }
    }

    private static void rays(Matrix4f m, ImpactVariation variation, double age, double r,
            double energy, boolean fusion, float whiteMix) {
        var out = BUFFER.getBuffer(fusion ? SOLAR : WARM);
        float green = fusion ? .92f + .08f * whiteMix : .85f + .15f * whiteMix;
        float blue = fusion ? .84f + .16f * whiteMix : .56f + .44f * whiteMix;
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

    enum Starburst { SKY, AIRBURST_DOWN, CONTACT, RAIL }

    static void starburst(RenderLevelStageEvent event, Vec3 relative, double radius, Starburst shape, int seed,
                          double age, double life) {
        if (age < 0 || age >= life) return;
        boolean downward = shape == Starburst.AIRBURST_DOWN;
        double fade = Math.clamp((life - age) / (life - (downward ? 2.2 : .9)), 0, 1);
        float alpha = (float)(ImpactFeedback.flashScale() * fade);
        if (alpha <= 0) return;
        double size = radius * fade * fade;
        var poses = event.getPoseStack();
        poses.pushPose();
        poses.translate(relative.x, relative.y, relative.z);
        poses.mulPose(event.getCamera().rotation());
        var matrix = poses.last().pose();
        if (shape == Starburst.CONTACT) {
            flare(matrix, WARM, size, alpha, 1, 1, 1);
            poses.popPose();
            return;
        }
        flare(matrix, WARM, size * (downward ? .35 : .23), alpha, 1, 1, 1);
        if (downward) flare(matrix, WARM, size * .16, alpha, 1, 1, 1);
        var out = BUFFER.getBuffer(WARM);
        double turn = Integer.toUnsignedLong(Mth.murmurHash3Mixer(seed)) * 0x1.0p-32;
        boolean ground = shape == Starburst.RAIL;
        int rays = ground ? 6 : 8;
        double bearing = ground ? (turn - .5) * .32 : turn * TAU;
        double halfWidth = size * (downward ? .052 : .032);
        float green = shape == Starburst.RAIL ? .90f : 1f;
        float blue = shape == Starburst.RAIL ? .94f : 1f;
        for (int i = 0; i < rays; i++) {
            int bits = Mth.murmurHash3Mixer(seed + i + 1);
            boolean major = i == 0 || i == rays / 2;
            double jitter = (bits & 255) / 255.0 - .5;
            double angle = bearing + TAU * (i + (ground && major ? 0 : jitter * .52)) / rays;
            double variation = ((bits >>> 8) & 255) / 255.0;
            double reach = size * (major ? .85 + .30 * variation : .38 + .34 * variation);
            if (downward) {
                angle = -Math.toRadians(8 + 164 * (i + .5 + jitter * .8) / rays);
                reach *= 1.22;
            }
            double x = reach * Math.cos(angle), y = reach * Math.sin(angle) * (ground ? .48 : 1);
            double widthScale = halfWidth / Math.hypot(x, y);
            double sideX = -y * widthScale, sideY = x * widthScale;
            // QUADS splits along core-to-tip. Both triangles share the luminous spine.
            starVertex(out, matrix, 0, 0, green, blue, alpha);
            starVertex(out, matrix, .16 * x + sideX, .16 * y + sideY, green, blue, 0);
            starVertex(out, matrix, x, y, green, blue, 0);
            starVertex(out, matrix, .16 * x - sideX, .16 * y - sideY, green, blue, 0);
        }
        poses.popPose();
    }

    private static void starVertex(VertexConsumer out, Matrix4f matrix, double x, double y, float green, float blue, float alpha) {
        out.addVertex(matrix, (float)x, (float)y, 0).setUv(.5f, .5f).setColor(1f, green, blue, alpha);
    }

    static void afterimage(Matrix4f pose, Vec3 eye, TacticalImpactVfx.Bolt bolt, double age, float gain) {
        if (age < 0 || age >= bolt.end() || gain <= 0) return;
        // Expose the entire segment in the first flash frame, including fractional tick zero.
        double fade = Math.clamp((bolt.end() - age) / (bolt.end() - bolt.hold()), 0, 1);
        var start = bolt.from().subtract(eye);
        var end = bolt.to().subtract(eye);
        var side = start.cross(end).normalize();
        var out = BUFFER.getBuffer(WARM);
        float alpha = (float)(gain * bolt.intensity() * fade * fade);
        if (!bolt.dashes().isEmpty()) {
            var offset = side.scale(bolt.core());
            for (var dash : bolt.dashes()) {
                var a = start.lerp(end, dash.start());
                var b = start.lerp(end, dash.end());
                flashVertex(out, pose, a.subtract(offset), 1, 1, alpha);
                flashVertex(out, pose, a.add(offset), 1, 1, alpha);
                flashVertex(out, pose, b.add(offset), 1, 1, alpha);
                flashVertex(out, pose, b.subtract(offset), 1, 1, alpha);
            }
            return;
        }
        var shoulder = start.lerp(end, .74);
        slash(out, pose, start, shoulder, end, side, bolt.halo(), .98f, .66f * alpha);
        slash(out, pose, start, shoulder, end, side, bolt.core(), 1, alpha);
        for (int i = 0; i < bolt.shears(); i++) {
            double offset = bolt.flank() * bolt.core() * (i == 0 ? 1 : -1);
            var shift = side.scale(offset);
            var root = start.lerp(end, i == 0 ? .04 : .08).add(shift);
            var tip = root.add(end.subtract(start).scale(bolt.shearLength()));
            boltLayer(out, pose, root, tip, side, bolt.core() * .18, 0, 1, 1, alpha);
        }
    }

    private static void slash(VertexConsumer out, Matrix4f pose, Vec3 start, Vec3 shoulder, Vec3 end,
                              Vec3 side, double width, float green, float alpha) {
        boltLayer(out, pose, start, shoulder, side, width * 1.15, width * .82, green, 1, alpha);
        boltLayer(out, pose, shoulder, end, side, width * .82, 0, green, 1, alpha);
    }

    private static void boltLayer(VertexConsumer out, Matrix4f pose, Vec3 start, Vec3 end, Vec3 side,
                                  double w0, double w1, float green, float blue, float alpha) {
        for (int sign = -1; sign <= 1; sign += 2) {
            flashVertex(out, pose, start, green, blue, alpha);
            flashVertex(out, pose, start.add(side.scale(sign * w0)), green, blue, 0);
            flashVertex(out, pose, end.add(side.scale(sign * w1)), green, blue, 0);
            flashVertex(out, pose, end, green, blue, alpha);
        }
    }

    private static void flashVertex(VertexConsumer out, Matrix4f pose, Vec3 p, float g, float b, float a) {
        out.addVertex(pose, (float)p.x, (float)p.y, (float)p.z).setUv(.5f, .5f).setColor(1f, g, b, a);
    }

    /** Sample the luminous spine of the optical texture along the physical transit segment. */
    static void tracer(Matrix4f pose, Vec3 a, Vec3 b, double width, float green, float blue, float alpha) {
        var side = a.cross(b).normalize().scale(width);
        var out = BUFFER.getBuffer(WARM);
        for (int i = 0; i < 4; i++) {
            boolean tip = i >= 2;
            int across = i == 1 || i == 2 ? 1 : -1;
            var p = (tip ? b : a).add(side.scale(across * (tip ? .62 : 1)));
            out.addVertex(pose, (float)p.x, (float)p.y, (float)p.z)
                    .setUv(.5f + across * .18f, tip ? .51f : .49f).setColor(1f, green, blue, alpha);
        }
    }

    private static void flare(Matrix4f m, RenderType type, double radius, double energy,
            float red, float green, float blue) {
        var out = BUFFER.getBuffer(type);
        for (int k = 0; k < 4; k++) {
            int u = k == 1 || k == 2 ? 1 : 0;
            int v = k >= 2 ? 1 : 0;
            out.addVertex(m, (float)((2*u-1)*radius), (float)((1-2*v)*radius), 0)
                    .setUv(u, v).setColor(red, green, blue, (float)energy);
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
        beforeClouds = null;
        if (fancyClouds != null) {
            fancyClouds.destroyBuffers();
            fancyClouds = null;
        }
        releaseSceneCopy();
        if (screenTriangle != null) screenTriangle.close();
        screenTriangle = null;
    }

    private static void dome(RenderLevelStageEvent event, ImpactPlume fx, double radius, int depth, RenderTarget readTarget) {
        var eye = event.getCamera().getPosition();
        double inside = radius - eye.distanceTo(fx.pos);
        double opacity = fx.intensity * (1-ImpactPlume.smooth(inside/6))
                * (1-ImpactPlume.smooth((radius/fx.shockRange-.90)/.10));
        if (opacity <= 0) return;
        var target = Minecraft.getInstance().getMainRenderTarget();
        int color = depth != 0 ? SCENE_COPY.captureColor(readTarget) : 0;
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
            shockShader.safeGetUniform("ProjMat").set(event.getProjectionMatrix());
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
