package com.aeroseira.cbcstratagems.stratagem;

import java.util.List;

public enum StrikeImpactVfxPreset {
    HEAVY(2, .84f, 11, 34, 32, 0, 176, 96, 35, 6, "heavy", "380mm"),
    SUPER_HEAVY(1, .96f, 20, 68, 68, 18, 200, 96, 52, 10, "super_heavy", "500kg"),
    FISSION(4, 1f, 34, 120, 94, 68, 420, 220, 156, 360, "fission"),
    FUSION(3, 1f, 46, 150, 116, 88, 540, 280, 208, 450, "fusion", "nuke"),
    CLUSTER(5, 1, 14, 16, 8, 0, 16, 0, 0, 2, "cluster"),
    AIRBURST(6, 1, 18, 18, 8, 0, 10, 0, 0, 3, "airburst"),
    RAILCANNON(7, 1, 4, 8, 96, 0, 18, 0, 0, 3, "railcannon");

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

    public boolean tactical() {
        return this == CLUSTER || this == AIRBURST || this == RAILCANNON;
    }

    public boolean nuclear() {
        return this == FISSION || this == FUSION;
    }

    public WorldSoundCurve soundProfile() {
        return switch (this) {
            case HEAVY -> WorldSoundCurve.HEAVY;
            case SUPER_HEAVY -> WorldSoundCurve.SUPER_HEAVY;
            case FISSION, FUSION -> WorldSoundCurve.NUCLEAR;
            case CLUSTER, AIRBURST -> WorldSoundCurve.AIRBURST;
            case RAILCANNON -> WorldSoundCurve.RAIL;
        };
    }

    public int broadcastRadius() {
        return soundProfile().radius;
    }

    public static StrikeImpactVfxPreset fromId(int id) {
        for (var preset : values()) {
            if (preset.id == id) return preset;
        }
        throw new IllegalArgumentException("Unknown impact preset " + id);
    }
}
