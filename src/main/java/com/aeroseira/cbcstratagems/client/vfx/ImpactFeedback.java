package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.FastColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

final class ImpactFeedback {
    // Linear amplitude bounds on the decoded masters. All simultaneous impact voices share the blast peak budget.
    private static final float BLAST_PEAK = .88f, PLASMA_PEAK = .36f;
    private static final List<Blast> blasts = new ArrayList<>();

    private ImpactFeedback() {}

    static void sound(ImpactPlume fx) {
        var sounds = Minecraft.getInstance().getSoundManager();
        float gain = Math.min(1f, fx.intensity/fx.preset.intensity);
        if (fx.age == 0 && fx.preset == StrikeImpactVfxPreset.FUSION) {
            playBlast(sounds, new Blast(ModSoundEvents.IMPACT_FUSION_PLASMA.get(), fx.pos, gain,
                    PLASMA_PEAK, fx.variation.plasmaPitch));
        }
        arrivalSound(fx);
    }

    static void arrivalSound(ImpactPlume fx) {
        // Allow a recently missed crossing to sound once on delivery, while the visual feedback
        // retains its historical phase. A stale packet must not replay an old boom.
        if (!fx.arrivalSoundPlayed && fx.age >= fx.arrivalTick && fx.age - fx.arrivalTick <= 6) {
            fx.arrivalSoundPlayed = true;
            var voice = switch (fx.preset) {
                case HEAVY -> ModSoundEvents.IMPACT_HEAVY;
                case SUPER_HEAVY -> ModSoundEvents.IMPACT_SUPER_HEAVY;
                case FISSION -> ModSoundEvents.IMPACT_FISSION;
                case FUSION -> ModSoundEvents.IMPACT_FUSION;
            };
            float gain = Math.min(1f, fx.intensity / fx.preset.intensity);
            playBlast(Minecraft.getInstance().getSoundManager(),
                    new Blast(voice.get(), fx.pos, gain, BLAST_PEAK, fx.variation.blastPitch));
        }
    }

    private static void playBlast(SoundManager sounds, Blast incoming) {
        blasts.add(incoming);
        blasts.removeIf(sound -> !sound.live(sounds));
        double sum = 0;
        for (var blast : blasts) {
            // Give a fresh front priority over an older tail. Existing voices can only turn down.
            sum += blast.prepareForArrival();
        }
        if (sum > BLAST_PEAK) {
            float scale = Math.nextDown((float) (BLAST_PEAK / sum));
            for (var blast : blasts) blast.reduce(scale);
        }
        // Tick active channels at their new volumes before starting the queued voice.
        sounds.playDelayed(incoming, 0);
    }

    static void clearSound() {
        var sounds = Minecraft.getInstance().getSoundManager();
        for (var blast : blasts) blast.cancel(sounds);
        blasts.clear();
    }

    private static final class Blast extends AbstractTickableSoundInstance {
        private final long queuedAt = StrikeImpactVfx.clock;
        private int ticks = -1; // The engine ticks a delayed voice immediately before its first play.

        private final float gain, peak;

        Blast(SoundEvent event, Vec3 pos, float gain, float peak, float pitch) {
            super(event, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            x = pos.x;
            y = pos.y;
            z = pos.z;
            this.gain = volume = gain;
            this.peak = peak;
            this.pitch = pitch;
        }

        boolean live(SoundManager sounds) {
            // A device reset or master mute can discard a queued sound before its first tick.
            boolean pending = ticks < 0 && StrikeImpactVfx.clock - queuedAt <= 1;
            return !isStopped() && (pending || sounds.isActive(this));
        }

        void cancel(SoundManager sounds) {
            stop();
            sounds.stop(this);
        }

        @Override
        public boolean canPlaySound() {
            return !isStopped();
        }

        @Override
        public void tick() {
            ticks++;
        }

        float prepareForArrival() {
            volume = ticks < 0 ? gain : Math.min(volume, gain / (1 + ticks / 12f));
            return peak * volume;
        }

        void reduce(float scale) {
            volume *= scale;
        }
    }

    static double pulse(StrikeImpactVfxPreset preset, double age) {
        double u = age / preset.glareTicks;
        return 1 - ImpactPlume.smooth(u);
    }

    private static double nuclearFlash(boolean fusion, double age) {
        int endTick = fusion ? 56 : 44;
        double elapsed = Math.clamp(age / endTick, 0, 1);
        double remaining = 1 - elapsed;
        return remaining * remaining / (1 + elapsed);
    }

