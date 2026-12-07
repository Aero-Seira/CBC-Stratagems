package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import java.util.Comparator;
import java.util.PriorityQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Mono world source. Minecraft sets the OpenAL distance model to NONE independently of relative positioning. */
public class WorldStrikeAudio extends AbstractTickableSoundInstance {
    private record Arrival(long tick, Runnable play) {}
    private static final PriorityQueue<Arrival> pending = new PriorityQueue<>(Comparator.comparingLong(Arrival::tick));
    protected final WorldSoundCurve profile;
    private final Vec3 pos;
    protected float gainScale = 1;

    WorldStrikeAudio(SoundEvent sound, Vec3 pos, WorldSoundCurve profile, float pitch) {
        super(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.pos = pos;
        this.profile = profile;
        this.pitch = pitch;
        x = pos.x;
        y = pos.y;
        z = pos.z;
        relative = false;
        attenuation = Attenuation.NONE;
        refreshGain();
    }

    static double distance(Vec3 pos) {
        return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(pos);
    }

    protected final void refreshGain() {
        volume = gainScale * profile.gain(distance(pos));
    }

    @Override public void tick() { refreshGain(); }

    public static void receive(ClientboundStratagemWorldSoundPacket cue) {
        var mc = Minecraft.getInstance();
        StrikeImpactVfx.bind(mc.level);
        if (mc.level == null) return;
        var event = ProjectileAudio.resolve(cue.sound());
        schedule(cue.pos(), cue.profile(), () -> {
            switch (cue.profile()) {
                case FIRE, INCOMING, IMPACT ->
                        mc.getSoundManager().play(new WorldStrikeAudio(event, cue.pos(), cue.profile(), cue.pitch()));
                default -> ImpactFeedback.blast(event, cue.pos(), cue.profile(), 1, 1, cue.pitch());
            }
        });
    }

    static void schedule(Vec3 pos, WorldSoundCurve profile, Runnable play) {
        double distance = distance(pos);
        if (distance >= profile.radius) return;
        int delay = profile.delay(distance);
        if (delay == 0) play.run();
        else pending.add(new Arrival(Minecraft.getInstance().level.getGameTime() + delay, play));
    }

    static void tickArrivals(long time) {
        while (!pending.isEmpty() && pending.peek().tick <= time) pending.remove().play.run();
    }

    static void clear() { pending.clear(); }
}
