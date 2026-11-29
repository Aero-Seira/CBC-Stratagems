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

    public record ScheduledShot(StratagemFireEntry entry, int fireTick, int order, int shotIndex, int shotCount) {
        public int elapsedVolleyTicks() {
            return Math.max(0, fireTick - entry.startTicks());
        }
    }

    public static int roundStartTick(StratagemFireEntry entry, int round) {
        return entry.startTicks() + round * entry.repeatIntervalTicks();
    }

    public static List<ScheduledShot> schedule(StratagemFirePlan plan) {
        List<ScheduledShot> shots = new ArrayList<>();
        int order = 0;
        for (StratagemFireEntry entry : plan.volleys()) {
            int repeats = Math.max(1, entry.repeat());
            int shotCount = Math.max(1, entry.shots());
            for (int repeatIndex = 0; repeatIndex < repeats; repeatIndex++) {
                int base = roundStartTick(entry, repeatIndex);
                for (int shotIndex = 0; shotIndex < shotCount; shotIndex++) {
                    shots.add(new ScheduledShot(entry, base + shotIndex * entry.shotIntervalTicks(), order++, shotIndex, shotCount));
                }
            }
        }
        shots.sort(Comparator
                .comparingInt(ScheduledShot::fireTick)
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
        int duration = 0;
        for (StratagemFireEntry entry : plan.volleys()) {
            int last = roundStartTick(entry, Math.max(1, entry.repeat()) - 1)
                    + (Math.max(1, entry.shots()) - 1) * entry.shotIntervalTicks();
            duration = Math.max(duration, last + 1);
        }
        return duration;
    }
}
