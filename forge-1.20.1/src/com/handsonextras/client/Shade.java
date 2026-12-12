package com.handsonextras.client;

/**
 * Our own shading for the 3D we draw on the screen (your arms, a bucket in your hand, the sandwich in your fist):
 * each face shaded by how squarely it faces you (the face toward you full, the sides darker), and the game's own
 * lighting kept out of it (each face's normal laid along the game's current light, so it adds nothing). The same on
 * 1.20.1 and 1.21.1, whatever lights each version has set.
 */
final class Shade {
    private Shade() { }
    private static java.lang.reflect.Field fDirs;
    private static float lx = 0.0F, ly = 1.0F, lz = 0.0F;
    private static void readLight() {
        try {
            if (fDirs == null)
                for (java.lang.reflect.Field fl : com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredFields())
                    if (java.lang.reflect.Modifier.isStatic(fl.getModifiers()) && fl.getType() == org.joml.Vector3f[].class) { fl.setAccessible(true); fDirs = fl; break; }
            org.joml.Vector3f[] d = fDirs == null ? null : (org.joml.Vector3f[]) fDirs.get(null);
            if (d != null && d.length > 0 && d[0] != null) {
                float x = d[0].x(), y = d[0].y(), z = d[0].z(), l = (float) Math.sqrt(x * x + y * y + z * z);
                if (l > 1e-4F) { lx = x / l; ly = y / l; lz = z / l; }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** How light a face is: by how squarely it faces you (z toward the screen), 0.62 edge-on .. 1.0 facing you. */
    static float shadeOf(float nx, float ny, float nz) {
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-6F) return 1.0F;
        return 0.62F + 0.38F * Math.abs(nz) / l;
    }
    static net.minecraft.client.renderer.MultiBufferSource wrap(net.minecraft.client.renderer.MultiBufferSource src) {
        readLight();
        return rt -> wrapOne(src.getBuffer(rt));
    }
    static com.mojang.blaze3d.vertex.VertexConsumer wrapOne(com.mojang.blaze3d.vertex.VertexConsumer to) {
        Class<?> vc = com.mojang.blaze3d.vertex.VertexConsumer.class;
        Object[] self = new Object[1];
        float[][] quad = new float[4][]; int[] qn = new int[1];
        self[0] = java.lang.reflect.Proxy.newProxyInstance(vc.getClassLoader(), new Class<?>[]{vc}, (px, m, a) -> {
            Class<?>[] ps = m.getParameterTypes();
            if (a != null && (ps.length == 14 || ps.length == 11) && ps[0] == float.class) readLight();   // (the lights as they are now)
            if (a != null && ps.length == 14 && ps[0] == float.class && ps[3] == float.class && ps[11] == float.class) {
                // (1.20.1) vertex(x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz)
                float s = shadeOf((Float) a[11], (Float) a[12], (Float) a[13]);
                a[3] = (Float) a[3] * s; a[4] = (Float) a[4] * s; a[5] = (Float) a[5] * s;
                a[11] = lx; a[12] = ly; a[13] = lz;
                if (ArmStretch.active()) {                              // (full arms: the upper arm stretched, the hand not)
                    float[] v = new float[14];
                    for (int i = 0; i < 14; i++) v[i] = a[i] instanceof Integer ? (float) (Integer) a[i] : (Float) a[i];
                    quad[qn[0]++] = v;
                    if (qn[0] == 4) {
                        qn[0] = 0;
                        for (float[] o : ArmStretch.face(quad)) {
                            Object[] b = a.clone();
                            for (int i = 0; i < 14; i++) b[i] = (i == 9 || i == 10) ? (Object) (int) o[i] : (Object) o[i];
                            try { m.invoke(to, b); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
                        }
                    }
                    return null;
                }
            } else if (a != null && ps.length == 11 && ps[0] == float.class && ps[3] == int.class && ps[8] == float.class) {
                // (1.21.1) addVertex(x, y, z, argb, u, v, overlay, light, nx, ny, nz)
                float s = shadeOf((Float) a[8], (Float) a[9], (Float) a[10]);
                int c = (Integer) a[3];
                int r = (int) (((c >> 16) & 255) * s), g = (int) (((c >> 8) & 255) * s), b = (int) ((c & 255) * s);
                a[3] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
                a[8] = lx; a[9] = ly; a[10] = lz;
            }
            if (m.getDeclaringClass() == Object.class) {
                if (m.getName().equals("equals")) return px == a[0];
                if (m.getName().equals("hashCode")) return System.identityHashCode(px);
                if (m.getName().equals("toString")) return "HandsOnExtras Shade(" + to + ")";
            }
            Object r;
            try { r = m.invoke(to, a); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
            return r == to ? px : r;
        });
        return (com.mojang.blaze3d.vertex.VertexConsumer) self[0];
    }
}
