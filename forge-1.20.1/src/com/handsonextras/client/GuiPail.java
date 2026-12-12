package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * The bucket drawn a second time, over the screen, together with your (normal, flat) arm and with real depth between
 * the two: so the bucket's edge can be in front of your fingers while you hold it, and your hand in front of the bucket
 * once it rolls over the top, pixel by pixel, with no popping. It sits exactly over the real bucket (same model, same
 * place, same tilt), worked out each frame from where the real bucket is.
 *
 * How: the scene -> screen projection is taken, around the bucket, as a straight-line map (sideways, down the screen,
 * and depth toward you), measured from the real projection a scene pixel either way. Your arm is given the depth of
 * your fingertips; the bucket copy its own.
 */
public final class GuiPail {
    private GuiPail() {}

    // the map around the bucket: gui = J * (scene - c) + o   (J's columns: per scene x, y, z)
    private static final double[][] J = new double[3][3];
    private static double cx, cy, cz, ox, oy, oz, d0, kz;
    private static boolean ready;
    private static double lastKz;
    static final float BASE_Z = 600.0F;                                  // over the rest of the screen

    /** Measure the map around the bucket's middle. False if it can't be measured this frame. */
    static boolean prepare(StationView st, NodeView bucket, float gw, float gh, HandCursorAccess pr) {
        ready = false;
        try {
            Matrix4fc m = bucket.sceneMatrix();
            cx = m.m30(); cy = m.m31(); cz = m.m32();
            double[] cam = cameraScene(st);
            if (cam == null) { why("no camera in scene"); return false; }
            float[] s0 = pr.screen("gpC", (float) cx, (float) cy, (float) cz);
            float[] s1 = pr.screen("gpX", (float) cx + 2, (float) cy, (float) cz);
            float[] s2 = pr.screen("gpY", (float) cx, (float) cy + 2, (float) cz);
            float[] s3 = pr.screen("gpZ", (float) cx, (float) cy, (float) cz + 2);
            if (s0 == null || s1 == null || s2 == null || s3 == null) { why("couldn't put the bucket on the screen"); return false; }
            double dc = depth(cam, cx, cy, cz);
            double[] dd = {(depth(cam, cx + 2, cy, cz) - dc) / 2, (depth(cam, cx, cy + 2, cz) - dc) / 2, (depth(cam, cx, cy, cz + 2) - dc) / 2};
            float[][] s = {s1, s2, s3};
            double px = 0;
            for (int i = 0; i < 3; i++) {
                J[0][i] = (s[i][0] - s0[0]) / 2;
                J[1][i] = (s[i][1] - s0[1]) / 2;
                px += Math.hypot(J[0][i], J[1][i]);
            }
            kz = px / 2.0;                                               // gui units per scene pixel, roughly (two axes on screen)
            if (lastKz > 0 && (kz > lastKz * 1.35 || kz < lastKz / 1.35)) { lastKz = lastKz * 0.8 + kz * 0.2; why("size jumped; frame skipped"); return false; }
            lastKz = kz;
            for (int i = 0; i < 3; i++) J[2][i] = -dd[i] * kz;           // nearer = higher z = in front
            ox = s0[0]; oy = s0[1]; oz = BASE_Z; d0 = dc;
            ready = true;
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            why("error " + t);
            return false;
        }
    }
    private static long whyAt;
    private static void why(String w) {
        if (System.nanoTime() - whyAt > 2_000_000_000L) { whyAt = System.nanoTime(); com.handsonextras.HO.debug("[HOD-BUCKET] bucket copy not drawn: " + w); }
    }

    /** The gui depth (z) of a scene point (for your arm: give it your fingertips). */
    static float zOf(float x, float y, float z) {
        if (!ready) return BASE_Z;
        return (float) (oz + J[2][0] * (x - cx) + J[2][1] * (y - cy) + J[2][2] * (z - cz));
    }

    /** Draw the bucket copy (the bucket model and, if any, its liquid) exactly over the real one. */
    static void drawCopy(GuiGraphics g, StationView st, NodeView bucket, ResourceLocation bucketModel, net.minecraft.world.item.ItemStack full,
                         Vector3f anchor) { drawCopy(g, st, bucket, bucketModel, full, anchor, 1.0F); }

