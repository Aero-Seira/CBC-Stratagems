package com.aeroseira.cbcstratagems.stratagem;

import java.util.List;

public enum StrikeImpactVfxPreset {
    HEAVY(2, .84f, 11, 34, 32, 0, 210, 125, 35, 12, "heavy", "380mm"),
    SUPER_HEAVY(1, .96f, 16, 56, 48, 15, 290, 145, 72, 22, "super_heavy", "500kg"),
    FISSION(4, 1f, 24, 88, 78, 42, 420, 220, 120, 230, "fission"),
    FUSION(3, 1f, 32, 108, 96, 54, 540, 280, 160, 285, "fusion", "nuke");

    public final int id;
    public final float intensity;
    public final int radius;
    public final int ring;
    public final int height;
    public final int capRadius;
    public final int duration;
    public final int tailTicks;
    public final int fireTicks;
    public final int glareTicks;
    public final List<String> commandNames;

    StrikeImpactVfxPreset(int id, float intensity, int radius, int ring, int height, int capRadius,
            int duration, int tailTicks, int fireTicks, int glareTicks, String... commandNames) {
        this.id = id;
        // Keep the nominal gain identical on either side of the packet's unsigned-byte encoding.
        this.intensity = Math.round(255f * intensity) / 255f;
        this.radius = radius;
        this.ring = ring;
        this.height = height;
        this.capRadius = capRadius;
        this.duration = duration;
        this.tailTicks = tailTicks;
        this.glareTicks = glareTicks;
        this.fireTicks = fireTicks;
        this.commandNames = List.of(commandNames);
    }

    public boolean nuclear() {
        return this == FISSION || this == FUSION;
    }

    public int broadcastRadius() {
        return nuclear() ? 640 : 384;
    }

    public static StrikeImpactVfxPreset fromId(int id) {
        for (var preset : values()) {
            if (preset.id == id) return preset;
        }
        throw new IllegalArgumentException("Unknown impact preset " + id);
    }
}