    private static double nuclearFlashReach(StrikeImpactVfxPreset preset, double distance) {
        int plateauRadius = preset == StrikeImpactVfxPreset.FUSION ? 160 : 128;
        return 1 - ImpactPlume.smooth((distance - plateauRadius) / (preset.broadcastRadius() - plateauRadius));
    }

    static double flashScale() {
        var options = Minecraft.getInstance().options;
        return options.hideLightningFlash().get() ? 0 : options.screenEffectScale().get();
    }

    private static double attenuation(double distance, double scale) {
        double ratio = distance / scale;
        return 1 / (1 + ratio * ratio);
    }

    static void flash(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (StrikeImpactVfx.active.isEmpty() || mc.level == null || flashScale() == 0) return;
        var camera = mc.gameRenderer.getMainCamera();
        var forward = camera.getLookVector();
        double exposure = 0, rush = 0;
        int rushTint = 0xffffff;
        int tint = 0xffebbc;
        boolean nuclearGlare = false;
        for (var fx : StrikeImpactVfx.active) {
            double t = fx.age + event.getPartialTick().getGameTimeDeltaPartialTick(false);
            boolean nuclear = fx.preset.nuclear();
            boolean fusion = fx.preset == StrikeImpactVfxPreset.FUSION;
            double pass = t - fx.arrivalTick;
            if (nuclear && pass >= 0 && pass < 4) {
                double strength = pressureGain(fx, camera.getPosition()) * (1-ImpactPlume.smooth(pass/4));
                if (strength > rush) {
                    rush = strength;
                    rushTint = fusion ? 0xffe8cf : 0xffeed6;
                }
            }
            double pulse = nuclear ? nuclearFlash(fusion, t)
                    : pulse(fx.preset, t);
            if (pulse <= 0) continue;
            var delta = fx.pos.subtract(camera.getPosition());
            double distance = delta.length();
            double facing = distance < .5 ? 1 : (delta.x*forward.x() + delta.y*forward.y() + delta.z*forward.z()) / distance;
            double view = nuclear
                    ? .42 + .58*Math.pow(Math.clamp((facing+.28)/1.28, 0, 1), 1.1)
                    : .13 + .87*Math.pow(Math.clamp((facing+.20)/1.20, 0, 1), 1.3);
            double conventionalPeak = fx.preset == StrikeImpactVfxPreset.SUPER_HEAVY ? .54 : .31;
            double energy = nuclear
                    ? .70 * pulse * Math.min(1, 1.04 * fx.intensity * view) * nuclearFlashReach(fx.preset, distance)
                    : conventionalPeak * pulse * fx.intensity * view * attenuation(distance, fx.preset.ring*2.15);
            if (energy > exposure) {
                exposure = energy;
                nuclearGlare = nuclear;
                tint = nuclear ? FastColor.ARGB32.lerp((float) ImpactPlume.smooth((pulse-.32)/.50),
                        fusion ? 0xffe6d8 : 0xfff8ea, 0xffffff)
                        : fx.preset == StrikeImpactVfxPreset.HEAVY ? 0xffe2b5 : 0xfff2d2;
            }
        }
        int alpha = (int) (255 * Math.min(1, exposure) * flashScale());
        if (rush > 0) pressureEdges(event, rush*flashScale(), rushTint);
        if (alpha > 0) {
            var gui = event.getGuiGraphics();
            // HUD layers have already written depth, including the hotbar items.
            var layer = nuclearGlare ? RenderType.guiOverlay() : RenderType.gui();
            gui.fill(layer, 0, 0, gui.guiWidth(), gui.guiHeight(), (alpha << 24) | tint);
        }
    }

    private static void pressureEdges(RenderGuiEvent.Post event, double gain, int tint) {
        var gui = event.getGuiGraphics();
        int w = gui.guiWidth(), h = gui.guiHeight();
        int cell = Math.max(1, Math.round(h/160f));
        // Nested, block-stepped borders, with slightly deeper banks at the corners.
        for (int band = 3; band >= 1; band--) {
            int alpha = (int)(gain * (band == 1 ? 68 : band == 2 ? 36 : 24));
            if (alpha == 0) continue;
            int color = (alpha << 24) | tint;
            int side = cell * band * 2;
            gui.fill(0, 0, side, h, color);
            gui.fill(w-side, 0, w, h, color);
            for (int strip = 0; strip < 9; strip++) {
                int left = side + (w-2*side)*strip/9, right = side + (w-2*side)*(strip+1)/9;
                int depth = cell * (band + Math.max(0, Math.abs(4-strip)-2)*band);
                gui.fill(left, 0, right, depth, color);
                gui.fill(left, h-depth, right, h, color);
            }
        }
    }

