package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.BlastArrivalPacket;
import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;

public final class StrikeImpactVfx {
    private static final int MAX_INSTANCES = 12;
    private static final int MAX_PARTICLES = 2400;
    private static final int MAX_BIRTHS = 180;
    static final List<ImpactPlume> active = new ArrayList<>(MAX_INSTANCES);
    private static final List<ImpactParticle> particles = new ArrayList<>(MAX_PARTICLES);
    private static final List<ImpactParticle> visible = new ArrayList<>(MAX_PARTICLES);
    private static final ImpactDensity density = new ImpactDensity();
    private static final Comparator<ImpactParticle> FAR_FIRST =
            Comparator.comparingDouble(ImpactParticle::viewDepth).reversed().thenComparingLong(p -> p.id);
    private static final Comparator<ImpactParticle> BIRTH_ORDER = Comparator.comparingLong(p -> p.id);
    private static final int[] requests = new int[MAX_INSTANCES];
    private static ClientLevel world;
    static long clock;
    private static int birthsThisTick;

    private StrikeImpactVfx() {}

    public static void register(IEventBus bus) {
        bus.addListener(ImpactParticle::register);
        bus.addListener(ImpactGeometry::registerShader);
        bus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener) resources -> bind(null)));
        NeoForge.EVENT_BUS.addListener(StrikeImpactVfx::tick);
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            if (event.getLevel() == world)
                for (var plume : active) plume.ground.forget(event.getChunk().getPos());
        });
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::shake);
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::fov);
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::flash);
        NeoForge.EVENT_BUS.addListener(ImpactGeometry::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> bind(null));
    }

    static void bind(ClientLevel level) {
        if (world == level) return;
        ImpactGeometry.releaseShockwave();
        WorldStrikeAudio.clear();
        ImpactFeedback.clearSound();
        particles.clear();
        density.clear();
        visible.clear();
        active.clear();
        TacticalImpactVfx.clear();
        clock = 0;
        birthsThisTick = 0;
        world = level;
    }

    static boolean hasParticles() {
        return !particles.isEmpty() || !visible.isEmpty();
    }

    static void track(ImpactParticle particle) {
        particles.add(particle);
        birthsThisTick++;
    }

    public static void start(ClientboundStratagemImpactFxPacket packet) {
        var mc = Minecraft.getInstance();
        bind(mc.level);
        if (world == null || mc.player == null || packet.intensity() <= 0) return;
        if (packet.blastId() != 0 && active.stream().anyMatch(p -> p.blastId == packet.blastId())) return;
        var plume = new ImpactPlume(packet, mc);
        if (plume.age >= plume.duration) return;
        if (active.size() == MAX_INSTANCES) active.removeFirst();
        active.add(plume);
        if (plume.preset == StrikeImpactVfxPreset.SUPER_HEAVY && plume.age <= 3) {
            emitEruption(plume, qualityDivisor(mc), mc.gameRenderer.getMainCamera().getPosition());
        }
        ImpactFeedback.sound(plume);
    }

    // Packets can arrive between render frames. Spend the remainder of this tick's normal grant
    // immediately so the first optical flash and the incandescent cloud appear together.
    static void emitEruption(ImpactPlume plume, int divisor, Vec3 eye) {
        int available = Math.min(MAX_BIRTHS / divisor - birthsThisTick, MAX_PARTICLES / divisor - particles.size());
        if (available <= 0) return;
        plume.emit(Math.min(plume.demand(divisor, eye), available));
        plume.eruptionAge = plume.age;
    }

    public static void arrival(BlastArrivalPacket packet) {
        for (var plume : active) {
            if (plume.blastId != packet.blastId()) continue;
            plume.arrivalTick = packet.age();
            ImpactFeedback.arrivalSound(plume);
            return;
        }
    }

    public static void surface(BlastSurfacePacket packet) {
        for (var plume : active) if (plume.blastId == packet.blastId()) plume.ground.accept(packet);
    }

    static void enqueue(ImpactParticle particle, Camera camera, float partial) {
        particle.measureDepth(camera, partial);
        if (particle.viewDepth() > .05) visible.add(particle);
    }

    static boolean collectVisible(Camera camera, Frustum frustum, float partial) {
        for (var p : particles) {
            if (p.isAlive() && frustum.isVisible(p.getRenderBoundingBox(partial))) {
                enqueue(p, camera, partial);
            }
        }
        return !visible.isEmpty();
    }

    static void renderParticles(VertexConsumer out, Camera camera, float partial) {
        visible.sort(FAR_FIRST);
        // Group almost coplanar planes after the exact sort. A pairwise epsilon comparator is
        // non-transitive, and rounding camera-relative depth changes bins as the camera travels.
        for (int first = 0; first < visible.size();) {
            double far = visible.get(first).viewDepth();
            int end = first + 1;
            while (end < visible.size() && far - visible.get(end).viewDepth() < 1.0 / 32) end++;
            if (end > first + 1) visible.subList(first, end).sort(BIRTH_ORDER);
            first = end;
        }
        for (var p : visible) p.draw(out, camera, partial);
        visible.clear();
    }

    private static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ClientLevel)) return;
        var mc = Minecraft.getInstance();
        bind(mc.level);
        if (world == null || mc.isPaused()) return;
        WorldStrikeAudio.tickArrivals(world.getGameTime());
        birthsThisTick = 0;
        if (active.isEmpty() && particles.isEmpty() && !TacticalImpactVfx.hasEffects()) return;
        clock++;
        particles.removeIf(p -> {
            p.tick();
            return !p.isAlive();
        });
        int divisor = qualityDivisor(mc);
        int before = particles.size();
        TacticalImpactVfx.tick(world, divisor, Math.min(MAX_BIRTHS / divisor, MAX_PARTICLES / divisor - before));
        if (!active.isEmpty()) tickPlumes(mc, divisor, MAX_BIRTHS / divisor - (particles.size() - before));
        density.clear();
        for (var puff : particles) puff.deposit(density);
        for (var puff : particles) puff.sample(density);
    }

    private static int qualityDivisor(Minecraft mc) {
        return switch (mc.options.particles().get()) {
            case ALL -> 1;
            case DECREASED -> 2;
            case MINIMAL -> 4;
        };
    }

    private static void tickPlumes(Minecraft mc, int divisor, int birthBudget) {
        int limit = MAX_PARTICLES / divisor;

        int total = 0, groundTotal = 0;
        var eye = mc.gameRenderer.getMainCamera().getPosition();
        for (int i = 0; i < active.size(); i++) {
            var plume = active.get(i);
            requests[i] = plume.age == plume.eruptionAge ? 0 : plume.demand(divisor, eye) - plume.groundRequests;
            groundTotal += plume.groundRequests;
            total += requests[i];
        }
        // Long-lived wakes can fill every live slot before the floor opens. Renew a bounded share
        // of the oldest sprites and rotate grants across plumes before apportioning diffuse births.
        int reserved = Math.min(birthBudget, Math.min(groundTotal, limit / 200));
        int replace = Math.min(reserved, Math.max(0, particles.size() + reserved - limit));
        if (replace > 0) {
            var oldest = particles.subList(0, replace);
            oldest.forEach(ImpactParticle::remove);
            oldest.clear();
        }
        int granted = 0;
        while (granted < reserved) {
            for (int i = 0; i < active.size() && granted < reserved; i++) {
                var plume = active.get((int) ((clock + i) % active.size()));
                if (plume.groundRequests == 0) continue;
                plume.emitGround();
                plume.groundRequests--;
                granted++;
            }
        }
        int available = Math.min(total, Math.min(birthBudget - granted, Math.max(0, limit - particles.size())));
        // Proportional apportionment; rotating the first slot shares rounding across a barrage.
        for (int i = 0; i < active.size() && available > 0; i++) {
            int slot = (int) ((clock + i) % active.size());
            int share = (available * requests[slot] + total/2) / total;
            active.get(slot).emit(share);
            total -= requests[slot];
            available -= share;
        }
        active.removeIf(fx -> {
            int nextAge = fx.emissionTick < 0 ? fx.age + 1 : fx.syncedAge();
            if (nextAge <= fx.age) return false;
            int firstTick = fx.age + 1;
            fx.age = nextAge;
            fx.checkArrival(fx.emissionTick < 0 ? eye : mc.player.getEyePosition(), firstTick);
            ImpactFeedback.sound(fx);
            return fx.age >= fx.duration;
        });
    }
}
