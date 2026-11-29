package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.destruction.StrikeDestructionManager;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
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

    // CBC assigns terrain permission after ExplosionEvent.Start. Its raycast can transform a wall
    // before Detonate exposes the final lists. Suppress just those edits on a claimed shell.
    public static void beforeRaycast(Explosion explosion) {
        if (!(explosion instanceof ShellExplosion blast)) return;
        Entity source = blast.getDirectSourceEntity();
        if (source != null && source.level() instanceof ServerLevel && ModConfigs.destructionEnabled()
                && StrikeDestructionManager.supports(pendingPreset(source))) blast.setCanDamageTerrain(false);
    }

    @Nullable
    private static StrikeImpactVfxPreset pendingPreset(Entity source) {
        var tag = source.getPersistentData().getCompound(KEY);
        if (tag.getBoolean("pending")) {
            for (var preset : StrikeImpactVfxPreset.values()) {
                if (preset.id == tag.getByte("preset")) return preset;
            }
        }
        return null;
    }

    public static void detonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getExplosion() instanceof ShellExplosion blast)) return;
        Entity source = blast.getDirectSourceEntity();
        if (source == null) return;
        var preset = pendingPreset(source);
        if (preset == null) return;
        source.getPersistentData().getCompound(KEY).putBoolean("pending", false);
        if (ModConfigs.destructionEnabled() && StrikeDestructionManager.supports(preset)) {
            event.getAffectedBlocks().clear();
            event.getAffectedEntities().clear();
            StrikeDestructionManager.trigger(level, blast.center(), preset, source, blast.getIndirectSourceEntity());
        } else {
            ClientboundStratagemImpactFxPacket.broadcast(level, blast.center(), preset);
        }
    }
}
