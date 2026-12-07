package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.entity.StratagemBeaconProjectile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public final class StratagemBeaconRenderer extends EntityRenderer<StratagemBeaconProjectile> {
    public StratagemBeaconRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .15f;
    }

    @Override public ResourceLocation getTextureLocation(StratagemBeaconProjectile entity) { return BeaconGeometry.METAL; }

    @Override public void render(StratagemBeaconProjectile entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, .16, 0);
        pose.mulPose(entity.rotation(partial));
        pose.translate(0, -.16, 0);
        BeaconGeometry.orb(pose, buffers, light, 0);
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }
}
