package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.destruction.StrikeDestructionManager;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonCommonShellProperties;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonFuzePropertiesComponent;
import rbasamoyai.createbigcannons.munitions.big_cannon.config.BigCannonProjectilePropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.EntityDamagePropertiesComponent;

final class StrikeShellProjectile extends FuzedBigCannonProjectile {
    private final CbcStrikeShells.Shell shell;

    StrikeShellProjectile(EntityType<? extends StrikeShellProjectile> type, Level level, CbcStrikeShells.Shell shell) {
        super(type, level);
        this.shell = shell;
    }

    @Override
    protected void detonate(Position pos) {
        if (!(level() instanceof ServerLevel level)) return;
        var center = new Vec3(pos.x(), pos.y(), pos.z());
        var preset = shell.preset;
        if (!StrikeDestructionManager.trigger(level, center, preset, this, getOwner())) {
            float clearance = (float) StrikeGroundContact.clearance(level, center, 2 * preset.ring);
            new ClientboundStratagemImpactFxPacket(center.x, center.y, center.z, preset.intensity, preset,
                    -1, 0, 1, 0, clearance).broadcast(level);
        }
        // CBC owns removal in the impact, clip and tick paths that invoked this callback.
    }

    @Override
    public BlockState getRenderedBlockState() {
        return shell.block.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH)
                .setValue(StrikeShellBlock.IN_FLIGHT, true);
    }

    private BigCannonCommonShellProperties properties() {
        return CBCMunitionPropertiesHandlers.COMMON_SHELL_BIG_CANNON_PROJECTILE.getPropertiesOf(this);
    }

    @Override
    protected BigCannonFuzePropertiesComponent getFuzeProperties() {
        return properties().fuze();
    }

    @Override
    protected BigCannonProjectilePropertiesComponent getBigCannonProjectileProperties() {
        return properties().bigCannonProperties();
    }

    @Override
    public EntityDamagePropertiesComponent getDamageProperties() {
        return properties().damage();
    }

    @Override
    protected BallisticPropertiesComponent getBallisticProperties() {
        return properties().ballistics();
    }
}
