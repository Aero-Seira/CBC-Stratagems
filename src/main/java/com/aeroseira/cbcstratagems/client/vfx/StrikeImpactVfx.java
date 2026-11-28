package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;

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

    private StrikeImpactVfx() {}

    public static void register(IEventBus bus) {
        bus.addListener(ImpactParticle::register);
        bus.addListener(ImpactGeometry::registerShader);
        bus.addListener((RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((ResourceManagerReloadListener) resources -> bind(null)));
        NeoForge.EVENT_BUS.addListener(StrikeImpactVfx::tick);
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::shake);
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::fov);
        NeoForge.EVENT_BUS.addListener(ImpactFeedback::flash);
        NeoForge.EVENT_BUS.addListener(ImpactGeometry::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> bind(null));
    }

    private static void bind(ClientLevel level) {
        if (world == level) return;
        ImpactGeometry.releaseShockwave();
        ImpactFeedback.clearSound();
        particles.clear();
        density.clear();
        visible.clear();
        active.clear();
        clock = 0;
        world = level;
    }

    static boolean hasParticles() {
        return !particles.isEmpty() || !visible.isEmpty();
    }

    static void track(ImpactParticle particle) {
        particles.add(particle);
    }

    public static void start(ClientboundStratagemImpactFxPacket packet) {
        var mc = Minecraft.getInstance();
        bind(mc.level);
        if (world == null || mc.player == null || packet.intensity() <= 0) return;
        if (active.size() == MAX_INSTANCES) active.removeFirst();
        var plume = new ImpactPlume(packet, mc);
        active.add(plume);
        ImpactFeedback.sound(plume);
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

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        bind(mc.level);
        if (world == null || mc.isPaused()) return;
        if (active.isEmpty() && particles.isEmpty()) return;
        clock++;
        particles.removeIf(p -> {
            p.tick();
            return !p.isAlive();
        });
        if (!active.isEmpty()) tickPlumes(mc);
        density.clear();
        for (var puff : particles) puff.deposit(density);
        for (var puff : particles) puff.sample(density);
    }

    private static void tickPlumes(Minecraft mc) {
        int divisor = switch (mc.options.particles().get()) {
            case ALL -> 1;
            case DECREASED -> 2;
            case MINIMAL -> 4;
        };
        int limit = MAX_PARTICLES / divisor;

        int total = 0;
        var eye = mc.gameRenderer.getMainCamera().getPosition();
        for (int i = 0; i < active.size(); i++) {
            requests[i] = active.get(i).demand(divisor, eye);
            total += requests[i];
        }
        int available = Math.min(total, Math.min(MAX_BIRTHS / divisor, Math.max(0, limit - particles.size())));
        // Proportional apportionment; rotating the first slot shares rounding across a barrage.
        for (int i = 0; i < active.size() && available > 0; i++) {
            int slot = (int) ((clock+i) % active.size());
            int share = (available * requests[slot] + total/2) / total;
            active.get(slot).emit(share);
            total -= requests[slot];
            available -= share;
        }
        active.removeIf(fx -> {
            fx.age++;
            fx.checkArrival(eye);
            ImpactFeedback.sound(fx);
            return fx.age >= fx.duration;
        });
    }
}
