package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientTickEvent;

public final class StratagemNotificationAudio {
    private static ClientLevel world;
    private static long lastTime;
    private static Map<ResourceLocation, Long> cooldowns = Map.of();
    private static final Map<Integer, Integer> inbound = new HashMap<>(), locks = new HashMap<>();
    private static final List<UiCue> cues = new ArrayList<>();
    private StratagemNotificationAudio() {}

    public static void markerLeft(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getLevel() == world && event.getEntity() instanceof StratagemMarkerEntity marker)
            inbound.replace(marker.getId(), marker.remainingTicks());
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            cues.forEach(UiCue::release);
            cues.clear();
            inbound.clear();
            locks.clear();
            cooldowns = Map.of();
            world = mc.level;
            lastTime = world == null ? 0 : world.getGameTime() - 1;
        }
        if (world == null || mc.player == null || mc.isPaused()) return;
        long now = world.getGameTime();
        var pending = new HashMap<String, Set<Integer>>();
        var observed = new HashMap<Integer, Integer>();
        var tracking = new HashSet<Integer>();
        for (var entity : world.entitiesForRendering()) {
            if (!(entity instanceof StratagemMarkerEntity marker)) continue;
            int id = marker.getId();
            if (marker.lockShot() >= 0 && marker.lockStarted() >= 0) {
                tracking.add(id);
                if (marker.lockedEntity() != null && !Objects.equals(locks.put(id, marker.lockShot()), marker.lockShot())
                        && now - marker.lockStarted() <= 4 && marker.lockedEntity().distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) <= 128 * 128)
                    mc.getSoundManager().play(new Lock(marker));
            }
            if (!marker.belongsTo(mc.player.getUUID())) continue;
            int ticks = marker.remainingTicks();
            observed.put(id, ticks);
            int second = (ticks + 19) / 20;
            Integer previous = inbound.get(id);
            if (second > 0 && second <= 3 && (previous == null || (previous + 19) / 20 != second))
                pending.computeIfAbsent("stratagem_inbound_" + second, ignored -> new HashSet<>()).add(id);
        }
        locks.keySet().retainAll(tracking);
        cues.removeIf(cue -> {
            if (cue.owners.aborted(inbound, observed)) cue.release();
            return cue.isStopped() || !mc.getSoundManager().isActive(cue);
        });
        inbound.clear();
        inbound.putAll(observed);
        var next = StratagemClientState.cooldowns();
        for (var entry : next.entrySet()) {
            long end = entry.getValue();
            int second = (int)((end - now + 19) / 20);
            if (end > now && second <= 3 && (!Objects.equals(cooldowns.get(entry.getKey()), end)
                    || (end - lastTime + 19) / 20 != second))
                pending.put("stratagem_cooldown_" + second, Set.of());
        }
        if (cooldowns.entrySet().stream().anyMatch(e -> e.getValue() > lastTime && e.getValue() <= now
                && next.getOrDefault(e.getKey(), 0L) <= now))
            pending.put("stratagem_ready", Set.of());
        pending.forEach((name, owners) -> {
            var cue = new UiCue(name, owners);
            cues.add(cue);
            mc.getSoundManager().play(cue);
        });
        cooldowns = next;
        lastTime = now;
    }

    static final class CueOwners {
        private final Set<Integer> pending;
        private boolean arrived;

        CueOwners(Set<Integer> markers) { pending = new HashSet<>(markers); }

        boolean aborted(Map<Integer, Integer> previous, Map<Integer, Integer> observed) {
            if (arrived || pending.isEmpty()) return false;
            for (var it = pending.iterator(); it.hasNext();) {
                int marker = it.next();
                Integer ticks = observed.get(marker);
                if (ticks != null && ticks > 3) continue;
                if (ticks != null || previous.getOrDefault(marker, Integer.MAX_VALUE) <= 3) arrived = true;
                it.remove();
            }
            return !arrived && pending.isEmpty();
        }
    }

    public static void play(ClientboundStratagemUiSoundPacket cue) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ProjectileAudio.resolve(cue.sound()), 1, cue.volume()));
    }

    private static final class UiCue extends AbstractTickableSoundInstance {
        final CueOwners owners;
        private int fade = -1, age;
        UiCue(String name, Set<Integer> markers) {
            super(ProjectileAudio.resolve(CBCStratagems.id(name)), SoundSource.MASTER, SoundInstance.createUnseededRandom());
            owners = new CueOwners(markers);
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
        }
        void release() { if (fade < 0) fade = 2; }
        @Override public void tick() {
            if (fade > 0) volume = --fade * .5f;
            if (fade == 0 || ++age >= 120) stop();
        }
    }

    private static final class Lock extends AbstractTickableSoundInstance {
        final StratagemMarkerEntity marker;
        final int shot;
        Lock(StratagemMarkerEntity marker) {
            super(ModSoundEvents.RAILCANNON_LOCK.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.marker = marker;
            shot = marker.lockShot();
            tick();
        }
        @Override public void tick() {
            var target = marker.lockedEntity();
            if (marker.isRemoved() || marker.level() != Minecraft.getInstance().level || marker.lockShot() != shot) {
                stop();
                return;
            }
            var at = target == null ? marker.position() : target.getBoundingBox().getCenter();
            x = at.x;
            y = at.y;
            z = at.z;
        }
    }
}
