package com.aeroseira.cbcstratagems.destruction;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.phys.Vec3;

/** Record the damage submitted to hurt, even when it exceeds vanilla's maximum health attribute. */
final class DamageRecordingCow extends Cow {
    float received, flash, shock;

    DamageRecordingCow(ServerLevel level, BlockPos position) {
        super(EntityType.COW, level);
        setNoAi(true);
        setNoGravity(true);
        getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        moveTo(Vec3.atBottomCenterOf(position));
        level.addFreshEntity(this);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        received += amount;
        switch (source.getMsgId()) {
            case "cbc_stratagems.strike_flash" -> flash += amount;
            case "cbc_stratagems.strike_shock" -> shock += amount;
        }
        // Keep a witness alive across fronts while still running vanilla's damage pipeline.
        return super.hurt(source, amount / 1000);
    }
}
