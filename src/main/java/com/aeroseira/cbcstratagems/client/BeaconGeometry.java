package com.aeroseira.cbcstratagems.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

final class BeaconGeometry {
    static final ResourceLocation METAL = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private static final int FULL = 0xf000f0;

    private BeaconGeometry() {}

    static void orb(PoseStack pose, MultiBufferSource buffers, int light, float open) {
        var shell = buffers.getBuffer(RenderType.entityCutoutNoCull(METAL));
        for (int face = 0; face < 8; face++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(face * 45));
            side(pose, shell, .0f, .09f, .06f, .148f, 0xff39404a, light);
            side(pose, shell, .06f, .148f, .142f, .16f, 0xff545b65, light);
            side(pose, shell, .142f, .16f, .167f, .16f, 0xffff2935, FULL);
            pose.pushPose();
            pose.translate(0, .167, .16);
            pose.mulPose(Axis.XP.rotationDegrees(88 * open));
            pose.translate(0, -.167, -.16);
            side(pose, shell, .167f, .16f, .242f, .144f, 0xff373c46, light);
            side(pose, shell, .242f, .144f, .305f, .075f, 0xff626975, light);
            side(pose, shell, .305f, .075f, .315f, 0, 0xffff4642, FULL);
            pose.popPose();
            side(pose, shell, .16f, .115f, .195f, 0, 0xffff8d67, FULL);
            pose.popPose();
        }
    }

    static void beam(PoseStack pose, MultiBufferSource buffers, float height, float strength, boolean tracking) {
        var beam = buffers.getBuffer(tracking ? RenderType.eyes(METAL) : RenderType.beaconBeam(METAL, true));
        for (int face = 0; face < 8; face++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(face * 45));
            side(pose, beam, 0, .028f, height, .028f, beamColor(0xffc0ae, 244, strength, tracking), FULL);
            side(pose, beam, 0, .065f, height, .065f, beamColor(0xff2038, 112, strength, tracking), FULL);
            side(pose, beam, 0, .13f, height, .13f, beamColor(0xfc1430, 38, strength, tracking), FULL);
            pose.popPose();
        }
    }

    private static int beamColor(int rgb, int alpha, float strength, boolean additive) {
        int a = Math.round(strength * alpha);
        if (!additive) return (a << 24) | rgb;
        return 0xff000000 | ((rgb >> 16) * a / 255 << 16)
                | (((rgb >> 8) & 255) * a / 255 << 8) | ((rgb & 255) * a / 255);
    }

    private static void side(PoseStack pose, VertexConsumer out, float y0, float r0, float y1, float r1,
                             int color, int light) {
        float w0 = r0 * .414214f, w1 = r1 * .414214f;
        vertex(pose, out, -w0, y0, r0, 0, 1, color, light);
        vertex(pose, out, w0, y0, r0, 1, 1, color, light);
        vertex(pose, out, w1, y1, r1, 1, 0, color, light);
        vertex(pose, out, -w1, y1, r1, 0, 0, color, light);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, float x, float y, float z,
                               float u, float v, int color, int light) {
        out.addVertex(pose.last(), x, y, z).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), 0, 0, 1);
    }
}
