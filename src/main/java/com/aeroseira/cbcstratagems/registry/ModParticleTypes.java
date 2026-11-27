package com.aeroseira.cbcstratagems.registry;

import com.aeroseira.cbcstratagems.CBCStratagems;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

public final class ModParticleTypes {
    public static final DeferredRegister<ParticleType<?>> TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, CBCStratagems.MOD_ID);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIRE = register("impact_fire");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FUSION_FIRE = register("impact_fusion_fire");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BRIGHT_CLOUD = register("impact_bright_cloud");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SMOKE = register("impact_smoke");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> UNDERLIT_SMOKE = register("impact_underlit_smoke");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DUST = register("impact_dust");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SPARK = register("impact_spark");

    private static DeferredHolder<ParticleType<?>, SimpleParticleType> register(String name) {
        return TYPES.register(name, () -> new SimpleParticleType(false));
    }
}
