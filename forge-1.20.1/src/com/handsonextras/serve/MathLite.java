package com.handsonextras.serve;

/** Small float helpers for the bowl scoop. */
public final class MathLite {
    static final float PI = 3.1415927F;

    private MathLite() { }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static float lerp(float t, float a, float b) {
        return a + t * (b - a);
    }

    public static float sin(float a) {
        return (float) Math.sin(a);
    }

    public static float cos(float a) {
        return (float) Math.cos(a);
    }
}
