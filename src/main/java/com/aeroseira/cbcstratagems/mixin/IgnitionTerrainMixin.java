package com.aeroseira.cbcstratagems.mixin;

import com.aeroseira.cbcstratagems.destruction.IgnitionTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class IgnitionTerrainMixin {
    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void cbcStratagems$preserveTerrain(
            BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> callback) {
        IgnitionTerrain.beforeWrite((LevelChunk) (Object) this, pos, state);
    }
}
