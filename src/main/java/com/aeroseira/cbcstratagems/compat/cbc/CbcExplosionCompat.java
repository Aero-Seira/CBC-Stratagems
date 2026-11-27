package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;

public final class CbcExplosionCompat {
    private static final String KEY = "cbc_stratagems:impact_fx";

    static void mark(Entity shell, StrikeImpactVfxPreset preset) {
        var tag = new CompoundTag();
        tag.putByte("preset", (byte) preset.id);
        tag.putBoolean("pending", true);
        shell.getPersistentData().put(KEY, tag);
    }

    public static void detonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getExplosion() instanceof ShellExplosion blast)) return;
        Entity source = blast.getDirectSourceEntity();
        if (source == null) return;
        var tag = source.getPersistentData().getCompound(KEY);
        if (!tag.getBoolean("pending")) return;
        for (var preset : StrikeImpactVfxPreset.values()) {
            if (preset.id == tag.getByte("preset")) {
                tag.putBoolean("pending", false);
                ClientboundStratagemImpactFxPacket.broadcast(level, blast.center(), preset);
                return;
            }
        }
    }
}
