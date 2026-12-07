package com.aeroseira.cbcstratagems.stratagem;

/** Linear amplitude at listener distance in blocks. The outer 15% fades to silence. */
public enum WorldSoundCurve {
    FIRE(.72, 220, 1.10, 640),
    INCOMING(.58, 95, 1.20, 384),
    IMPACT(.68, 95, 1.20, 320),
    HEAVY(.88, 120, 1.25, 512),
    SUPER_HEAVY(.94, 145, 1.20, 512),
    NUCLEAR(1, 185, 1.15, 640),
    FUSION_PLASMA(.50, 140, 1.20, 448),
    RAIL(.92, 135, 1.20, 448),
    AIRBURST(.85, 115, 1.25, 384),
    BOMBLET(.72, 90, 1.25, 320),
    STRAFE(.62, 85, 1.25, 288);

    public static final double FIRE_SOUND_SPEED = 80;
    public static final int MAX_FIRE_DELAY = 2;
    public final int radius;
    private final double near, knee, exponent;

    WorldSoundCurve(double near, double knee, double exponent, int radius) {
        this.near = near;
        this.knee = knee;
        this.exponent = exponent;
        this.radius = radius;
    }

    public float gain(double distance) {
        if (distance >= radius) return 0;
        double d = Math.max(0, distance);
        double t = Math.max(0, (d / radius - .85) / .15);
        return (float) (near / (1 + Math.pow(d / knee, exponent)) * (1 - t * t * (3 - 2 * t)));
    }

    public int delay(double distance) {
        return switch (this) {
            case INCOMING -> 0;
            case FIRE -> Math.min(MAX_FIRE_DELAY, (int) (distance / FIRE_SOUND_SPEED));
            default -> (int) (distance / StrikeWaveMath.SOUND_SPEED);
        };
    }
}