    private static double pressureGain(ImpactPlume fx, Vec3 eye) {
        double distance = fx.pos.distanceTo(eye);
        return fx.intensity * attenuation(distance, fx.shockRange) *
                (1-ImpactPlume.smooth((distance/fx.shockRange-.92)/.08));
    }

    static void fov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        var options = Minecraft.getInstance().options;
        double punch = 0;
        for (var fx : StrikeImpactVfx.active) {
            if (!fx.preset.nuclear()) continue;
            double t = fx.age - fx.arrivalTick + event.getPartialTick();
            if (t < 0 || t >= 10) continue;
            double envelope = (.30 + .70*ImpactPlume.easeOut(t/1.65)) * (1-ImpactPlume.smooth((t-1.65)/8.35));
            punch += (fx.preset == StrikeImpactVfxPreset.FUSION ? 9 : 5.5) * envelope
                    * pressureGain(fx, event.getCamera().getPosition());
        }
        punch = Math.min(10, punch) * options.fovEffectScale().get() * options.screenEffectScale().get();
        if (punch > 0) event.setFOV(event.getFOV() + Math.min(punch, Math.max(0, 170-event.getFOV())));
    }

    static void shake(ViewportEvent.ComputeCameraAngles event) {
        double pitch = 0, yaw = 0, roll = 0, limit = 0;
        for (var fx : StrikeImpactVfx.active) {
            double age = fx.age + event.getPartialTick();
            double t = age - fx.arrivalTick;
            double strength = fx.intensity/fx.preset.intensity *
                    attenuation(fx.pos.distanceTo(event.getCamera().getPosition()), fx.preset.ring*1.6);
            if (fx.preset == StrikeImpactVfxPreset.FUSION && age < 6) {
                pitch += .24*strength*Math.sin(2.3*age)*(1-age/6);
                limit = Math.max(limit,.24);
            }
            int duration = switch (fx.preset) {
                case HEAVY -> 12;
                case SUPER_HEAVY -> 30;
                case FISSION -> 80;
                case FUSION -> 135;
            };
            if (t<0 || t>=duration) continue;
            double u = t/duration;
            double phase = fx.bearing;
            double kick, sway, twist, peak;
            switch (fx.preset) {
                case HEAVY -> {
                    peak = 1.3;
                    kick = Math.exp(-t/3.4)*Math.cos(1.38*t);
                    sway = .09*kick*Math.sin(phase);
                    twist = .025*kick*Math.cos(phase);
                }
                case SUPER_HEAVY -> {
                    peak = 3.25;
                    kick = Math.exp(-t/4.2)*Math.cos(.91*t) + .22*Math.sin(1.64*t)*Math.exp(-t/10);
                    sway = .24*Math.sin(.71*t+phase)*Math.exp(-t/8);
                    twist = .11*Math.sin(.82*t)*Math.exp(-t/7);
                }
                case FISSION -> {
                    peak = 4.0;
                    double quake = .45*(1-Math.exp(-t/5))*Math.exp(-1.1*u);
                    kick = Math.exp(-t/6)*Math.cos(.86*t) + quake*Math.sin(.21*t+phase);
                    sway = quake*.68*Math.sin(.15*t+phase);
                    twist = quake*.30*Math.cos(.18*t);
                }
                case FUSION -> {
                    peak = 5.2;
                    double heave = .55*(1-Math.exp(-t/6))*Math.exp(-.78*u);
                    kick = Math.exp(-t/8)*Math.cos(.64*t) + heave*Math.sin(.135*t+phase);
                    sway = heave*.72*Math.sin(.108*t+phase);
                    twist = heave*.36*Math.cos(.093*t);
                }
                default -> throw new AssertionError(fx.preset);
            }
            double gain = peak*strength*(1-ImpactPlume.smooth((u-.66)/.34));
            pitch += gain*kick;
            yaw += gain*sway;
            roll += gain*twist;
            limit = Math.max(limit, peak);
        }
        // Cap the complete angular displacement, including simultaneous barrage hits.
        double magnitude = Math.sqrt(pitch*pitch+yaw*yaw+roll*roll);
        double scale = Minecraft.getInstance().options.damageTiltStrength().get()
                * Math.min(1,limit/Math.max(1e-8,magnitude));
        event.setPitch(event.getPitch() + (float)(pitch*scale));
        event.setYaw(event.getYaw() + (float)(yaw*scale));
        event.setRoll(event.getRoll() + (float)(roll*scale));
    }
}
