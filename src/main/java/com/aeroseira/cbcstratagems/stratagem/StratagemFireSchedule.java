package com.aeroseira.cbcstratagems.stratagem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 火力计划的唯一调度源：服务端执行、编辑器预览和终端详情都通过这里展开开火时刻，
 * 不允许在其他地方复制展开逻辑。
 */
public final class StratagemFireSchedule {
    private StratagemFireSchedule() {
    }

    public record AudioTicks(int fire, int incoming) {}

    private static final int MIN_FIRE_LEAD_BEFORE_INCOMING = WorldSoundCurve.MAX_FIRE_DELAY + 4;

    public static AudioTicks audioTicks(int start, int launch, int impact, StratagemLaunchSpec spec) {
        int fire = Math.max(start, launch + spec.fireSoundOffsetTicks());
        int incoming = Math.max(start, impact + spec.resolvedIncomingOffsetTicks());
        if (spec.fireSound().isPresent() && spec.incomingSound().isPresent() && spec.fireSoundOffsetTicks() <= 0) {
            fire = Math.max(start, Math.min(fire, incoming - MIN_FIRE_LEAD_BEFORE_INCOMING));
            // A marker cannot emit before deployment, even when a custom incoming offset asks for it.
            incoming = Math.max(incoming, fire + MIN_FIRE_LEAD_BEFORE_INCOMING);
        }
        return new AudioTicks(fire, incoming);
    }

    public record ScheduledShot(StratagemFireEntry entry, int volleyIndex, int fireTick, double exactFireTick, int order, int shotIndex, int shotCount) {
        public double elapsedVolleyTicks() {
            return Math.max(0.0D, exactFireTick - entry.startTicks());
        }
    }

    public static int roundStartTick(StratagemFireEntry entry, int round) {
        return entry.startTicks() + round * entry.repeatIntervalTicks();
    }

    static int dispatchTick(double exactFireTick) {
        return (int) Math.floor(exactFireTick + 1.0e-9);
    }

    public static List<ScheduledShot> schedule(StratagemFirePlan plan) {
        List<ScheduledShot> shots = new ArrayList<>();
        int order = 0;
        for (int volleyIndex = 0; volleyIndex < plan.volleys().size(); volleyIndex++) {
            StratagemFireEntry entry = plan.volleys().get(volleyIndex);
            int repeats = Math.max(1, entry.repeat());
            int shotCount = Math.max(1, entry.shots());
            for (int repeatIndex = 0; repeatIndex < repeats; repeatIndex++) {
                int base = roundStartTick(entry, repeatIndex);
                for (int shotIndex = 0; shotIndex < shotCount; shotIndex++) {
                    double exactFireTick = base + shotIndex * entry.shotIntervalTicks();
                    shots.add(new ScheduledShot(entry, volleyIndex, dispatchTick(exactFireTick), exactFireTick, order++, shotIndex, shotCount));
                }
            }
        }
        shots.sort(Comparator
                .comparingDouble(ScheduledShot::exactFireTick)
                .thenComparingInt(ScheduledShot::order));
        return shots;
    }

    public static int totalShots(StratagemFirePlan plan) {
        int total = 0;
        for (StratagemFireEntry entry : plan.volleys()) {
            total += Math.max(1, entry.repeat()) * Math.max(1, entry.shots());
        }
        return total;
    }

    /**
     * 最后一发的 fireTick + 1；空计划为 0。
     */
    public static int totalDurationTicks(StratagemFirePlan plan) {
        long duration = 0;
        for (StratagemFireEntry entry : plan.volleys()) {
            double last = roundStartTick(entry, Math.max(1, entry.repeat()) - 1)
                    + (Math.max(1, entry.shots()) - 1) * entry.shotIntervalTicks();
            duration = Math.max(duration, (long) dispatchTick(last) + 1);
        }
        return (int) Math.min(duration, Integer.MAX_VALUE);
    }
}
