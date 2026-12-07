package com.aeroseira.cbcstratagems.compat.cbc;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.state.BlockState;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.block_armor_properties.BlockArmorPropertiesHandler;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

final class CbcStoppedBlockHit {
    private CbcStoppedBlockHit() {}

    /** CBC's STOP contact, before a fuze or the rail impact can replace the struck block. */
    static void apply(AbstractCannonProjectile projectile, ProjectileContext context, BlockState state, BlockHitResult hit, Vec3 outgoing, boolean playEffect) {
        state.onProjectileHit(projectile.level(), state, hit, projectile);
        if (projectile.level().isClientSide || !playEffect) return;

        var armor = BlockArmorPropertiesHandler.getProperties(state);
        Vec3 at = hit.getLocation();
        for (var material : armor.containedBlockStates(projectile.level(), state, hit.getBlockPos().immutable(), true)) {
            context.addPlayedEffect(new ClientboundPlayBlockHitEffectPacket(material, projectile.getType(), false, true,
                    at.x, at.y, at.z, (float) outgoing.x, (float) outgoing.y, (float) outgoing.z));
        }
    }
}
