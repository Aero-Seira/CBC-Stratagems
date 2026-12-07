package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import java.util.Comparator;
import java.util.PriorityQueue;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** A completed marker hands off only the audio scheduled after its final impact. */
@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
final class DelayedStrikeSounds extends SavedData {
    private record Cue(long due, Vec3 pos, ResourceLocation sound, WorldSoundCurve profile) {}
    private static final String KEY = "cbc_stratagems_delayed_sounds";
    private static final Factory<DelayedStrikeSounds> FACTORY = new Factory<>(DelayedStrikeSounds::new, DelayedStrikeSounds::load);
    private final PriorityQueue<Cue> queue = new PriorityQueue<>(Comparator.comparingLong(Cue::due));

    static void enqueue(ServerLevel level, long due, Vec3 at, ResourceLocation id, WorldSoundCurve profile) {
        var data = level.getDataStorage().computeIfAbsent(FACTORY, KEY);
        data.queue.add(new Cue(due, at, id, profile));
        data.setDirty();
    }

    @SubscribeEvent
    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var data = level.getDataStorage().get(FACTORY, KEY);
        if (data == null) return;
        while (!data.queue.isEmpty() && data.queue.peek().due <= level.getGameTime()) {
            var cue = data.queue.remove();
            play(level, cue.pos, cue.sound, cue.profile);
            data.setDirty();
        }
    }

    static void play(ServerLevel level, Vec3 pos, ResourceLocation id, WorldSoundCurve profile) {
        new ClientboundStratagemWorldSoundPacket(id, pos, profile, .94f + level.random.nextFloat() * .12f).send(level);
    }

    private static DelayedStrikeSounds load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new DelayedStrikeSounds();
        for (Tag entry : tag.getList("cues", Tag.TAG_COMPOUND)) {
            var cue = (CompoundTag)entry;
            var pos = new Vec3(cue.getDouble("x"), cue.getDouble("y"), cue.getDouble("z"));
            // Protocol 26 saves identified fire and incoming by their respective vanilla volumes.
            boolean fire = cue.contains("fire") ? cue.getBoolean("fire") : cue.getFloat("volume") == 24F;
            var profile = fire ? WorldSoundCurve.FIRE : WorldSoundCurve.INCOMING;
            ResourceLocation.read(cue.getString("sound")).result().ifPresent(id ->
                    data.queue.add(new Cue(cue.getLong("due"), pos, id, profile)));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var cues = new ListTag();
        for (var cue : queue) {
            var entry = new CompoundTag();
            entry.putLong("due", cue.due);
            entry.putString("sound", cue.sound.toString());
            entry.putBoolean("fire", cue.profile == WorldSoundCurve.FIRE);
            entry.putDouble("x", cue.pos.x);
            entry.putDouble("y", cue.pos.y);
            entry.putDouble("z", cue.pos.z);
            cues.add(entry);
        }
        tag.put("cues", cues);
        return tag;
    }
}
