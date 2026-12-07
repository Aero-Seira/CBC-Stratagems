package com.aeroseira.cbcstratagems.registry;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModSoundEvents {
    static final java.util.Map<String, SoundEvent> definitions = new java.util.HashMap<>();
    static final DeferredRegister<SoundEvent> SOUND_EVENTS = DeferredRegister.create(Registries.SOUND_EVENT, CBCStratagems.MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> UI_OPEN = fixed("ui_open", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_CLOSE = fixed("ui_close", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT = fixed("input", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_COMPLETE = fixed("input_complete", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_FAILED = fixed("input_failed", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> BEACON_THROW = fixed("beacon_throw", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> BEACON_LAND = fixed("beacon_land", 96F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRIKE_DENIED = fixed("strike_denied", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRIKE_START = fixed("strike_start", 96F);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_FLYBY = fixed("eagle_flyby", WorldSoundCurve.FIRE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> ORBITAL_FIRE = fixed("orbital_fire", WorldSoundCurve.FIRE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> RAILCANNON_LOCK = fixed("railcannon_lock", 128F);
    public static final DeferredHolder<SoundEvent, SoundEvent> RAILCANNON_CHARGE = fixed("railcannon_charge", 128F);
    public static final DeferredHolder<SoundEvent, SoundEvent> RAILCANNON_FIRE = fixed("railcannon_fire", WorldSoundCurve.FIRE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_SUPER_HEAVY = fixed("impact_super_heavy", WorldSoundCurve.SUPER_HEAVY.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_CLUSTER = fixed("impact_cluster", WorldSoundCurve.AIRBURST.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_STRAFE = fixed("impact_strafe", WorldSoundCurve.STRAFE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_CLUSTER_BOMBLET = fixed("impact_cluster_bomblet", WorldSoundCurve.BOMBLET.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_AIRBURST = fixed("impact_airburst", WorldSoundCurve.AIRBURST.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_RAILCANNON = fixed("impact_railcannon", WorldSoundCurve.RAIL.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_HEAVY = fixed("impact_heavy", WorldSoundCurve.HEAVY.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_FISSION = fixed("impact_fission", WorldSoundCurve.NUCLEAR.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_FUSION = fixed("impact_fusion", WorldSoundCurve.NUCLEAR.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_FUSION_PLASMA = fixed("impact_fusion_plasma", WorldSoundCurve.FUSION_PLASMA.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_ENGINE = fixed("eagle_engine", WorldSoundCurve.FIRE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_STRAFE = fixed("eagle_strafe", WorldSoundCurve.FIRE.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_SMOKE_IMPACT = fixed("eagle_smoke_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_GAS_IMPACT = fixed("eagle_gas_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> HELLPOD_IMPACT = fixed("hellpod_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_500KG_FUSE = fixed("eagle_500kg_fuse", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> EAGLE_500KG_IMPACT = fixed("eagle_500kg_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> HELLBOMB_IMPACT = fixed("hellbomb_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_READY = fixed("stratagem_ready", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_INBOUND_3 = fixed("stratagem_inbound_3", 96F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_INBOUND_2 = fixed("stratagem_inbound_2", 96F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_INBOUND_1 = fixed("stratagem_inbound_1", 96F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_COOLDOWN_3 = fixed("stratagem_cooldown_3", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_COOLDOWN_2 = fixed("stratagem_cooldown_2", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> STRATAGEM_COOLDOWN_1 = fixed("stratagem_cooldown_1", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_1 = fixed("input_1", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_2 = fixed("input_2", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_3 = fixed("input_3", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_4 = fixed("input_4", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_5 = fixed("input_5", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_6 = fixed("input_6", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_7 = fixed("input_7", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> INPUT_8 = fixed("input_8", 64F);
    public static final DeferredHolder<SoundEvent, SoundEvent> ORBITAL_EMS_IMPACT = fixed("orbital_ems_impact", WorldSoundCurve.IMPACT.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> ORBITAL_INCOMING = fixed("orbital_incoming", WorldSoundCurve.INCOMING.radius);

    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_120MM = fixed("impact_120mm", WorldSoundCurve.HEAVY.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> ORBITAL_AIRBURST_INCOMING = fixed("orbital_airburst_incoming", WorldSoundCurve.INCOMING.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_HEAVY_SYNTH = fixed("impact_heavy_synth", WorldSoundCurve.HEAVY.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_SUPER_HEAVY_SILO = fixed("impact_super_heavy_silo", WorldSoundCurve.SUPER_HEAVY.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_AIRBURST_LEGACY = fixed("impact_airburst_legacy", WorldSoundCurve.AIRBURST.radius);
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT_CLUSTER_BOMBLET_LEGACY = fixed("impact_cluster_bomblet_legacy", WorldSoundCurve.BOMBLET.radius);

    public static final java.util.List<DeferredHolder<SoundEvent, SoundEvent>> INPUT_STEPS = java.util.List.of(
            INPUT_1, INPUT_2, INPUT_3, INPUT_4, INPUT_5, INPUT_6, INPUT_7, INPUT_8);

    private static DeferredHolder<SoundEvent, SoundEvent> fixed(String name, float range) {
        var event = SoundEvent.createFixedRangeEvent(CBCStratagems.id(name), range);
        definitions.put(name, event);
        return SOUND_EVENTS.register(name, () -> event);
    }

    private ModSoundEvents() {
    }

    public static void register(IEventBus modEventBus) {
        SOUND_EVENTS.register(modEventBus);
    }

}
