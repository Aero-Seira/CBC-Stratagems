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
    private static final Map<CueSpec, Set<Integer>> pending = new HashMap<>();
    private static final List<UiCue> cues = new ArrayList<>();
    private StratagemNotificationAudio() {}

    public static void markerLeft(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getLevel() == world && event.getEntity() instanceof StratagemMarkerEntity marker)
            CueSpec.removedCue(inbound, marker.getId(), marker.remainingTicks()).ifPresent(cue -> queue(cue, marker.getId()));
    }

    record CueSpec(String soundName, float pitch) {
        private static final CueSpec ARRIVAL = new CueSpec("stratagem_inbound_1");

        CueSpec(String soundName) { this(soundName, 1.0f); }

        CueOwners owners(Set<Integer> markers) {
            var owners = new CueOwners(markers);
            owners.arrived = equals(ARRIVAL);
            return owners;
        }

        static Optional<CueSpec> inboundCue(Integer previousTicks, int currentTicks) {
            if (currentTicks == 0)
                return previousTicks != null && previousTicks > 0 ? Optional.of(ARRIVAL) : Optional.empty();
            if (currentTicks < 1 || currentTicks > 60) return Optional.empty();
            int second = Math.ceilDiv(currentTicks, 20);
            if (previousTicks != null && Math.ceilDiv(previousTicks, 20) == second) return Optional.empty();
            return Optional.of(switch (second) {
                case 3 -> new CueSpec("stratagem_inbound_3");
                case 2 -> new CueSpec("stratagem_inbound_2");
                default -> new CueSpec("stratagem_inbound_2", 1.12f);
            });
        }

        static Optional<CueSpec> removedCue(Map<Integer, Integer> lastTicks, int id, int finalTicks) {
            Integer previous = lastTicks.replace(id, finalTicks);
            return finalTicks == 0 ? inboundCue(previous, finalTicks) : Optional.empty();
        }
    }

    private static void queue(CueSpec cue, int id) {
        pending.computeIfAbsent(cue, ignored -> new HashSet<>()).add(id);
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            cues.forEach(UiCue::release);
            cues.clear();
            pending.clear();
            inbound.clear();
            locks.clear();
            cooldowns = Map.of();
            world = mc.level;
            lastTime = world == null ? 0 : world.getGameTime() - 1;
        }
        if (world == null || mc.player == null || mc.isPaused()) return;
        long now = world.getGameTime();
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
            CueSpec.inboundCue(inbound.get(id), ticks).ifPresent(cue -> queue(cue, id));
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
                pending.put(new CueSpec("stratagem_cooldown_" + second), Set.of());
        }
        if (cooldowns.entrySet().stream().anyMatch(e -> e.getValue() > lastTime && e.getValue() <= now
                && e.getValue().equals(next.get(e.getKey()))))
            pending.put(new CueSpec("stratagem_ready"), Set.of());
        pending.forEach((spec, owners) -> {
            var cue = new UiCue(spec, owners);
            cues.add(cue);
            mc.getSoundManager().play(cue);
        });
        pending.clear();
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
        UiCue(CueSpec spec, Set<Integer> markers) {
            super(ProjectileAudio.resolve(CBCStratagems.id(spec.soundName())), SoundSource.MASTER, SoundInstance.createUnseededRandom());
            owners = spec.owners(markers);
            pitch = spec.pitch();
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