    /**
     * The bucket item drawn quad by quad, the same as the item renderer does, except its liquid surface (the
     * highest upward-facing face inside the walls) is lowered to how full it still is. False if that can't be done
     * (then it's drawn whole, as before).
     */
    private static boolean drawDraining(Minecraft mc, PoseStack ps, MultiBufferSource buf, net.minecraft.world.item.ItemStack stack, int light, float fill) {
        try {
            BakedModel model = mc.m_91291_().m_174264_(stack, mc.f_91073_, null, 0);
            if (model == null) return false;
            net.minecraft.util.RandomSource rnd = net.minecraft.util.RandomSource.m_216327_();
            java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> quads = new java.util.ArrayList<>();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) quads.addAll(model.m_213637_(null, d, rnd));
            quads.addAll(model.m_213637_(null, null, rnd));
            if (quads.isEmpty()) { if (!drainLogged) { drainLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] bucket model gave no faces: drawn full"); } return false; }
            // the rim: the highest point of anything out at the walls; the liquid: the highest face looking up whose
            // middle is well inside the walls, no higher than the rim
            float rimTop = -1e9F;
            int ups = 0;
            for (var q : quads) {
                int[] v = q.m_111303_();
                float mx = 0, mz = 0, my = -1e9F;
                for (int i = 0; i < 4; i++) { mx += Float.intBitsToFloat(v[i * 8]) / 4; mz += Float.intBitsToFloat(v[i * 8 + 2]) / 4; my = Math.max(my, Float.intBitsToFloat(v[i * 8 + 1])); }
                boolean wall = mx < 0.28F || mx > 0.72F || mz < 0.28F || mz > 0.72F;
                if (wall) rimTop = Math.max(rimTop, my);
            }
            net.minecraft.client.renderer.block.model.BakedQuad liquid = null; float liqY = -1e9F, floorY = 1e9F;
            for (var q : quads) {
                if (q.m_111306_() == null || q.m_111306_().ordinal() != 1) continue;   // UP
                ups++;
                int[] v = q.m_111303_();
                float mx = 0, mz = 0, y = 0;
                for (int i = 0; i < 4; i++) { mx += Float.intBitsToFloat(v[i * 8]) / 4; mz += Float.intBitsToFloat(v[i * 8 + 2]) / 4; y += Float.intBitsToFloat(v[i * 8 + 1]) / 4; }
                if (mx < 0.3F || mx > 0.7F || mz < 0.3F || mz > 0.7F) continue;   // not in the middle: rim or wall top
                if (y > rimTop + 0.001F || y < 0.05F) continue;
                if (y > liqY) { liqY = y; liquid = q; }
                floorY = Math.min(floorY, y);
            }
            if (liquid == null) {
                if (!drainLogged) { drainLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] bucket liquid surface not found (" + quads.size() + " faces, " + ups + " facing up, rim at " + rimTop * 16 + " px): drawn full"); }
                return false;
            }
            if (floorY >= liqY - 0.001F) floorY = 1.0F / 16.0F;
            float drop = (liqY - floorY) * (1.0F - Math.max(0.0F, Math.min(1.0F, fill)));
            var vc = buf.m_6299_(Sheets.m_110792_());
            Object colors = itemColors(mc);                              // (found by its type: its name differs by setup)
            var pose = ps.m_85850_();
            for (var q : quads) {
                float r = 1.0F, gg = 1.0F, b = 1.0F;
                if (q.m_111304_() && colors != null && colorOf != null) {
                    int c = (Integer) colorOf.invoke(colors, stack, q.m_111305_());
                    r = ((c >> 16) & 0xFF) / 255.0F; gg = ((c >> 8) & 0xFF) / 255.0F; b = (c & 0xFF) / 255.0F;
                }
                if (q == liquid) {
                    if (fill < 0.04F) continue;                          // all poured out: no surface left
                    ps.m_85836_();
                    ps.m_252880_(0.0F, -drop, 0.0F);
                    vc.m_85987_(ps.m_85850_(), q, r, gg, b, light, 655360);
                    ps.m_85849_();
                } else vc.m_85987_(pose, q, r, gg, b, light, 655360);
            }
            if (!drainOkLogged) { drainOkLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] bucket drains (liquid at " + liqY * 16 + " px, floor " + floorY * 16 + ")"); }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!drainLogged) { drainLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] draining look off: " + t); }
            return false;
        }
    }
    private static boolean drainLogged, drainOkLogged;
    private static java.lang.reflect.Method colorOf; private static boolean colorsTried;
    /** The game's item colours (tints), looked up by type, and its "colour of this stack, tint i" method. */
    private static Object itemColors(Minecraft mc) {
        try {
            for (java.lang.reflect.Method m : mc.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("ItemColors")) {
                    Object ic = m.invoke(mc);
                    if (!colorsTried) {
                        colorsTried = true;
                        for (java.lang.reflect.Method c : ic.getClass().getMethods()) {
                            Class<?>[] pt = c.getParameterTypes();
                            if (pt.length == 2 && pt[1] == int.class && c.getReturnType() == int.class
                                    && pt[0].getSimpleName().equals("ItemStack")) { colorOf = c; break; }
                        }
                    }
                    return ic;
                }
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return null;
    }

    static void drawCopy(GuiGraphics g, StationView st, NodeView bucket, ResourceLocation bucketModel, net.minecraft.world.item.ItemStack full,
                         Vector3f anchor, float fill) {
        if (!ready) return;
        try {
            Minecraft mc = Minecraft.m_91087_();
            Matrix4fc m = bucket.sceneMatrix();
            // scene <- block coords b:  scene = Ml * (16 b - anchor) + Mt
            double[][] Ml = {{m.m00(), m.m10(), m.m20()}, {m.m01(), m.m11(), m.m21()}, {m.m02(), m.m12(), m.m22()}};
            double[][] L = new double[3][3];                             // gui <- b, linear: J * Ml * 16
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
                double v = 0;
                for (int k = 0; k < 3; k++) v += J[i][k] * Ml[k][j];
                L[i][j] = v * 16.0;
            }
            double[] sa = {
                    Ml[0][0] * -anchor.x + Ml[0][1] * -anchor.y + Ml[0][2] * -anchor.z + m.m30() - cx,
                    Ml[1][0] * -anchor.x + Ml[1][1] * -anchor.y + Ml[1][2] * -anchor.z + m.m31() - cy,
                    Ml[2][0] * -anchor.x + Ml[2][1] * -anchor.y + Ml[2][2] * -anchor.z + m.m32() - cz};
            double[] t = {ox, oy, oz};
            for (int i = 0; i < 3; i++) t[i] += J[i][0] * sa[0] + J[i][1] * sa[1] + J[i][2] * sa[2];
            // a touch bigger than the real one, about its middle, so no sliver of the real bucket peeks out round it
            final double GROW = 1.05;
            for (int i = 0; i < 3; i++) {
                double c = t[i] + (L[i][0] + L[i][1] + L[i][2]) * 0.5;          // where the model's middle lands
                for (int j = 0; j < 3; j++) L[i][j] *= GROW;
                t[i] = c - (L[i][0] + L[i][1] + L[i][2]) * 0.5;
            }
            // block models on the screen want a down-the-page flip (like Minecraft's own scale(1, -1, 1) for items in the
            // inventory), which the scene -> screen map already has; if it ever doesn't, mirror the (symmetric) model
            double det = L[0][0] * (L[1][1] * L[2][2] - L[1][2] * L[2][1]) - L[0][1] * (L[1][0] * L[2][2] - L[1][2] * L[2][0])
                    + L[0][2] * (L[1][0] * L[2][1] - L[1][1] * L[2][0]);
            if (!loggedDet) { loggedDet = true; com.handsonextras.HO.debug("[HOD-BUCKET] bucket copy on screen: flip " + (det < 0 ? "ok" : "mirrored") + " depth scale " + kz); }
            if (det > 0) {
                for (int i = 0; i < 3; i++) { t[i] += L[i][0]; L[i][0] = -L[i][0]; }
            }
            Matrix4f mat = new Matrix4f(
                    (float) L[0][0], (float) L[1][0], (float) L[2][0], 0,
                    (float) L[0][1], (float) L[1][1], (float) L[2][1], 0,
                    (float) L[0][2], (float) L[1][2], (float) L[2][2], 0,
                    (float) t[0], (float) t[1], (float) t[2], 1);
            PoseStack ps = g.m_280168_();
            MultiBufferSource buf = g.m_280091_();
            ps.m_85836_();
            ps.m_252931_(mat);
            com.mojang.blaze3d.platform.Lighting.m_84931_();                 // the same light every time it's drawn
            int light = 0xF000F0;
            try { light = net.minecraft.client.renderer.LevelRenderer.m_109541_(mc.f_91073_, st.pos().m_7494_()); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            if (full != null && !full.m_41619_()) {
                // still has some in it: the bucket item itself (its own 3D model, with the liquid in its own colour),
                // its liquid lowered as it drains
                if (fill >= 0.999F || !drawDraining(mc, ps, buf, full, light, fill)) {
                    ps.m_252880_(0.5F, 0.5F, 0.5F);
                    mc.m_91291_().m_269128_(full, net.minecraft.world.item.ItemDisplayContext.NONE, light, 655360, ps, buf, mc.f_91073_, 0);
                }
            } else {
                var mm = mc.m_91304_();
                BakedModel bm = mm.getModel(bucketModel);
                if (bm != null && bm != mm.m_119409_())
                    mc.m_91289_().m_110937_().m_111067_(ps.m_85850_(), buf.m_6299_(Sheets.m_110790_()), null, bm, 1.0F, 1.0F, 1.0F, light, 655360);
            }
            ps.m_85849_();
            g.m_280262_();
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!logged) { logged = true; com.handsonextras.HO.warn("[HOD-BUCKET] bucket copy failed: " + t); t.printStackTrace(); }
        }
    }
    private static boolean logged, loggedDet;

    /** HandCursor's scene -> screen (it keeps its own per-point guesses). */
    interface HandCursorAccess { float[] screen(String key, float x, float y, float z); }

    private static double depth(double[] cam, double x, double y, double z) {
        return (x - cam[0]) * cam[3] + (y - cam[1]) * cam[4] + (z - cam[2]) * cam[5];
    }

    /** The camera's place and looking direction, in the scene: {x, y, z, lx, ly, lz}. */
    private static double[] cameraScene(StationView st) {
        Minecraft mc = Minecraft.m_91087_();
        Camera cam = mc.f_91063_.m_109153_();
        Vec3 cp = cam.m_90583_();
        Vector3f look = cam.m_253058_();
        Vec3 o = st.toWorld(0, 0, 0), ex = st.toWorld(16, 0, 0), ey = st.toWorld(0, 16, 0), ez = st.toWorld(0, 0, 16);
        if (o == null || ex == null || ey == null || ez == null) return null;
        double[][] a = {
                {(ex.f_82479_ - o.f_82479_) / 16, (ey.f_82479_ - o.f_82479_) / 16, (ez.f_82479_ - o.f_82479_) / 16},
                {(ex.f_82480_ - o.f_82480_) / 16, (ey.f_82480_ - o.f_82480_) / 16, (ez.f_82480_ - o.f_82480_) / 16},
                {(ex.f_82481_ - o.f_82481_) / 16, (ey.f_82481_ - o.f_82481_) / 16, (ez.f_82481_ - o.f_82481_) / 16}};
        double[][] inv = inv(a);
        if (inv == null) return null;
        double[] p = mulv(inv, new double[]{cp.f_82479_ - o.f_82479_, cp.f_82480_ - o.f_82480_, cp.f_82481_ - o.f_82481_});
        double[] l = mulv(inv, new double[]{look.x, look.y, look.z});
        double ll = Math.sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2]);
        return new double[]{p[0], p[1], p[2], l[0] / ll, l[1] / ll, l[2] / ll};
    }
    private static double[] mulv(double[][] a, double[] v) {
        return new double[]{a[0][0] * v[0] + a[0][1] * v[1] + a[0][2] * v[2], a[1][0] * v[0] + a[1][1] * v[1] + a[1][2] * v[2], a[2][0] * v[0] + a[2][1] * v[1] + a[2][2] * v[2]};
    }
    private static double[][] inv(double[][] m) {
        double a = m[0][0], b = m[0][1], c = m[0][2], d = m[1][0], e = m[1][1], f = m[1][2], g = m[2][0], h = m[2][1], i = m[2][2];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        if (Math.abs(det) < 1e-12) return null;
        return new double[][]{
                {(e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det},
                {(f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det},
                {(d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det}};
    }
}
