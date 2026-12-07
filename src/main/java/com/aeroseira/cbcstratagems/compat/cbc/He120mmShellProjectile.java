package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellProjectile;

public final class He120mmShellProjectile extends HEShellProjectile {
    He120mmShellProjectile(EntityType<? extends He120mmShellProjectile> type, Level level) {
        super(type, level);
    }

    @Override
    protected void detonate(Position pos) {
        ProjectileAudio.play(this, pos, ProjectileAudio.explosion(this).orElse(ModSoundEvents.IMPACT_120MM.getId()), WorldSoundCurve.HEAVY);
        super.detonate(pos);
    }

    @Override
    public BlockState getRenderedBlockState() {
        return CbcStrikeShells.HE_120MM_BLOCK.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
    }
}
