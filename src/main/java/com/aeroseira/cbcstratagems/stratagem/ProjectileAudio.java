package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import java.util.Optional;
import net.minecraft.core.Position;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;

public final class ProjectileAudio {
    private static final String IMPACT = "cbc_stratagems:impact_sound", EXPLOSION = "cbc_stratagems:explosion_sound";
    private static final String FUSE_AT = "cbc_stratagems:fuse_sound_at";

    private ProjectileAudio() {}

    public static SoundEvent resolve(ResourceLocation id) {
        return BuiltInRegistries.SOUND_EVENT.getOptional(id).orElseGet(() -> SoundEvent.createVariableRangeEvent(id));
    }

    public static SoundEvent arrivalSound(StrikeImpactVfxPreset preset, Optional<ResourceLocation> override) {
        if (override.isPresent()) return resolve(override.get());
        return switch (preset) {
            case HEAVY -> ModSoundEvents.IMPACT_HEAVY.get();
            case SUPER_HEAVY -> ModSoundEvents.IMPACT_SUPER_HEAVY.get();
            case FISSION -> ModSoundEvents.IMPACT_FISSION.get();
            case FUSION -> ModSoundEvents.IMPACT_FUSION.get();
            default -> throw new IllegalArgumentException("Tactical impact in plume renderer");
        };
    }

    public static void configure(Entity entity, StratagemLaunchSpec spec) {
        spec.impactSound().ifPresent(id -> entity.getPersistentData().putString(IMPACT, id.toString()));
        spec.explosionSound().ifPresent(id -> entity.getPersistentData().putString(EXPLOSION, id.toString()));
    }

    public static Optional<ResourceLocation> explosion(Entity entity) {
        if (entity == null || !entity.getPersistentData().contains(EXPLOSION)) return Optional.empty();
        return Optional.ofNullable(ResourceLocation.tryParse(entity.getPersistentData().getString(EXPLOSION)));
    }

    public static void defaultHeavyContact(Entity entity, Position pos) {
        defaultContact(entity, pos, ModSoundEvents.EAGLE_500KG_IMPACT.getId());
    }

    public static void defaultHellbombContact(Entity entity, Position pos) {
        defaultContact(entity, pos, ModSoundEvents.HELLBOMB_IMPACT.getId());
    }

    private static void defaultContact(Entity entity, Position pos, ResourceLocation sound) {
        var data = entity.getPersistentData();
        if (!data.contains(IMPACT) && !data.getBoolean("cbc_stratagems:contact_played")) {
            data.putString(IMPACT, sound.toString());
            contact(entity, pos);
        }
    }

    public static void contact(Entity entity, Position pos) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        var data = entity.getPersistentData();
        if (!data.contains(IMPACT)) return;
        var id = ResourceLocation.tryParse(data.getString(IMPACT));
        data.remove(IMPACT);
        data.putBoolean("cbc_stratagems:contact_played", true);
        if (id == null) return;
        play(entity, pos, id, WorldSoundCurve.IMPACT);
        if (id.equals(ModSoundEvents.EAGLE_500KG_IMPACT.getId())) data.putLong(FUSE_AT, level.getGameTime() + 6);
    }

    public static void fuseTick(Entity entity) {
        var data = entity.getPersistentData();
        if (!data.contains(FUSE_AT) || data.getLong(FUSE_AT) > entity.level().getGameTime()) return;
        data.remove(FUSE_AT);
        play(entity, entity.position(), ModSoundEvents.EAGLE_500KG_FUSE.getId(), WorldSoundCurve.IMPACT);
    }

    public static void play(Entity entity, Position at, ResourceLocation id, WorldSoundCurve profile) {
        if (entity.level() instanceof ServerLevel level)
            new ClientboundStratagemWorldSoundPacket(id, new Vec3(at.x(), at.y(), at.z()), profile, 1).send(level);
    }
}
