package com.handsonextras.client;

/** Draws something "into nothing" and notes where every corner went (to measure a model drawn by its own code). */
final class Capture {
    private Capture() { }

    interface Draw { void draw(com.mojang.blaze3d.vertex.PoseStack ps, Object buffers) throws Exception; }

    /** Every vertex the drawing makes, {x, y, z} (in the drawing's own space: no pose given). */
    static java.util.List<float[]> run(Draw d) {
        java.util.List<float[]> out = new java.util.ArrayList<>();
        try {
            Class<?> vcC = Class.forName("com.mojang.blaze3d.vertex.VertexConsumer"), mbC = Class.forName("net.minecraft.client.renderer.MultiBufferSource");
            java.lang.reflect.InvocationHandler vh = (px, m, a) -> {
                if (a != null && out.size() < 200000) bulk(a, out);         // (a whole baked quad at once: an item drawn inside the entity, as Starcatcher's fish)
                if (a != null && a.length >= 3 && out.size() < 200000) {
                    org.joml.Matrix4f mat = a[0] instanceof org.joml.Matrix4f mm ? mm : poseMatrix(a[0]);   // (a matrix, or a PoseStack.Pose, first)
                    int o = mat != null ? 1 : 0;
                    if (a.length >= o + 3 && a[o] instanceof Number && a[o + 1] instanceof Number && a[o + 2] instanceof Number
                            && (m.getReturnType() == vcC || m.getReturnType() == void.class)) {
                        org.joml.Vector3f v = new org.joml.Vector3f(((Number) a[o]).floatValue(), ((Number) a[o + 1]).floatValue(), ((Number) a[o + 2]).floatValue());
                        if (mat != null) mat.transformPosition(v);
                        out.add(new float[]{v.x, v.y, v.z});
                    }
                }
                return dflt(px, m, a, vcC);
            };
            Object mb = java.lang.reflect.Proxy.newProxyInstance(mbC.getClassLoader(), new Class<?>[]{mbC}, (px, m, a) -> {
                if (m.getReturnType() == vcC) return java.lang.reflect.Proxy.newProxyInstance(vcC.getClassLoader(), new Class<?>[]{vcC}, vh);   // (a new one each time: glint layers combine two buffers, which must differ)
                return dflt(px, m, a, vcC);
            });
            d.draw(new com.mojang.blaze3d.vertex.PoseStack(), mb);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return out;
    }

    private static java.lang.reflect.Method mQV, mPM;
    private static org.joml.Matrix4f poseMatrix(Object pose) {
        try {
            if (pose == null || !pose.getClass().getSimpleName().equals("Pose")) return null;
            if (mPM == null) for (java.lang.reflect.Method m : pose.getClass().getMethods()) if (m.getParameterCount() == 0 && m.getReturnType() == org.joml.Matrix4f.class) { mPM = m; break; }
            return mPM == null ? null : (org.joml.Matrix4f) mPM.invoke(pose);
        } catch (Throwable t) { return null; }
    }
    /** putBulkData(pose, quad, ...): the quad's 4 corners, through the pose. */
    private static void bulk(Object[] a, java.util.List<float[]> out) {
        try {
            Object pose = null, quad = null;
            for (Object o : a) {
                if (o == null) continue;
                String n = o.getClass().getSimpleName();
                if (n.equals("BakedQuad") || o.getClass().getName().endsWith("BakedQuad")) quad = o;
                else if (n.equals("Pose")) pose = o;
            }
            if (quad == null) return;
            if (mQV == null) for (java.lang.reflect.Method m : quad.getClass().getMethods()) if (m.getParameterCount() == 0 && m.getReturnType() == int[].class) { mQV = m; break; }
            org.joml.Matrix4f mat = null;
            if (pose != null) {
                if (mPM == null) for (java.lang.reflect.Method m : pose.getClass().getMethods()) if (m.getParameterCount() == 0 && m.getReturnType() == org.joml.Matrix4f.class) { mPM = m; break; }
                if (mPM != null) mat = (org.joml.Matrix4f) mPM.invoke(pose);
            }
            int[] v = (int[]) mQV.invoke(quad);
            int stride = v.length / 4;
            for (int i = 0; i < 4; i++) {
                org.joml.Vector3f p = new org.joml.Vector3f(Float.intBitsToFloat(v[i * stride]), Float.intBitsToFloat(v[i * stride + 1]), Float.intBitsToFloat(v[i * stride + 2]));
                if (mat != null) mat.transformPosition(p);
                out.add(new float[]{p.x, p.y, p.z});
            }
        } catch (Throwable ignored) { }
    }

    private static Object dflt(Object px, java.lang.reflect.Method m, Object[] a, Class<?> vcC) {
        Class<?> rt = m.getReturnType();
        if (rt == vcC) return px;
        if (m.getName().equals("hashCode")) return System.identityHashCode(px);
        if (m.getName().equals("equals")) return a != null && px == a[0];
        if (m.getName().equals("toString")) return "capture";
        if (rt == boolean.class) return false;
        if (rt == int.class) return 0;
        if (rt == float.class) return 0.0F;
        if (rt == double.class) return 0.0;
        if (rt == long.class) return 0L;
        return null;
    }

    private static java.lang.reflect.Method mOf, mCustom;
    /** The vertices of an item drawn by its own renderer (a 3D spear: Geckolib and the like), in its model's space. */
    static java.util.List<float[]> customItem(Object stack, Object ctx) {
        return run((ps, buf) -> {
            if (mOf == null) {
                for (String cn : new String[]{"net.neoforged.neoforge.client.extensions.common.IClientItemExtensions", "net.minecraftforge.client.extensions.common.IClientItemExtensions"})
                    try {
                        Class<?> c = Class.forName(cn);
                        for (java.lang.reflect.Method m : c.getMethods()) if (m.getName().equals("of") && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(stack)) mOf = m;
                        mCustom = c.getMethod("getCustomRenderer");
                        if (mOf != null) break;
                    } catch (Throwable ignored) { }
            }
            if (mOf == null) return;
            Object ext = mOf.invoke(null, stack);
            Object r = ext == null ? null : mCustom.invoke(ext);
            if (r == null) return;
            for (java.lang.reflect.Method m : r.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 6 && p[0].isInstance(stack) && p[2] == com.mojang.blaze3d.vertex.PoseStack.class && p[4] == int.class && p[5] == int.class && p[1].isInstance(ctx)) {
                    m.invoke(r, stack, ctx, ps, buf, 0xF000F0, 655360);
                    return;
                }
            }
        });
    }
}
