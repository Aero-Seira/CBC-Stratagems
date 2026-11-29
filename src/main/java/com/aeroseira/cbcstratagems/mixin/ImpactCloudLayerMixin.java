// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.mixin;

import com.aeroseira.cbcstratagems.client.vfx.ImpactGeometry;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class ImpactCloudLayerMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FDDD)V"))
    private void cbcStratagems$cloudLayer(LevelRenderer renderer, PoseStack pose, Matrix4f view, Matrix4f projection,
            float partial, double x, double y, double z, Operation<Void> draw) {
        ImpactGeometry.renderCloudLayer(() -> draw.call(renderer, pose, view, projection, partial, x, y, z));
    }
}
