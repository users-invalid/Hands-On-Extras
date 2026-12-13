package com.handsonextras.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The axe in 3D: the axe item's own picture, pixel for pixel, pushed out into a solid (like the held item in first
 * person, and the bread on the board). Stood up straight: the handle runs up local y, its head at the top.
 * Held at the right hand's grip (0, 0). yaw turns it about the handle (the blade going into the screen), pitch tips
 * the head away from you (+, down onto the block) or toward you (-), roll leans it in the screen.
 * Local units: the picture's pixels.
 */
public final class Axe3D {
    private Axe3D() { }

    private static ItemStack forStack = ItemStack.EMPTY;
    private static float[][] px;            // per solid pixel: x0,y0, x1,y1, x2,y2, x3,y3 (its corners, local), u, v, open sides bits
    private static Object sprite;
    private static float headSide = -1.0F, leftY = -6.0F;
    private static java.lang.reflect.Method mU0, mU1, mV0, mV1;
    private static boolean said;
    private static final float T = 0.5F;
    /** While set (not NaN): the blade's buried past this far out from the handle (local x, toward the edge): not drawn. */
    static float bury = Float.NaN;
    private static float gripY;
    private static float[] headInfo;                                     // the blade: {edge (how far out), middle y, top y, bottom y}

    /** The blade of this axe: {edge: how far out from the handle it reaches, its middle (local y), its top, its bottom}; null if no picture. */
    static float[] head(ItemStack axe) {
        if (axe == null || axe.isEmpty() || !build(axe)) return null;
        if (headInfo != null) return headInfo;
        float edge = 0.0F, top = -1e9F, bot = 1e9F;
        for (float[] q : px) {
            float cx = (q[0] + q[4]) * 0.5F * headSide, cy = (q[1] + q[5]) * 0.5F;
            if (cx < 1.2F) continue;                                       // (the handle)
            edge = Math.max(edge, cx); top = Math.max(top, cy); bot = Math.min(bot, cy);
        }
        if (edge <= 0.0F) return null;
        headInfo = new float[]{edge, (top + bot) * 0.5F, top, bot};
        return headInfo;
    }    // half the thickness (one pixel thick, as items are)

    /** The blade's top and bottom (local y, pixel edges) where it crosses x = at (the cut line), or null. */
    static float[] spanAt(float at) {
        if (px == null) return null;
        float top = -1e9F, bot = 1e9F;
        for (float[] q : px) {
            float a0 = Math.min(q[0] * headSide, q[4] * headSide), a1 = Math.max(q[0] * headSide, q[4] * headSide);
            if (a1 < 1.2F || at < a0 - 0.5F || at > a1 + 0.5F) continue;
            top = Math.max(top, Math.max(q[1], q[5])); bot = Math.min(bot, Math.min(q[1], q[5]));
        }
        return top < bot ? null : new float[]{top, bot};
    }

    /** Where your left hand goes on the handle (local y). */
    static float leftGrip() { return leftY; }
    /** Which way the blade sticks out of the handle (local x sign). */
    static float side() { return headSide; }

