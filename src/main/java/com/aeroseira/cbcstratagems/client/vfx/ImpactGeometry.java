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
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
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
    private static final RenderType BLUE = optical("glare_fusion_blue");
    private static final RenderType VIOLET = optical("glare_fusion_violet");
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
                double hold = fusion ? 155 : 118;
                double fade = 1 - ImpactPlume.smooth((age - hold) / (fx.preset.glareTicks - hold));
                double energy = gain * Math.pow(Math.max(0, fade), 1.15);
                if (energy > .001) {
                    Vec3 near = offset.lengthSqr() > 1e-4 ? offset.normalize().scale(-radius * .35) : Vec3.ZERO;
                    poses.translate(near.x, fx.fireballHeight(age) + near.y, near.z);
                    poses.mulPose(event.getCamera().rotation());
                    star(poses.last().pose(), fx, age, energy, fusion);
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
                    flare(m, fx.variation, WARM, scale, energy);
                    // Brief, low-contrast glints within the conventional flash.
                    rays(m, fx.variation, age, scale * .32, energy * .27, false, .55f);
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

    private static void star(Matrix4f m, ImpactPlume fx, double age, double energy, boolean fusion) {
        // Seamless white-out handoff: huge blinding bloom at detonation that contracts into a thick radiant starburst.
        double handoff = 1.0 - ImpactPlume.smooth(age / (fusion ? 115.0 : 84.0));
        double shrink = .68 + .32 * Math.sqrt(Math.max(0, energy));
        double r = fx.radius * (.85 + .30 * ImpactPlume.easeOut(age / 10.0) + 1.05 * handoff) * shrink;
        // Leave terrain landmarks visible through the early refraction, then open up the corona.
        r *= .38 + .62*ImpactPlume.smooth((age-6)/16);
        var primary = fusion ? BLUE : WARM;
        var secondary = fusion ? VIOLET : WARM;
        float whiteMix = (float) Math.clamp(.28 + .72 * handoff, 0, 1);

        rays(m, fx.variation, age, r, energy, fusion, whiteMix);
        // Layer the corona behind its white-hot heart.
        flare(m, fx.variation, secondary, r * (3.15 + 1.35 * handoff), Math.min(1.0, energy * (.62 + .35 * handoff)));
        flare(m, fx.variation, primary, r * (2.05 + .75 * handoff), Math.min(1.0, energy * (.88 + .12 * handoff)));
        flare(m, fx.variation, primary, r * 1.18, Math.min(1.0, energy));
        flare(m, fx.variation, primary, r * .62, Math.min(1.0, energy));
    }

    private static void rays(Matrix4f m, ImpactVariation variation, double age, double r,
            double energy, boolean fusion, float whiteMix) {
        var primary = fusion ? BLUE : WARM;
        var secondary = fusion ? VIOLET : WARM;
        // Draw the two families in batches, then interleave them around the circle.
        int count = variation.rayCount;
        for (int spoke = 0; spoke < count; spoke++) {
            boolean longRay = spoke < count / 2;
            int i = 2 * (spoke % (count / 2)) + (longRay ? 0 : 1);
            double angle = variation.rayPhase + TAU * i / count + .09 * Math.sin(i * 4.1 + variation.rayPhase)
                    + (longRay ? .0016 : -.0012) * variation.spin * age;
            double length = r * (longRay ? 2.75 : 1.75) * (.86 + .20 * Math.cos(i * 2.3));
            double outerWidth = r * (longRay ? .34 : .24);
            double innerWidth = r * (longRay ? .17 : .12);
            double dx = Math.cos(angle), dy = Math.sin(angle);
            var out = BUFFER.getBuffer(fusion && !longRay ? secondary : primary);

            float red = fusion && longRay ? (.62f + .38f * whiteMix) : 1f;
            float green = fusion && !longRay ? (.70f + .30f * whiteMix) : (.85f + .15f * whiteMix);
            float blue = fusion ? 1f : (.56f + .44f * whiteMix);

            // Wide soft outer ray beam
            float outerAlpha = (float) Math.min(1.0, energy * (longRay ? .78 : .62));
            for (int k = 0; k < 4; k++) {
                boolean tip = k == 1 || k == 2;
                double side = (k < 2 ? -1 : 1) * outerWidth * (tip ? .08 : 1);
                double along = tip ? length : -outerWidth * .25;
                out.addVertex(m, (float) (along * dx - side * dy), (float) (along * dy + side * dx), 0)
                        .setUv(.5f, k < 2 ? 0 : 1)
                        .setColor(red * variation.glintRed, green, blue * variation.glintBlue, tip ? 0 : outerAlpha);
            }
            // Intense white-hot inner ray core
            float innerAlpha = (float) Math.min(1.0, energy * (longRay ? .96 : .78));
            for (int k = 0; k < 4; k++) {
                boolean tip = k == 1 || k == 2;
                double side = (k < 2 ? -1 : 1) * innerWidth * (tip ? .04 : 1);
                double along = tip ? length * .78 : -innerWidth * .2;
                out.addVertex(m, (float) (along * dx - side * dy), (float) (along * dy + side * dx), 0)
                        .setUv(.5f, k < 2 ? 0 : 1).setColor(1f, fusion ? .97f : .96f, fusion ? 1f : .88f,
                                tip ? 0 : innerAlpha);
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
