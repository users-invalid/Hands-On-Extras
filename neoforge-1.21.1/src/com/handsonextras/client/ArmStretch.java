package com.handsonextras.client;

/**
 * Full arms: the arm is drawn at a real arm's size, and only its upper part is stretched back to the shoulder (the
 * hand and forearm keep their size), done to the arm's corners as they're drawn. Each long side of the arm is cut in
 * two where the forearm ends: the near part as it was, the far part (and the shoulder end) pushed back by "extra".
 * A vertex is {x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz} on the screen.
 */
final class ArmStretch {
    private ArmStretch() { }
    private static boolean on;
    private static float tx, ty, dx, dy, split, extra;
    static void set(float tipX, float tipY, float dirX, float dirY, float splitAt, float add) {
        tx = tipX; ty = tipY; dx = dirX; dy = dirY; split = splitAt; extra = add; on = add > 0.01F;
    }
    static void off() { on = false; }
    static boolean active() { return on; }

    private static float t(float[] v) { return (v[0] - tx) * dx + (v[1] - ty) * dy; }
    private static float[] lerp(float[] a, float[] b, float k) {
        float[] r = a.clone();
        for (int i = 0; i < 3; i++) r[i] = a[i] + (b[i] - a[i]) * k;
        r[7] = a[7] + (b[7] - a[7]) * k; r[8] = a[8] + (b[8] - a[8]) * k;   // (the picture cut at the same place)
        return r;
    }
    private static float[] push(float[] v) { float[] r = v.clone(); r[0] += dx * extra; r[1] += dy * extra; return r; }

    /** One face (4 corners) in, one or two faces out. */
    static java.util.List<float[]> face(float[][] q) {
        java.util.List<float[]> out = new java.util.ArrayList<>(8);
        float[] tt = new float[4]; boolean anyNear = false, anyFar = false;
        for (int i = 0; i < 4; i++) { tt[i] = t(q[i]); if (tt[i] > split) anyFar = true; else anyNear = true; }
        if (!anyFar) { for (float[] v : q) out.add(v); return out; }            // (the hand's end: as it is)
        if (!anyNear) { for (float[] v : q) out.add(push(v)); return out; }     // (the shoulder's end: pushed back)
        float[][] mid = new float[4][];
        for (int i = 0; i < 4; i++) {
            int j = -1;                                                          // its neighbour on the other side of the cut
            int a = (i + 1) & 3, b = (i + 3) & 3;
            boolean far = tt[i] > split;
            if ((tt[a] > split) != far) j = a; else if ((tt[b] > split) != far) j = b;
            if (j < 0) { mid[i] = q[i]; continue; }
            float k = Math.abs(tt[j] - tt[i]) < 1e-5F ? 0.0F : (split - tt[i]) / (tt[j] - tt[i]);
            mid[i] = lerp(q[i], q[j], Math.max(0.0F, Math.min(1.0F, k)));
        }
        for (int i = 0; i < 4; i++) out.add(tt[i] > split ? mid[i] : q[i]);           // the near part, as it was
        for (int i = 0; i < 4; i++) out.add(tt[i] > split ? push(q[i]) : mid[i]);     // the far part, stretched back
        return out;
    }
}
