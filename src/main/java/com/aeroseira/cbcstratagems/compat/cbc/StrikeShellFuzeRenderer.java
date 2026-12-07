package com.aeroseira.cbcstratagems.compat.cbc;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.engine_room.flywheel.api.instance.Instancer;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.OrientedInstance;
import dev.engine_room.flywheel.lib.model.Models;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import java.util.HashMap;
import java.util.Map;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBlockEntity;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBlockVisual;

final class StrikeShellFuzeRenderer implements BlockEntityRenderer<FuzedBlockEntity> {
    private record Mounts(PartialModel head, PartialModel base) {}
    private static final Map<ResourceLocation, Mounts> MOUNTS = new HashMap<>();

    static void registerPartials() {
        for (var shell : CbcStrikeShells.SHELLS) {
            var id = shell.block.getId();
            var path = id.withPrefix("block/");
            MOUNTS.put(id, new Mounts(PartialModel.of(path.withSuffix("/head_fuze")),
                    PartialModel.of(path.withSuffix("/base_fuze"))));
        }
    }

    private static PartialModel mount(BlockState state, boolean base) {
        var models = MOUNTS.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        return base ? models.base() : models.head();
    }

    private static void orient(BlockState state, PoseStack pose) {
        if (((StrikeShellBlock) state.getBlock()).isRaisedHellbomb(state)) {
            // Rotate the placed partial around Y=8, then align it to Y'=32-Y.
            pose.translate(0, 1, 0);
        }
        pose.rotateAround(state.getValue(BlockStateProperties.FACING).getRotation(), .5f, .5f, .5f);
    }

    @Override
    public void render(FuzedBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!be.hasFuze() || VisualizationManager.supportsVisualization(be.getLevel())) return;
        var state = be.getBlockState();
        var model = mount(state, ((StrikeShellBlock) state.getBlock()).isBaseFuze());
        pose.pushPose();
        orient(state, pose);
        CachedBuffers.partial(model, state).light(light).overlay(overlay).renderInto(pose, buffers.getBuffer(RenderType.cutout()));
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(FuzedBlockEntity be) {
        var state = be.getBlockState();
        var block = (StrikeShellBlock) state.getBlock();
        var facing = state.getValue(BlockStateProperties.FACING);
        int reach = block.fuzeRenderExtension();
        var bounds = new AABB(be.getBlockPos()).expandTowards(facing.getStepX() * reach,
                facing.getStepY() * reach, facing.getStepZ() * reach);
        return block.isRaisedHellbomb(state) ? bounds.expandTowards(0, 1, 0) : bounds;
    }

    static final class Visual extends FuzedBlockVisual {
        Visual(VisualizationContext context, FuzedBlockEntity be, float partialTick) {
            super(context, be, partialTick);
        }

        @Override
        protected Instancer<OrientedInstance> fuzeProvider(Direction mountDirection) {
            var facing = blockState.getValue(BlockStateProperties.FACING);
            var model = mount(blockState, mountDirection != facing);
            return instancerProvider().instancer(InstanceTypes.ORIENTED, Models.partial(model, blockState, StrikeShellFuzeRenderer::orient));
        }
    }
}