    private static boolean build(ItemStack st) {
        if (px != null && ItemStack.isSameItemSameComponents(st, forStack)) return true;
        forStack = st.copy(); px = null; headInfo = null;
        try {
            Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
            Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
            java.lang.reflect.Method mi = iv.getDeclaredMethod("icon", ItemStack.class); mi.setAccessible(true);
            java.lang.reflect.Method mw = ic.getDeclaredMethod("width"), mh = ic.getDeclaredMethod("height"),
                    ms = ic.getDeclaredMethod("solid", int.class, int.class), mspr = ic.getDeclaredMethod("sprite");
            mw.setAccessible(true); mh.setAccessible(true); ms.setAccessible(true); mspr.setAccessible(true);
            Object icon = ((java.util.Optional<?>) mi.invoke(null, st)).orElse(null);
            if (icon == null) return false;
            int w = (Integer) mw.invoke(icon), h = (Integer) mh.invoke(icon);
            boolean[] solid = new boolean[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) solid[y * w + x] = (Boolean) ms.invoke(icon, x, y);
            sprite = atlas((ResourceLocation) mspr.invoke(icon));
            Class<?> sc = sprite.getClass();
            mU0 = find(sc, "getU0"); mU1 = find(sc, "getU1"); mV0 = find(sc, "getV0"); mV1 = find(sc, "getV1");

            // the picture runs corner to corner (handle bottom-left, head top-right): turn it 45 degrees to stand it up
            float k = 16.0F / w, c = (float) Math.sqrt(0.5);
            java.util.List<float[]> out = new java.util.ArrayList<>();
            float yMin = 1e9F, yMax = -1e9F, sideSum = 0.0F; int sideN = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                if (!solid[y * w + x]) continue;
                float[] q = new float[11];
                float[][] cn = {{x, y + 1}, {x + 1, y + 1}, {x + 1, y}, {x, y}};
                for (int i = 0; i < 4; i++) {
                    float sx = cn[i][0] * k - 8.0F, sy = 8.0F - cn[i][1] * k;        // (centred, y up)
                    float lx = (sx - sy) * c, ly = (sx + sy) * c;
                    q[i * 2] = lx; q[i * 2 + 1] = ly;
                    yMin = Math.min(yMin, ly); yMax = Math.max(yMax, ly);
                }
                q[8] = (x + 0.5F) / w; q[9] = (y + 0.5F) / h;
                int open = 0;
                if (x == 0 || !solid[y * w + x - 1]) open |= 1;          // left
                if (x == w - 1 || !solid[y * w + x + 1]) open |= 2;      // right
                if (y == 0 || !solid[(y - 1) * w + x]) open |= 4;        // up
                if (y == h - 1 || !solid[(y + 1) * w + x]) open |= 8;    // down
                q[10] = open;
                out.add(q);
                float cy = (q[1] + q[5]) * 0.5F, cx = (q[0] + q[4]) * 0.5F;
                if (cy > 0.0F) { sideSum += cx; sideN++; }
            }
            if (out.isEmpty()) return false;
            headSide = sideN == 0 || sideSum <= 0.0F ? -1.0F : 1.0F;
            float len = yMax - yMin, grip = yMin + len * 0.30F;          // your right hand: a third up the handle
            leftY = (yMin + len * 0.07F) - grip;                         // your left: near its end
            gripY = grip;
            for (float[] q : out) for (int i = 0; i < 4; i++) q[i * 2 + 1] -= grip;
            px = out.toArray(new float[0][]);
            return true;
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!said) { said = true; com.handsonextras.HO.warn("[HOD-CHOP] 3D axe failed: " + e); }
            return false;
        }
    }

    /** Where local point (x, y, z) is on the screen (and its depth, + toward you), held at (gx, gy). */
    static float[] point(float gx, float gy, float S, float yawDeg, float pitchDeg, float rollDeg, float x, float y, float z) {
        double a = Math.toRadians(yawDeg), p = Math.toRadians(pitchDeg), r = Math.toRadians(rollDeg);
        float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
        float x1 = x * ca + z * sa, z1 = -x * sa + z * ca;
        float cp = (float) Math.cos(p), sp = (float) Math.sin(p);
        float y2 = y * cp + z1 * sp, z2 = -y * sp + z1 * cp;              // (+pitch: the top goes away from you)
        float cr = (float) Math.cos(r), sr = (float) Math.sin(r);
        float x3 = x1 * cr - y2 * sr, y3 = x1 * sr + y2 * cr;
        float f = Math.max(0.4F, 1.0F + z2 * 0.018F);                    // perspective: nearer is bigger
        return new float[]{gx + x3 * S * f, gy - y3 * S * f, z2};
    }

    static void draw(GuiGraphics g, ItemStack axe, float gx, float gy, float S, float yaw, float pitch, float roll, float depth) {
        if (axe == null || axe.isEmpty() || !build(axe)) return;
        try {
            if (axe.hasFoil()) {                                                 // enchanted: the game's own item drawing, with its own shine (and Quark's)
                org.joml.Matrix4f m = new org.joml.Matrix4f().translate(gx, gy, depth).scale(S, -S, S * 0.25F)
                        .rotateZ((float) Math.toRadians(roll)).rotateX((float) Math.toRadians(-pitch)).rotateY((float) Math.toRadians(yaw));
                frontLights();                                           // (lit straight from the front and the back: the item's broad faces point at you, so they come out full bright, its edges a little darker, as our own 3D axe)
                boolean ok = vanilla(g.pose(), g.bufferSource(), axe, 0xF000F0, m, true);
                if (ok) { g.flush(); com.mojang.blaze3d.platform.Lighting.setupFor3DItems(); return; }
            }
            com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
            org.joml.Matrix4f pose = ps.last().pose();
            net.minecraft.client.renderer.MultiBufferSource buf = g.bufferSource();
            com.mojang.blaze3d.vertex.VertexConsumer vc = foil(buf, net.minecraft.client.renderer.Sheets.solidBlockSheet(), axe, false);
            com.handsonextras.HO.flatLights();
            float u0 = (Float) mU0.invoke(sprite), u1 = (Float) mU1.invoke(sprite), v0 = (Float) mV0.invoke(sprite), v1 = (Float) mV1.invoke(sprite);
            // which face looks at you (front +z or back -z), for shading
            float[] o = point(0, 0, 1, yaw, pitch, roll, 0, 0, 0), zf = point(0, 0, 1, yaw, pitch, roll, 0, 0, 1);
            boolean frontToYou = zf[2] > o[2];
            org.joml.Vector3f v = new org.joml.Vector3f();
            float[][] cf = new float[4][], cb = new float[4][];
            boolean buried = !Float.isNaN(bury);
            for (float[] q : px) {
                if (buried && (q[0] + q[4]) * 0.5F * headSide > bury) continue;   // (any of it in the log: hidden, the slit covers the edge)   // (in the log)
                float U = u0 + (u1 - u0) * q[8], V = v0 + (v1 - v0) * q[9];
                for (int i = 0; i < 4; i++) {
                    cf[i] = point(gx, gy, S, yaw, pitch, roll, q[i * 2], q[i * 2 + 1], T);
                    cb[i] = point(gx, gy, S, yaw, pitch, roll, q[i * 2], q[i * 2 + 1], -T);
                }
                quad(vc, pose, v, depth, S, cf[0], cf[1], cf[2], cf[3], U, V, frontToYou ? 1.0F : 0.55F);
                quad(vc, pose, v, depth, S, cb[0], cb[1], cb[2], cb[3], U, V, frontToYou ? 0.55F : 1.0F);
                int open = (int) q[10];
                // corners: 0 bottom-left, 1 bottom-right, 2 top-right, 3 top-left (in the picture)
                if ((open & 1) != 0) quad(vc, pose, v, depth, S, cf[0], cf[3], cb[3], cb[0], U, V, 0.72F);
                if ((open & 2) != 0) quad(vc, pose, v, depth, S, cf[1], cf[2], cb[2], cb[1], U, V, 0.80F);
                if ((open & 4) != 0) quad(vc, pose, v, depth, S, cf[3], cf[2], cb[2], cb[3], U, V, 0.92F);
                if ((open & 8) != 0) quad(vc, pose, v, depth, S, cf[0], cf[1], cb[1], cb[0], U, V, 0.62F);
            }
            g.flush();
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!said) { said = true; com.handsonextras.HO.warn("[HOD-CHOP] 3D axe failed: " + e); }
        }
    }

    /**
     * The axe as it's left stuck in a log, out in the world: ps is in the station's scene (its pixels). Its blade's
     * edge goes in at (x, y, z) "deep" pixels down, the edge running front to back (scene z) and the handle coming up
     * out of it toward the front of the block.
     */
    static void drawWorld(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, ItemStack axe,
                          float x, float y, float z, float deep, float scale, int light) {
        drawWorld(ps, buf, axe, x, y, z, deep, scale, light, 40.0F, 0.0F);
    }
    static void drawWorld(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, ItemStack axe,
                          float x, float y, float z, float deep, float scale, int light, float tilt, float rock) {
        if (axe == null || axe.isEmpty() || !build(axe)) return;
        float[] h = head(axe);
        if (h == null) return;
        try {
            float u0 = (Float) mU0.invoke(sprite), u1 = (Float) mU1.invoke(sprite), v0 = (Float) mV0.invoke(sprite), v1 = (Float) mV1.invoke(sprite);
            if (axe.hasFoil()) {                                                 // enchanted: the game's own item drawing, with its own shine (and Quark's)
                net.minecraft.client.renderer.MultiBufferSource vb = vanillaBuf();          // (the game's own buffers: the scene's have no shine)
                if (vanilla(ps, vb != null ? vb : buf, axe, light, placement(h, x, y, z, deep, scale, tilt, rock), false)) { if (vb != null) flushAll(vb); return; }
            }   // enchanted: the game's own item drawing, with its own shine (and Quark's)
            com.mojang.blaze3d.vertex.VertexConsumer vc = foil(buf, net.minecraft.client.renderer.Sheets.solidBlockSheet(), axe, false);
            org.joml.Matrix4f m = placement(h, x, y, z, deep, scale, tilt, rock);
            org.joml.Matrix4f pose = new org.joml.Matrix4f(ps.last().pose()).mul(m);
            org.joml.Vector3f v = new org.joml.Vector3f();
            mirrored = pose.m00() * (pose.m11() * pose.m22() - pose.m12() * pose.m21()) - pose.m01() * (pose.m10() * pose.m22() - pose.m12() * pose.m20()) + pose.m02() * (pose.m10() * pose.m21() - pose.m11() * pose.m20()) < 0.0F;
            org.joml.Vector3f up = ps.last().normal().transform(new org.joml.Vector3f(0.0F, 1.0F, 0.0F)).normalize();   // (lit like the top of a block, the way the world's light falls: was the screen's up, dark as you looked around)
            wn = up;
            for (float[] q : px) {
                float U = u0 + (u1 - u0) * q[8], V = v0 + (v1 - v0) * q[9];
                float[][] f = new float[4][], b = new float[4][];
                for (int i = 0; i < 4; i++) { f[i] = new float[]{q[i * 2], q[i * 2 + 1], T}; b[i] = new float[]{q[i * 2], q[i * 2 + 1], -T}; }
                pcx = (q[0] + q[2] + q[4] + q[6]) * 0.25F; pcy = (q[1] + q[3] + q[5] + q[7]) * 0.25F;
                quadW(vc, pose, v, f[0], f[1], f[2], f[3], U, V, 1.0F, light);
                quadW(vc, pose, v, b[0], b[1], b[2], b[3], U, V, 0.94F, light);
                int open = (int) q[10];
                if ((open & 1) != 0) quadW(vc, pose, v, f[0], f[3], b[3], b[0], U, V, 0.9F, light);
                if ((open & 2) != 0) quadW(vc, pose, v, f[1], f[2], b[2], b[1], U, V, 0.94F, light);
                if ((open & 4) != 0) quadW(vc, pose, v, f[3], f[2], b[2], b[3], U, V, 1.0F, light);
                if ((open & 8) != 0) quadW(vc, pose, v, f[0], f[1], b[1], b[0], U, V, 0.86F, light);
            }
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!said) { said = true; com.handsonextras.HO.warn("[HOD-CHOP] stuck axe in the world failed: " + e); }
        }
    }
    /** Where the axe's local (x, y, z) is in the scene, stuck as drawWorld draws it; or null. */
    static float[] scenePoint(ItemStack axe, float x, float y, float z, float deep, float scale, float tilt, float rock, float lx, float ly, float lz) {
        if (axe == null || !build(axe)) return null;
        float[] h = head(axe);
        if (h == null) return null;
        org.joml.Vector3f v = placement(h, x, y, z, deep, scale, tilt, rock).transformPosition(new org.joml.Vector3f(lx, ly, lz));
        return new float[]{v.x, v.y, v.z};
    }
    private static org.joml.Matrix4f placement(float[] h, float x, float y, float z, float deep, float scale, float tilt, float rock) {
        float a = (float) Math.toRadians(tilt), ca = (float) Math.cos(a), sa = (float) Math.sin(a);
        // local x (toward the blade) -> down into the wood; local y (toward the head) -> along the cut, away from you; local z -> across
        org.joml.Matrix4f m = new org.joml.Matrix4f(
                0.0F, -ca * headSide * scale, -sa * headSide * scale, 0.0F,
                0.0F, -sa * scale, ca * scale, 0.0F,
                scale, 0.0F, 0.0F, 0.0F,
                x, y - deep, z, 1.0F);
        if (rock != 0.0F) {                                              // (rocked side to side round the cut, as it's wrenched)
            float r = (float) Math.toRadians(rock), c = (float) Math.cos(r), sn = (float) Math.sin(r);
            m.mul(new org.joml.Matrix4f(c, 0.0F, -sn, 0.0F, 0.0F, 1.0F, 0.0F, 0.0F, sn, 0.0F, c, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F));
        }
        m.translate(-headSide * h[0], -h[1], 0.0F);                       // (the edge's middle is what goes in there)
        return m;
    }
    private static org.joml.Vector3f wn = new org.joml.Vector3f(0.0F, 1.0F, 0.0F);
    private static float pcx, pcy; private static boolean mirrored;
    private static void quadW(com.mojang.blaze3d.vertex.VertexConsumer vc, org.joml.Matrix4f pose, org.joml.Vector3f v,
                              float[] a, float[] b, float[] c, float[] d, float U, float V, float sh, int light) {
        // one side only, wound to face out of its pixel: the station's own lighting (Diegesis) shades a face by which
        // way it's wound, so the back-wound copy came out black and covered the lit one
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], wx = c[0] - a[0], wy = c[1] - a[1], wz = c[2] - a[2];
        float nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
        float mx = (a[0] + b[0] + c[0] + d[0]) * 0.25F - pcx, my = (a[1] + b[1] + c[1] + d[1]) * 0.25F - pcy, mz = (a[2] + b[2] + c[2] + d[2]) * 0.25F;
        float[][] p = {a, b, c, d};
        for (int pass = 0; pass < 2; pass++) for (int j = 0; j < 4; j++) {   // (both ways round: seen from either side)
            float[] q = p[pass == 0 ? j : 3 - j];
            v.set(q[0], q[1], q[2]); pose.transformPosition(v);
            com.handsonextras.HO.vtx(vc, v.x, v.y, v.z, sh, sh, sh, 1.0F, U, V, 655360, light, wn.x, wn.y, wn.z);
        }
    }

    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer vc, org.joml.Matrix4f pose, org.joml.Vector3f v, float depth, float S,
                             float[] a, float[] b, float[] c, float[] d, float U, float V, float sh) {
        float[][] p = {a, b, c, d};
        for (int pass = 0; pass < 2; pass++)                              // both ways round (the screen flips it)
            for (int j = 0; j < 4; j++) {
                float[] q = p[pass == 0 ? j : 3 - j];
                v.set(q[0], q[1], depth + q[2] * S * 0.25F); pose.transformPosition(v);
                com.handsonextras.HO.vtx(vc, v.x, v.y, v.z, sh, sh, sh, 1.0F, U, V, 655360, 0xF000F0, 0.0F, 1.0F, 0.0F);
            }
    }

    static Object atlas(ResourceLocation id) throws Exception {
        Object mc = Minecraft.getInstance();
        java.lang.reflect.Method m = null;
        for (java.lang.reflect.Method k : mc.getClass().getMethods()) if (k.getName().equals("getTextureAtlas")) { m = k; break; }
        @SuppressWarnings("unchecked")
        java.util.function.Function<ResourceLocation, Object> fn = (java.util.function.Function<ResourceLocation, Object>) m.invoke(mc, com.handsonextras.HO.rl("minecraft", "textures/atlas/blocks.png"));
        return fn.apply(id);
    }
    static java.lang.reflect.Method find(Class<?> c, String name) throws Exception {
        for (Class<?> k = c; k != null; k = k.getSuperclass())
            for (java.lang.reflect.Method m : k.getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == 0) { m.setAccessible(true); return m; }
        throw new NoSuchMethodException(name);
    }

    /** The axe's buffer, with the enchantment glint over it when it's enchanted (the game's own foil buffer, found by its shape). */
    private static java.lang.reflect.Method mFoil; private static boolean foilTried;
    static com.mojang.blaze3d.vertex.VertexConsumer foil(net.minecraft.client.renderer.MultiBufferSource buf, net.minecraft.client.renderer.RenderType rt, ItemStack axe, boolean gui) {
        try {
            boolean shiny = axe != null && axe.hasFoil();
            if (shiny) {
                if (!foilTried) {
                    foilTried = true;
                    java.lang.reflect.Method any = null;
                    for (java.lang.reflect.Method m : net.minecraft.client.renderer.entity.ItemRenderer.class.getMethods()) {
                        Class<?>[] p = m.getParameterTypes();
                        if (!java.lang.reflect.Modifier.isStatic(m.getModifiers()) || p.length != 4 || p[2] != boolean.class || p[3] != boolean.class) continue;
                        if (!net.minecraft.client.renderer.MultiBufferSource.class.isAssignableFrom(p[0]) || !net.minecraft.client.renderer.RenderType.class.isAssignableFrom(p[1])) continue;
                        if (!com.mojang.blaze3d.vertex.VertexConsumer.class.isAssignableFrom(m.getReturnType())) continue;
                        if (m.getName().equals("getFoilBuffer")) { any = m; break; }
                        if (any == null) any = m;
                    }
                    mFoil = any;
                }
                if (mFoil != null) return (com.mojang.blaze3d.vertex.VertexConsumer) mFoil.invoke(null, buf, rt, true, true);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return buf.getBuffer(rt);
    }

    /** An enchanted axe: its shine is drawn over it at once, the axe first and then the shine. Left to wait in the batch, the
     *  two were drawn in whatever order other things (the bag opening, closing) flushed them, and the shine flickered. */
    private static java.lang.reflect.Method mEnd; private static Object glintRt; private static boolean endTried;
    static void flushFoil(net.minecraft.client.renderer.MultiBufferSource buf, ItemStack axe) {
        try {
            if (axe == null || !(axe.hasFoil())) return;
            if (!endTried) {
                endTried = true;
                for (java.lang.reflect.Method m : buf.getClass().getMethods())
                    if (m.getReturnType() == void.class && m.getParameterCount() == 1 && m.getParameterTypes()[0] == net.minecraft.client.renderer.RenderType.class) { mEnd = m; break; }
                for (java.lang.reflect.Method m : net.minecraft.client.renderer.RenderType.class.getMethods()) {
                    if (!java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 0 || !net.minecraft.client.renderer.RenderType.class.isAssignableFrom(m.getReturnType())) continue;
                    Object rt = m.invoke(null);
                    String n = String.valueOf(rt);
                    if (n.contains("[glint:") || n.contains("[glint,") || n.startsWith("RenderType[glint")) { glintRt = rt; break; }
                }
            }
            if (mEnd == null || !mEnd.getDeclaringClass().isInstance(buf)) {
                mEnd = null;
                for (java.lang.reflect.Method m : buf.getClass().getMethods())
                    if (m.getReturnType() == void.class && m.getParameterCount() == 1 && m.getParameterTypes()[0] == net.minecraft.client.renderer.RenderType.class) { mEnd = m; break; }
                if (mEnd == null) return;
            }
            mEnd.invoke(buf, net.minecraft.client.renderer.Sheets.solidBlockSheet());
            if (glintRt != null) mEnd.invoke(buf, glintRt);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static Object vbuf; private static boolean vTried;
    /** The game's own buffers for the world (Minecraft's RenderBuffers' bufferSource), or null. */
    private static net.minecraft.client.renderer.MultiBufferSource vanillaBuf() {
        if (!vTried) {
            vTried = true;
            try {
                Object mc = net.minecraft.client.Minecraft.class.getMethod("getInstance").invoke(null);
                for (java.lang.reflect.Field f : mc.getClass().getDeclaredFields())
                    if (f.getType().getSimpleName().equals("RenderBuffers")) {
                        f.setAccessible(true); Object rb = f.get(mc);
                        for (java.lang.reflect.Method m : rb.getClass().getMethods())
                            if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("BufferSource")) { vbuf = m.invoke(rb); break; }
                        break;
                    }
            } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        }
        return (net.minecraft.client.renderer.MultiBufferSource) vbuf;
    }
    private static Object itemRenderer, ctxNone; private static java.lang.reflect.Method mStatic; private static boolean irTried;
    /** The axe item drawn by the game itself (its model, its shine: vanilla's, or Quark's), placed where our 3D axe would be:
     *  m takes the axe's local units (its picture's pixels, stood up, handle at the grip) to where it goes. */
    private static boolean vanilla(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, ItemStack axe, int light, org.joml.Matrix4f m, boolean gui) {
        try {
            if (!irTried) {
                irTried = true;
                Object mc = net.minecraft.client.Minecraft.getInstance();
                for (java.lang.reflect.Method mm : mc.getClass().getMethods())
                    if (mm.getParameterCount() == 0 && mm.getReturnType().getSimpleName().equals("ItemRenderer")) { itemRenderer = mm.invoke(mc); break; }
                if (itemRenderer != null) for (java.lang.reflect.Method mm : itemRenderer.getClass().getMethods()) {
                    Class<?>[] p = mm.getParameterTypes();
                    if (p.length == 8 && p[0] == ItemStack.class && p[1].isEnum() && p[2] == int.class && p[3] == int.class && p[4] == com.mojang.blaze3d.vertex.PoseStack.class) { mStatic = mm; ctxNone = p[1].getEnumConstants()[0]; break; }
                }
            }
            if (mStatic == null) return false;
            org.joml.Matrix4f local = new org.joml.Matrix4f(m).translate(0.0F, -gripY, 0.0F).rotateZ((float) (Math.PI / 4.0)).scale(16.0F);   // (the picture stood up 45 degrees, 16 pixels across: as build lays it out)
            if ((local.determinant() < 0.0F) != gui) local.scale(1.0F, 1.0F, -1.0F);   // (placed mirror-wise: turned back the right way round, or the model shows its inside; it looks the same from both sides. On the screen it's the other way: the screen itself is flipped, as the game's own scale(16, -16, 16) for items)
            ps.pushPose();
            ps.last().pose().mul(local);
            if (!gui) ps.last().normal().rotate(new org.joml.Quaternionf().setFromUnnormalized(local));   // (its faces lit the way they now face: they were lit as if unturned, too dark)
            try { mStatic.invoke(itemRenderer, axe, ctxNone, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, ps, buf, null, 0); }
            finally { ps.popPose(); }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    private static java.lang.reflect.Method mEnd1; private static java.util.List<Object> itemTypes;
    /** Draws what the axe just put in the game's buffers right away, the axe before its shine (as the game does). */
    private static void flushAll(net.minecraft.client.renderer.MultiBufferSource vb) {
        try {
            if (itemTypes == null) {
                itemTypes = new java.util.ArrayList<>();
                java.util.List<Object> glints = new java.util.ArrayList<>();
                for (java.lang.reflect.Method m : net.minecraft.client.renderer.Sheets.class.getMethods())
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0 && net.minecraft.client.renderer.RenderType.class.isAssignableFrom(m.getReturnType())) itemTypes.add(m.invoke(null));
                for (java.lang.reflect.Method m : net.minecraft.client.renderer.RenderType.class.getMethods())
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0 && net.minecraft.client.renderer.RenderType.class.isAssignableFrom(m.getReturnType())) {
                        Object rt = m.invoke(null);
                        if (String.valueOf(rt).contains("glint")) glints.add(rt);
                    }
                itemTypes.addAll(glints);                                   // (the shine after the axe)
                for (java.lang.reflect.Method m : vb.getClass().getMethods())
                    if (m.getReturnType() == void.class && m.getParameterCount() == 1 && m.getParameterTypes()[0] == net.minecraft.client.renderer.RenderType.class) { mEnd1 = m; break; }
            }
            if (mEnd1 == null) return;
            for (Object rt : itemTypes) mEnd1.invoke(vb, rt);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static java.lang.reflect.Field fLights;
    /** The two shader lights pointed straight at the screen and away from it (the game's own light directions, set in place). */
    private static void frontLights() {
        try {
            if (fLights == null)
                for (java.lang.reflect.Field f : com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredFields())
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getType() == org.joml.Vector3f[].class) { f.setAccessible(true); fLights = f; break; }
            if (fLights == null) return;
            org.joml.Vector3f[] l = (org.joml.Vector3f[]) fLights.get(null);
            if (l == null || l.length < 2) return;
            l[0] = new org.joml.Vector3f(0.0F, 0.0F, 1.0F);
            l[1] = new org.joml.Vector3f(0.0F, 0.0F, -1.0F);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
