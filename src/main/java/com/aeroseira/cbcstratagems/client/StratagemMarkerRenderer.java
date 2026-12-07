package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public class StratagemMarkerRenderer extends EntityRenderer<StratagemMarkerEntity> {
    public StratagemMarkerRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(StratagemMarkerEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        float unfold = Mth.clamp((entity.tickCount + partialTick) / 14f, 0, 1);
        unfold = unfold * unfold * (3 - 2 * unfold);
        BeaconGeometry.orb(poseStack, bufferSource, packedLight, unfold);
        var target = entity.lockedEntity();
        Vec3 end = Vec3.ZERO, axis = new Vec3(0, StratagemMarkerEntity.BEAM_HEIGHT, 0);
        if (entity.isAutoLockActive()) {
            if (entity.lockOrigin() == null) return;
            if (target != null) end = target.getPosition(partialTick).add(0, target.getBbHeight() * .5, 0)
                    .subtract(entity.getPosition(partialTick));
            axis = entity.lockOrigin().subtract(entity.getPosition(partialTick)).subtract(end);
        } else end = new Vec3(0, .18, 0);
        if (axis.lengthSqr() > .0001) {
            poseStack.pushPose();
            poseStack.translate(end.x, end.y, end.z);
            var unit = axis.normalize();
            poseStack.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float)unit.x, (float)unit.y, (float)unit.z));
            BeaconGeometry.beam(poseStack, bufferSource, (float)axis.length(), unfold, entity.isAutoLockActive());
            poseStack.popPose();
        }
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(StratagemMarkerEntity entity) {
        return BeaconRenderer.BEAM_LOCATION;
    }
}
