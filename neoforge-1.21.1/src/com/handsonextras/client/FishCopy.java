package com.handsonextras.client;

/**
 * Our own copy of a fish (any mod's, or vanilla's): it's drawn once into nothing and every corner noted (where, its
 * colour, its texture spot, which texture), then that copy is what goes on the spear. Its own model, its own
 * textures, its own size, but laid out our way: its length across the spear, its height along it, its thickness
 * toward you, its middle on the point. So every fish sits the same, however its mod builds or animates it.
 */
final class FishCopy {
    private FishCopy() { }

    /** One corner: x, y, z, r, g, b, a, u, v, nx, ny, nz. */
    private static final class Part { final Object type; final java.util.List<float[]> v = new java.util.ArrayList<>(); Part(Object t) { type = t; } }
    private static final class Copy { final java.util.List<Part> parts = new java.util.ArrayList<>(); final int[] axis = new int[3]; final float[] sign = {1, 1, 1}; final float[] mid = new float[3]; float halfAlong; }

    private static final java.util.Map<Object, Copy> copies = new java.util.WeakHashMap<>();
    private static final java.util.Set<Object> failed = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** Half the fish's height along the spear (its own units), or -1 before it's been copied. */
    static float halfAlong(Object fish) { Copy c = fish == null ? null : copies.get(fish); return c == null ? -1.0F : c.halfAlong; }

    interface Draw { void draw(com.mojang.blaze3d.vertex.PoseStack ps, Object buffers) throws Exception; }

