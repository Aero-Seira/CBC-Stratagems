package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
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
    private static final int SLICES = 64;
    private static final int ROWS = 24;
    private static final double TAU = Math.PI * 2;
    private static final double[] COS = new double[SLICES + 1], SIN = new double[SLICES + 1];
    private static final Vec3[][] NORMAL = new Vec3[ROWS + 1][SLICES + 1];
    private static final Point[][] SURFACE = new Point[ROWS + 1][SLICES + 1];
    private static final MultiBufferSource.BufferSource BUFFER =
            MultiBufferSource.immediate(new ByteBufferBuilder(262144));
    private static ShaderInstance cloudShader, opticalShader;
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
    private static final RenderType TRANSLUCENT = layer("cbc_impact_volume", TRANSLUCENT_TRANSPARENCY, true);

    static {
        for (int i = 0; i <= SLICES; i++) {
            double angle = TAU * i / SLICES;
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
            for (int j = 0; j <= ROWS; j++) {
                double lat = Math.PI * ((double) j/ROWS - .5);
                NORMAL[j][i] = new Vec3(Math.cos(lat)*COS[i], Math.sin(lat), Math.cos(lat)*SIN[i]);
                SURFACE[j][i] = new Point();
            }
        }
    }

    private ImpactGeometry(String name, VertexFormat format, VertexFormat.Mode mode, int size,
            boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    private static RenderType layer(String name, TransparencyStateShard blend, boolean sort) {
        return create(name, DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 262144, false, sort,
                CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setTransparencyState(blend)
                        .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL).createCompositeState(false));
    }

    static void registerShader(RegisterShadersEvent event) {
        try {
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
        if (StrikeImpactVfx.active.isEmpty() && !StrikeImpactVfx.hasParticles()) return;
        var renderer = event.getLevelRenderer();
        var scene = renderer.getParticlesTarget();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            if (scene == null) {
                setForegroundLayers(null, null);
                draw(event);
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
        setForegroundLayers(cloudShader, clouds, translucent);
        setForegroundLayers(opticalShader, clouds, translucent);
    }

    private static void setForegroundLayers(ShaderInstance shader, RenderTarget clouds, RenderTarget translucent) {
        shader.safeGetUniform("ResolvedScene").set(clouds == null ? 0 : 1);
        shader.setSampler("CloudDepth", clouds == null ? null : clouds.getDepthTextureId());
        shader.setSampler("CloudColor", clouds == null ? null : clouds.getColorTextureId());
        shader.setSampler("TranslucentDepth", translucent == null ? null : translucent.getDepthTextureId());
        shader.setSampler("TranslucentColor", translucent == null ? null : translucent.getColorTextureId());
    }

    private static void draw(RenderLevelStageEvent event) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var poses = event.getPoseStack();
        if (StrikeImpactVfx.hasParticles()) {
            StrikeImpactVfx.renderParticles(BUFFER.getBuffer(PARTICLES), event.getCamera(), event.getFrustum(), partial);
            BUFFER.endBatch(PARTICLES);
        }
        for (var fx : StrikeImpactVfx.active) {
            if (!event.getFrustum().isVisible(fx.bounds)) continue;
            double age = fx.age+partial;
            Vec3 offset = fx.pos.subtract(event.getCamera().getPosition());
            poses.pushPose();
            poses.translate(offset.x, offset.y, offset.z);
            Matrix4f m = poses.last().pose();
            boolean fusion = fx.preset == StrikeImpactVfxPreset.FUSION;
            if (fusion && age > 7 && age < 18) dome(BUFFER.getBuffer(TRANSLUCENT), m, fx, offset, age);
            double gain = fx.intensity * ImpactFeedback.flashScale();
            double radius = fx.preset.radius;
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
                    double scale = radius*(1.9+1.35*(1-ImpactPlume.smooth(u)))*(.58+.42*ImpactPlume.easeOut(age/7));
                    double height = fx.preset.capRadius == 0 ? radius*.24 : fx.fireballHeight(age);
                    Vec3 near = offset.normalize().scale(-radius*.60);
                    poses.translate(near.x, height+near.y, near.z);
                    poses.mulPose(event.getCamera().rotation());
                    flare(poses.last().pose(), WARM, scale, energy);
                }
            }
            poses.popPose();
        }
        BUFFER.endBatch();
    }

    private static void star(Matrix4f m, ImpactPlume fx, double age, double energy, boolean fusion) {
        // Seamless white-out handoff: huge blinding bloom at detonation that contracts into a thick radiant starburst.
        double handoff = 1.0 - ImpactPlume.smooth(age / (fusion ? 115.0 : 84.0));
        double shrink = .68 + .32 * Math.sqrt(Math.max(0, energy));
        double r = fx.preset.radius * (.85 + .30 * ImpactPlume.easeOut(age / 10.0) + 1.05 * handoff) * shrink;
        var primary = fusion ? BLUE : WARM;
        var secondary = fusion ? VIOLET : WARM;
        float whiteMix = (float) Math.clamp(.28 + .72 * handoff, 0, 1);

        // Layer 1: broad, lush outer corona rays so the burst feels dense and volumetric, never needle-thin.
        int count = fusion ? 20 : 16;
        for (int spoke = 0; spoke < count; spoke++) {
            boolean longRay = spoke < count / 2;
            int i = 2 * (spoke % (count / 2)) + (longRay ? 0 : 1);
            double angle = fx.bearing + TAU * i / count + .09 * Math.sin(i * 4.1)
                    + (longRay ? .0016 : -.0012) * age;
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
                        .setUv(.5f, k < 2 ? 0 : 1).setColor(red, green, blue, tip ? 0 : outerAlpha);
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
        // Layer 2: stacked radiant orbs for a thick blinding white-hot heart that smoothly fades out of the white screen.
        flare(m, secondary, r * (3.15 + 1.35 * handoff), Math.min(1.0, energy * (.62 + .35 * handoff)));
        flare(m, primary, r * (2.05 + .75 * handoff), Math.min(1.0, energy * (.88 + .12 * handoff)));
        flare(m, primary, r * 1.18, Math.min(1.0, energy));
        flare(m, primary, r * .62, Math.min(1.0, energy));
    }

    private static void flare(Matrix4f m, RenderType type, double radius, double energy) {
        var out = BUFFER.getBuffer(type);
        for (int k = 0; k < 4; k++) {
            int u = k == 1 || k == 2 ? 1 : 0;
            int v = k >= 2 ? 1 : 0;
            out.addVertex(m, (float)((2*u-1)*radius), (float)((1-2*v)*radius), 0)
                    .setUv(u, v).setColor(1f, 1f, 1f, (float)energy);
        }
    }

    private static void dome(VertexConsumer out, Matrix4f m, ImpactPlume fx, Vec3 offset, double age) {
        double t = (age-7)/11;
        double radius = fx.preset.ring*(.24+.71*ImpactPlume.easeOut(t*1.6));
        double opacity = fx.intensity*ImpactPlume.smooth(t*7)*(1-ImpactPlume.smooth(t));
        double height = .80;
        for (int j = ROWS/2; j <= ROWS; j++) {
            for (int i = 0; i <= SLICES; i++) {
                var n = NORMAL[j][i];
                var p = SURFACE[j][i];
                p.x = radius*n.x;
                p.y = radius*n.y*height;
                p.z = radius*n.z;
                double dx = p.x+offset.x, dy = p.y+offset.y, dz = p.z+offset.z;
                // Inverse-transpose normal of the flattened hemisphere, dotted with vertex-to-eye.
                double ny = n.y/height;
                double length = Math.sqrt((dx*dx+dy*dy+dz*dz)*(n.x*n.x+ny*ny+n.z*n.z));
                double cosine = Math.abs(dx*n.x+dy*ny+dz*n.z)/Math.max(.001, length);
                p.alpha = .074*opacity*Math.pow(Math.max(0, 1-cosine), 2.2);
            }
        }
        for (int j = ROWS/2; j < ROWS; j++) {
            for (int i = 0; i < SLICES; i++) {
                SURFACE[j][i].emit(out,m);
                SURFACE[j][i+1].emit(out,m);
                SURFACE[j+1][i+1].emit(out,m);
                SURFACE[j+1][i].emit(out,m);
            }
        }
    }

    private static final class Point {
        double x, y, z, alpha;

        void emit(VertexConsumer out, Matrix4f m) {
            vertex(out, m, x, y, z, .93, .97, 1, alpha);
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f m, double x, double y, double z,
            double red, double green, double blue, double alpha) {
        out.addVertex(m, (float)x, (float)y, (float)z).setColor((float)red, (float)green, (float)blue,
                (float)Math.clamp(alpha, 0, 1));
    }
}
