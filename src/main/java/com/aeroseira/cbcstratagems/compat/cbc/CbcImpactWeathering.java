package com.aeroseira.cbcstratagems.compat.cbc;

import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.world.level.block.state.BlockState;
import rbasamoyai.createbigcannons.block_hit_effects.BlockImpactTransformationHandler;
import rbasamoyai.createbigcannons.config.CBCConfigs;

public final class CbcImpactWeathering {
    private CbcImpactWeathering() {}

    @Nullable
    public static UnaryOperator<BlockState> atIgnition() {
        return CBCConfigs.server().munitions.projectilesChangeSurroundings.get()
                ? BlockImpactTransformationHandler::transformBlock : null;
    }
}