    /** Draws our copy of the fish (made the first time), laid out our way. False: no copy (draw it as its mod does). */
    static boolean draw(Object fish, Draw original, com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        if (failed.contains(fish)) return false;
        Copy c = copies.get(fish);
        if (c == null) {
            c = make(original);
            if (c == null) { failed.add(fish); return false; }
            copies.put(fish, c);
        }
        try {
            org.joml.Matrix4f m = pose.last().pose();
            for (Part part : c.parts) {
                com.mojang.blaze3d.vertex.VertexConsumer vc = buffers.getBuffer((net.minecraft.client.renderer.RenderType) part.type);
                for (float[] q : part.v) {
                    // laid out our way: its longest side across, the next along the spear, the thinnest toward you, its middle at 0
                    org.joml.Vector3f p = new org.joml.Vector3f((q[c.axis[0]] - c.mid[c.axis[0]]) * c.sign[0], (q[c.axis[1]] - c.mid[c.axis[1]]) * c.sign[1], (q[c.axis[2]] - c.mid[c.axis[2]]) * c.sign[2]);
                    org.joml.Vector3f n = new org.joml.Vector3f(q[9 + c.axis[0]] * c.sign[0], q[9 + c.axis[1]] * c.sign[1], q[9 + c.axis[2]] * c.sign[2]);
                    m.transformPosition(p);
                    m.transformDirection(n);
                    float nl = n.length();
                    if (nl > 1e-6F) { n.x /= nl; n.y /= nl; n.z /= nl; }
                    com.handsonextras.HO.vtx(vc, p.x, p.y, p.z, q[3], q[4], q[5], q[6], q[7], q[8], 655360, light, n.x, n.y, n.z);
                }
            }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); failed.add(fish); copies.remove(fish); return false; }
    }

    // ---------------------------------------------------------------- making the copy
    private static Copy make(Draw original) {
        Copy c = new Copy();
        try {
            Class<?> vcC = Class.forName("com.mojang.blaze3d.vertex.VertexConsumer"), mbC = Class.forName("net.minecraft.client.renderer.MultiBufferSource");
            java.util.Map<Object, Part> byType = new java.util.LinkedHashMap<>();
            java.util.Map<Object, Object> consumers = new java.util.HashMap<>();
            Object mb = java.lang.reflect.Proxy.newProxyInstance(mbC.getClassLoader(), new Class<?>[]{mbC}, (px, m, a) -> {
                if (m.getReturnType() == vcC && a != null && a.length == 1) {
                    Object rt = a[0];
                    Part part = byType.computeIfAbsent(rt, Part::new);
                    return consumers.computeIfAbsent(rt, k -> recorder(vcC, part));
                }
                return dflt(px, m, a, vcC);
            });
            original.draw(new com.mojang.blaze3d.vertex.PoseStack(), mb);
            for (Part p : byType.values()) {
                Rec r = recs.remove(p);
                if (r != null) r.flush();
                if (!p.v.isEmpty() && p.v.size() % 4 == 0) c.parts.add(p);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
        int n = 0;
        for (Part p : c.parts) n += p.v.size();
        if (n < 8) return null;
        layOut(c);
        return c;
    }

    /** Lays the copy out our way: its longest side across (x), the next along the spear (y), the thinnest toward you (z); middle at 0. */
    private static void layOut(Copy c) {
        float[] lo = {1e9F, 1e9F, 1e9F}, hi = {-1e9F, -1e9F, -1e9F};
        for (Part p : c.parts) for (float[] q : p.v) for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], q[i]); hi[i] = Math.max(hi[i], q[i]); }
        float[] ext = {hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]};
        Integer[] ord = {0, 1, 2};
        java.util.Arrays.sort(ord, (a, b) -> Float.compare(ext[b], ext[a]));   // longest first
        // rows of the turn: new x = old axis ord[0], new y = old ord[1], new z = old ord[2] (kept right-handed)
        for (int k = 0; k < 3; k++) { c.axis[k] = ord[k]; c.mid[k] = (lo[k] + hi[k]) / 2.0F; }
        c.halfAlong = ext[ord[1]] / 2.0F;
        // keep it a proper turn (not a mirror): an odd swap of axes flips the thinnest one
        int swaps = 0;
        for (int x = 0; x < 3; x++) for (int y = x + 1; y < 3; y++) if (ord[x] > ord[y]) swaps++;
        c.sign[2] = swaps % 2 == 1 ? -1.0F : 1.0F;
        com.handsonextras.HO.debug(String.format(java.util.Locale.ROOT, "[HOD-SPEAR] fish copied: %.2f x %.2f x %.2f, longest side was axis %d",
                ext[ord[0]], ext[ord[1]], ext[ord[2]], ord[0]));
    }

    // ---------------------------------------------------------------- the recorder: every way a corner can be sent
    private static final java.util.Map<Part, Rec> recs = new java.util.HashMap<>();
    private static final class Rec {
        final Part part; float[] cur;
        Rec(Part p) { part = p; }
        void start(float x, float y, float z) { flush(); cur = new float[]{x, y, z, 1, 1, 1, 1, 0, 0, 0, 1, 0}; stage = 0; }
        int stage;                                                          // 0: has its place, 1: colour, 2: texture spot, 3: normal
        void flush() { if (cur != null) { part.v.add(cur); cur = null; } }
    }
    private static java.lang.reflect.Method mQV, mPM;

    private static Object recorder(Class<?> vcC, Part part) {
        Rec rec = new Rec(part);
        recs.put(part, rec);
        return java.lang.reflect.Proxy.newProxyInstance(vcC.getClassLoader(), new Class<?>[]{vcC}, (px, m, a) -> {
            try { take(rec, m, a); } catch (Throwable ignored) { }
            return dflt(px, m, a, vcC);
        });
    }

    private static boolean num(Object o) { return o instanceof Float || o instanceof Double; }
    private static float f(Object o) { return ((Number) o).floatValue(); }

    private static void take(Rec rec, java.lang.reflect.Method m, Object[] a) throws Exception {
        if (a == null || a.length == 0) { if (m.getName().equals("endVertex") || m.getName().equals("m_5752_")) rec.flush(); return; }
        // a whole baked quad (an item drawn inside the entity)
        Object quad = null, pose = null;
        for (Object o : a) if (o != null) { String n = o.getClass().getName(); if (n.endsWith("BakedQuad")) quad = o; else if (o.getClass().getSimpleName().equals("Pose")) pose = o; }
        if (quad != null) {
            org.joml.Matrix4f mat = matrix(pose);
            if (mQV == null) for (java.lang.reflect.Method q : quad.getClass().getMethods()) if (q.getParameterCount() == 0 && q.getReturnType() == int[].class) { mQV = q; break; }
            int[] v = (int[]) mQV.invoke(quad);
            int st = v.length / 4;
            float cr = 1, cg = 1, cb = 1, ca = 1;                           // (the tint asked for, if any)
            int fl = 0;
            for (Object o : a) if (o instanceof Float && fl < 4) { float x = (Float) o; if (fl == 0) cr = x; else if (fl == 1) cg = x; else if (fl == 2) cb = x; else ca = x; fl++; }
            if (fl < 4) ca = 1;
            for (int i = 0; i < 4; i++) {
                org.joml.Vector3f p = new org.joml.Vector3f(Float.intBitsToFloat(v[i * st]), Float.intBitsToFloat(v[i * st + 1]), Float.intBitsToFloat(v[i * st + 2]));
                if (mat != null) mat.transformPosition(p);
                int col = v[i * st + 3];
                float r = ((col) & 255) / 255.0F, g = ((col >> 8) & 255) / 255.0F, b = ((col >> 16) & 255) / 255.0F;
                rec.start(p.x, p.y, p.z);
                rec.cur[3] = r * cr; rec.cur[4] = g * cg; rec.cur[5] = b * cb; rec.cur[6] = ca;
                rec.cur[7] = Float.intBitsToFloat(v[i * st + 4]); rec.cur[8] = Float.intBitsToFloat(v[i * st + 5]);
                int nn = v[i * st + 7];
                rec.cur[9] = (byte) (nn & 255) / 127.0F; rec.cur[10] = (byte) ((nn >> 8) & 255) / 127.0F; rec.cur[11] = (byte) ((nn >> 16) & 255) / 127.0F;
                rec.flush();
            }
            return;
        }
        org.joml.Matrix4f mat = a[0] instanceof org.joml.Matrix4f mm ? mm : matrix(a[0]);
        int o = mat != null ? 1 : 0;
        int left = a.length - o;
        // the whole corner at once: (x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz) or (x, y, z, colour, u, v, overlay, light, nx, ny, nz)
        if (left == 14 && num(a[o])) {
            rec.start(f(a[o]), f(a[o + 1]), f(a[o + 2])); xf(rec, mat);
            for (int i = 0; i < 4; i++) rec.cur[3 + i] = f(a[o + 3 + i]);
            rec.cur[7] = f(a[o + 7]); rec.cur[8] = f(a[o + 8]);
            rec.cur[9] = f(a[o + 11]); rec.cur[10] = f(a[o + 12]); rec.cur[11] = f(a[o + 13]);
            rec.flush(); return;
        }
        if (left == 11 && num(a[o]) && a[o + 3] instanceof Integer) {
            rec.start(f(a[o]), f(a[o + 1]), f(a[o + 2])); xf(rec, mat);
            int col = (Integer) a[o + 3];
            rec.cur[3] = ((col >> 16) & 255) / 255.0F; rec.cur[4] = ((col >> 8) & 255) / 255.0F; rec.cur[5] = (col & 255) / 255.0F; rec.cur[6] = ((col >>> 24) & 255) / 255.0F;
            rec.cur[7] = f(a[o + 4]); rec.cur[8] = f(a[o + 5]);
            rec.cur[9] = f(a[o + 8]); rec.cur[10] = f(a[o + 9]); rec.cur[11] = f(a[o + 10]);
            rec.flush(); return;
        }
        // a corner piece by piece (chained calls)
        if (left == 3 && num(a[o]) && num(a[o + 1]) && num(a[o + 2])) {
            boolean named = m.getName().toLowerCase(java.util.Locale.ROOT).contains("normal");
            if (rec.cur != null && (named || rec.stage >= 2 && m.getName().startsWith("m_") && !isPos(m) && o == 0)) {
                rec.cur[9] = f(a[0]); rec.cur[10] = f(a[1]); rec.cur[11] = f(a[2]); rec.stage = 3; return;
            }
            rec.start(f(a[o]), f(a[o + 1]), f(a[o + 2])); xf(rec, mat); return;
        }
        if (rec.cur == null) return;
        if (a.length == 4 && a[0] instanceof Integer) { for (int i = 0; i < 4; i++) rec.cur[3 + i] = ((Integer) a[i]) / 255.0F; rec.stage = 1; return; }
        if (a.length == 4 && a[0] instanceof Float) { for (int i = 0; i < 4; i++) rec.cur[3 + i] = (Float) a[i]; rec.stage = 1; return; }
        if (a.length == 1 && a[0] instanceof Integer && m.getName().toLowerCase(java.util.Locale.ROOT).contains("color")) {
            int col = (Integer) a[0];
            rec.cur[3] = ((col >> 16) & 255) / 255.0F; rec.cur[4] = ((col >> 8) & 255) / 255.0F; rec.cur[5] = (col & 255) / 255.0F; rec.cur[6] = ((col >>> 24) & 255) / 255.0F; rec.stage = 1; return;
        }
        if (a.length == 2 && a[0] instanceof Float && a[1] instanceof Float) { rec.cur[7] = (Float) a[0]; rec.cur[8] = (Float) a[1]; rec.stage = 2; }
    }
    private static boolean isPos(java.lang.reflect.Method m) { return m.getParameterTypes()[0] == double.class; }

    private static void xf(Rec rec, org.joml.Matrix4f mat) {
        if (mat == null) return;
        org.joml.Vector3f p = new org.joml.Vector3f(rec.cur[0], rec.cur[1], rec.cur[2]);
        mat.transformPosition(p);
        rec.cur[0] = p.x; rec.cur[1] = p.y; rec.cur[2] = p.z;
    }

    private static org.joml.Matrix4f matrix(Object pose) {
        try {
            if (pose == null || !pose.getClass().getSimpleName().equals("Pose")) return null;
            if (mPM == null) for (java.lang.reflect.Method m : pose.getClass().getMethods()) if (m.getParameterCount() == 0 && m.getReturnType() == org.joml.Matrix4f.class) { mPM = m; break; }
            return mPM == null ? null : (org.joml.Matrix4f) mPM.invoke(pose);
        } catch (Throwable t) { return null; }
    }

    private static Object dflt(Object px, java.lang.reflect.Method m, Object[] a, Class<?> vcC) {
        Class<?> rt = m.getReturnType();
        if (rt == vcC) return px;
        if (m.getName().equals("hashCode")) return System.identityHashCode(px);
        if (m.getName().equals("equals")) return a != null && px == a[0];
        if (m.getName().equals("toString")) return "fish copy";
        if (rt == boolean.class) return false;
        if (rt == int.class) return 0;
        if (rt == float.class) return 0.0F;
        if (rt == double.class) return 0.0;
        if (rt == long.class) return 0L;
        return null;
    }
}
