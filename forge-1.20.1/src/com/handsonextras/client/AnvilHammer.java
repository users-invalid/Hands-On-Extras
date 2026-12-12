package com.handsonextras.client;

import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Hands On Vanilla's anvil, by hand (as Cinematic Interactions has it): once there's something to make, click the
 * pieces (or the result) and the hammer's in your hand. Lift it and bring it down on the anvil: 1 to 3 good blows and the piece is made (taken as Hands On Vanilla takes it at its last blow).
 * Right-click while holding it to put it back down. The hammer swings with your arm: lifted, its head tips back toward you;
 * brought down, it whips forward onto the piece.
 */
public final class AnvilHammer {
    private AnvilHammer() { }
    private static final java.util.Random R = new java.util.Random();
    private static int state;                       // 0 none, 1 waiting on the anvil, 2 in your hand
    private static int hits, need;
    private static float lastMy = Float.NaN, vy, hitT = 9.0F, pitchS = Float.NaN;
    private static boolean armed;
    private static long lastNs, doneAt;
    private static StationView at;

    private static java.lang.reflect.Method mBeh, mKnock, mTake, mCanTake;
    private static java.lang.reflect.Field fPhase, fStrikeAll;
    private static Object beh(StationView st) {
        try {
            if (mBeh == null) mBeh = st.getClass().getMethod("behavior");
            Object b = mBeh.invoke(st);
            return b != null && b.getClass().getName().endsWith("handson_vanilla.client.AnvilBehavior") ? b : null;
        } catch (Throwable t) { return null; }
    }
    private static float swing;
    private static float solX = Float.NaN, solY = Float.NaN;   // (where your hand is, in the anvil's scene)
    /** The hammer's in your hand (your fist closed on it). */
    /** Off: Hands On Vanilla's anvil works as it does by itself (its own hammer animation). */
    static final boolean ON = true;
    private static final boolean USE_SCENE_HAMMER = true;
    public static boolean held() { return ON && state == 2 && System.nanoTime() - lastNs < 150_000_000L; }
    public static boolean isAnvil(Object st) { return st instanceof StationView sv && beh(sv) != null; }
    private static void reflect(Object b) throws Exception {
        if (mKnock != null) return;
        Class<?> c = b.getClass();
        mKnock = c.getDeclaredMethod("knock", StationView.class); mKnock.setAccessible(true);
        mTake = c.getDeclaredMethod("take", StationView.class); mTake.setAccessible(true);
        mCanTake = c.getDeclaredMethod("canTake", StationView.class, boolean.class); mCanTake.setAccessible(true);
        fPhase = c.getDeclaredField("phase"); fPhase.setAccessible(true);
        fStrikeAll = c.getDeclaredField("strikeAll"); fStrikeAll.setAccessible(true);
    }
    private static boolean idle(Object b) { try { return "IDLE".equals(String.valueOf(fPhase.get(b))); } catch (Throwable t) { return false; } }

    /** (HandCursor, every frame at a station) the hammer. */
    static float[] frame(GuiGraphics g, Minecraft mc, StationView st, float mx, float my) {
        if (!ON) return null;
        Object b = beh(st);
        if (b == null) { state = 0; return null; }                          // (not at the anvil: your hand's free again)
        try {
            reflect(b);
            long now = System.nanoTime();
            float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
            lastNs = now;
            float H = g.m_280206_(), W = g.m_280182_();
            NodeView ham = st.node("hammer").orElse(null);
            if (ham == null) return null;
            if (at != st) { at = st; state = 0; }
            boolean idle = idle(b);
            boolean ready = idle && (Boolean) mCanTake.invoke(b, st, false) && now - doneAt > 400_000_000L;
            if (!ready) {
                if ((state != 0 || now - doneAt < 1_500_000_000L) && idle) { ham.setVisible(false); ham.moveTo(0.0F, 0.0F, 0.0F, 0.0F); ham.rotateTo(0.0F, 0.0F, 0.0F, 0.0F); ham.scaleTo(1.0F, 0.0F); }   // (put back for Hands On Vanilla)
                state = 0;
                return null;
            }
            if (state == 0) {                                            // something to make: ready to forge (as Cinematic Interactions: click the pieces and the hammer's in your hand)
                state = 1; hits = 0; need = 1 + R.nextInt(3); armed = false;
                ham.setVisible(false);
            }
            if (state == 1) {
                ham.setVisible(false);
                ChopBlock.hint(g, mc, W, H, "Click the pieces to forge");
                return null;
            }
            // the big hammer in the scene (Hands On Vanilla's own, in real 3D), swung the way you'd swing it: its handle
            // runs from you toward the piece, it turns about the end you hold; lift your hand and its head rises up and
            // back over you (big, close to you), bring your hand down hard and it comes down onto the piece
            float[] p = HandCursor.screenOfSceneKey(st, "anvStrike", 10.6F, 17.6F, 8.0F);   // (the left piece, where Hands On Vanilla strikes)
            float gy0 = (p == null ? H * 0.55F : p[1]) + H * 0.22F;          // (your hand's height with the head down on the piece: nearer you)
            float r = Math.max(0.0F, Math.min(1.0F, (gy0 - my) / (H * 0.30F)));   // how far you've lifted it
            if (!Float.isNaN(lastMy)) vy += ((my - lastMy) / Math.max(0.001F, dt) - vy) * Math.min(1.0F, dt * 30.0F);
            lastMy = my;
            if (r > 0.45F) armed = true;
            float turn = 105.0F * r;                                         // (raised: up and back over you)
            if (hitT < 0.25F) turn += 12.0F * (float) Math.sin(hitT / 0.25F * Math.PI);   // the bounce off the anvil
            hitT += dt;
            pitchS = Float.isNaN(pitchS) ? turn : pitchS + (turn - pitchS) * Math.min(1.0F, dt * 16.0F);
            float tS = Math.max(0.0F, pitchS);
            swing = tS;
            final float SC = 1.0F, REACH = 5.5F * SC;                        // (Hands On Vanilla's own size; its head 5.5 from the end you hold)
            // in your hand: the end you hold is wherever your hand is (found in the scene, on the plane a little toward you
            // from the piece); lifting your hand raises it and turns its head up and back, bringing it down swings it down
            float pivZ = 8.0F - REACH;
            if (Float.isNaN(solX)) { solX = 10.6F; solY = 19.1F; }
            for (int it = 0; it < 4; it++) {                                 // (a few steps toward your hand each frame: it keeps up, even far down)
                float[] q0 = HandCursor.screenOfSceneKey(st, "anvSolve0", solX, solY, pivZ);
                float[] qx = HandCursor.screenOfSceneKey(st, "anvSolveX", solX + 1.0F, solY, pivZ);
                float[] qy = HandCursor.screenOfSceneKey(st, "anvSolveY", solX, solY + 1.0F, pivZ);
                if (q0 == null || qx == null || qy == null) break;
                float ax = qx[0] - q0[0], ay = qx[1] - q0[1], bx = qy[0] - q0[0], by = qy[1] - q0[1];
                float det = ax * by - ay * bx;
                if (Math.abs(det) < 1e-4F) break;
                float ex = mx - q0[0], ey = my - q0[1];
                solX += (ex * by - ey * bx) / det; solY += (ax * ey - ay * ex) / det;
                solX = Math.max(-20.0F, Math.min(36.0F, solX)); solY = Math.max(-10.0F, Math.min(45.0F, solY));   // (anywhere your hand can go on the screen)
            }
            float pivX = solX, pivY = solY;
            ham.setVisible(true);
            ham.scaleTo(SC, 0.0F);
            ham.moveTo(pivX - 5.1F, pivY - 19.1F, pivZ - 8.0F, 0.0F);
            ham.rotateTo(0.0F, -90.0F, tS, 0.0F);                           // (handle pointing at the piece, then lifted round the end you hold)
            if (armed && my > gy0 - H * 0.02F && vy > H * 0.9F) {          // a blow
                armed = false;
                if (Math.abs(pivX - 10.6F) > 3.0F) { ChopBlock.sfx(st, "entity.player.attack.sweep", 0.4F, 1.5F); hitT = 0.0F; }   // (off the anvil: a miss)
                else {
                hits++; hitT = 0.0F;
                if (hits >= need) {                                           // the last blow: made (taken first, then the knock: the piece rises off the anvil as Hands On Vanilla's does)
                    fStrikeAll.set(b, net.minecraft.client.gui.screens.Screen.m_96638_());
                    mTake.invoke(b, st);
                    try { java.lang.reflect.Field fb = b.getClass().getDeclaredField("blowIndex"), fB = b.getClass().getDeclaredField("BLOWS"); fb.setAccessible(true); fB.setAccessible(true); fb.setInt(b, Math.max(0, fB.getInt(null) - 1)); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
                    mKnock.invoke(b, st);
                    ham.setVisible(false); ham.moveTo(0.0F, 0.0F, 0.0F, 0.0F); ham.rotateTo(0.0F, 0.0F, 0.0F, 0.0F); ham.scaleTo(1.0F, 0.0F);   // (made: the hammer's gone)
                    state = 0; doneAt = now; pitchS = Float.NaN;
                    return null;
                } else { mKnock.invoke(b, st); ChopBlock.sfx(st, "block.anvil.use", 0.35F, 1.2F + R.nextFloat() * 0.2F); }
                }
            }
            ChopBlock.hint(g, mc, W, H, armed ? "Now bring it down!" : "Lift the hammer, then bring it down on the anvil");
            return null;                                                     // (your hand stays free: the hammer follows it)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return null;
    }

    /** (HandCursor onPress) pick the hammer up / put it down. True = the click's used. */
    static boolean click(StationView st, double x, double y, int button) {
        if (!ON) return false;
        if (beh(st) == null || state == 0) return false;
        if (state == 2) {
            if (button == 1) { state = 1; st.node("hammer").ifPresent(h -> { h.setVisible(false); h.moveTo(0.0F, 0.0F, 0.0F, 0.0F); h.rotateTo(0.0F, 0.0F, 0.0F, 0.0F); h.scaleTo(1.0F, 0.0F); }); ChopBlock.sfx(st, "item.armor.equip_iron", 0.4F, 0.8F); }   // (put away: back to placing)
            return true;                                                 // (hammer in hand: your clicks are blows)
        }
        if (button != 0) return false;
        try { var p = net.minecraft.client.Minecraft.m_91087_().f_91074_; if (p != null && !p.f_36096_.m_142621_().m_41619_()) return false; } catch (Throwable ignored) { }   // (holding something: that click puts it on the anvil)
        boolean onPieces = false;                                        // (a left click on the pieces or the result: forge, the hammer in your hand)
        for (String n : new String[]{"result", "left", "right"}) onPieces |= st.node(n).map(NodeView::isHovered).orElse(false);
        if (!onPieces) return false;
        state = 2; armed = false; lastMy = Float.NaN; vy = 0.0F; pitchS = Float.NaN;
        ChopBlock.sfx(st, "item.armor.equip_iron", 0.6F, 1.0F);
        return true;
    }

    /** (AnvilEventMixin) a click on the result: no hammer coming in by itself (pick it up instead). */
    public static boolean resultClick(Object st, Object event) {
        if (!ON) return false;
        try {
            if (!event.getClass().getSimpleName().equals("Click")) return false;
            Object n = event.getClass().getMethod("node").invoke(event);
            if (!"result".equals(n)) return false;
            if (st instanceof StationView sv && state == 1) { state = 2; armed = false; lastMy = Float.NaN; vy = 0.0F; pitchS = Float.NaN; ChopBlock.sfx(sv, "item.armor.equip_iron", 0.6F, 1.0F); }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    // ------------------------------------------------------------------ the hammer in your hand, in 3D
    // (Hands On Vanilla's smithing hammer: a handle 8 long, the head 3 x 5 x 3 near its end; here the handle runs up
    // from your fist (local y), the head's two faces away and toward (local z): pitched forward, a face comes down)
    private static final float[][] BOXES = {
            // x0, y0, z0, x1, y1, z1, and per face u0 v0 u1 v1: north(-z) south(+z) west(-x) east(+x) down(-y) up(+y)
            {-0.5F, -5.0F, -0.5F, 0.5F, 11.0F, 0.5F,  0, 6, 8, 7,  0, 6, 8, 7,  0, 7, 8, 8,  0, 7, 8, 8,  9, 6, 10, 7,  9, 6, 10, 7},
            {-1.5F, 8.0F, -2.5F, 1.5F, 11.0F, 2.5F,  4, 0, 7, 3,  4, 0, 7, 3,  0, 0, 3, 5,  0, 0, 3, 5,  8, 0, 11, 5,  8, 0, 11, 5}};
    private static Object sprite;
    private static java.lang.reflect.Method mU0, mU1, mV0, mV1;
    private static void drawHammer(GuiGraphics g, float gx, float gy, float S, float yaw, float pitch, float roll) {
        try {
            if (sprite == null) {
                sprite = Axe3D.atlas(new net.minecraft.resources.ResourceLocation("handson_vanilla", "block/smithing_hammer"));
                Class<?> c = sprite.getClass();
                mU0 = Axe3D.find(c, "m_118409_"); mU1 = Axe3D.find(c, "m_118410_"); mV0 = Axe3D.find(c, "m_118411_"); mV1 = Axe3D.find(c, "m_118412_");
            }
            float u0 = (Float) mU0.invoke(sprite), u1 = (Float) mU1.invoke(sprite), v0 = (Float) mV0.invoke(sprite), v1 = (Float) mV1.invoke(sprite);
            com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
            org.joml.Matrix4f pose = ps.m_85850_().m_252922_();
            com.mojang.blaze3d.vertex.VertexConsumer vc = g.m_280091_().m_6299_(net.minecraft.client.renderer.Sheets.m_110790_());
            com.mojang.blaze3d.platform.Lighting.m_84930_();
            float depth = 150.0F;
            for (float[] bx : BOXES) {
                float x0 = bx[0], y0 = bx[1], z0 = bx[2], x1 = bx[3], y1 = bx[4], z1 = bx[5];
                float[][][] faces = {
                        {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}},   // north
                        {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}},   // south
                        {{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}},   // west
                        {{x1, y0, z0}, {x1, y0, z1}, {x1, y1, z1}, {x1, y1, z0}},   // east
                        {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}},   // down
                        {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}}};  // up
                float[] shade = {0.8F, 0.8F, 0.65F, 0.65F, 0.5F, 1.0F};
                for (int f = 0; f < 6; f++) {
                    int k = 6 + f * 4;
                    float fu0 = u0 + (u1 - u0) * bx[k] / 16.0F, fu1 = u0 + (u1 - u0) * bx[k + 2] / 16.0F;
                    float fv0 = v0 + (v1 - v0) * bx[k + 1] / 16.0F, fv1 = v0 + (v1 - v0) * bx[k + 3] / 16.0F;
                    boolean along = f < 4 && (y1 - y0) > 3.0F;              // (the handle's long sides: the strip runs along it)
                    float[][] uv = along ? new float[][]{{fu0, fv0}, {fu0, fv1}, {fu1, fv1}, {fu1, fv0}} : new float[][]{{fu0, fv1}, {fu1, fv1}, {fu1, fv0}, {fu0, fv0}};
                    float[][] sc = new float[4][];
                    for (int i = 0; i < 4; i++) sc[i] = Axe3D.point(gx, gy, S, yaw, pitch, roll, faces[f][i][0], faces[f][i][1], faces[f][i][2]);
                    for (int pass = 0; pass < 2; pass++)                    // both ways round (the screen flips it)
                        for (int j = 0; j < 4; j++) {
                            int i = pass == 0 ? j : 3 - j;
                            org.joml.Vector3f v = new org.joml.Vector3f(sc[i][0], sc[i][1], depth + sc[i][2] * S * 0.25F);
                            pose.transformPosition(v);
                            vc.m_5954_(v.x, v.y, v.z, shade[f], shade[f], shade[f], 1.0F, uv[i][0], uv[i][1], 655360, 0xF000F0, 0.0F, 1.0F, 0.0F);
                        }
                }
            }
            g.m_280262_();
            com.mojang.blaze3d.platform.Lighting.m_84931_();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** (a full arm: drawn on the screen) the hammer in the fist at (fx, fy), S = its size (1 block of hammer). */
    static void inHandAt(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, float fx, float fy, float fz, float S) {
        if (USE_SCENE_HAMMER) return;
        try {
            Object model = model();
            if (model == null) return;
            ps.m_85836_();
            drawAt(ps, buf, new org.joml.Vector3f(fx, fy, fz), S * 2.1F / 1.35F, model);
            ps.m_85849_();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static Object model() throws Exception {
        if (mGetModel == null) {
            Class<?> cp = Class.forName("com.pockyl.diegesis.platform.ClientPlatform");
            platform = cp.getField("INSTANCE").get(null);
            mGetModel = cp.getMethod("getModel", net.minecraft.resources.ResourceLocation.class);
        }
        Object model = mGetModel.invoke(platform, new net.minecraft.resources.ResourceLocation("handson_vanilla", "diegesis/smithing_hammer"));
        if (model != null && mQuads == null)
            for (java.lang.reflect.Method m : model.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 3 && java.util.List.class.isAssignableFrom(m.getReturnType()) && p[1].isEnum()) { mQuads = m; dirs = p[1].getEnumConstants(); break; }
            }
        return model;
    }
    private static void drawAt(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, org.joml.Vector3f fist, float S, Object model) throws Exception {
        org.joml.Matrix4f pm = ps.m_85850_().m_252922_();
        // the hammer as in the example, set on the screen (not by the arm's angle, so it never slants or turns):
            // the handle straight up out of your fist, its top leaning a little toward the anvil; the head's flat end
            // facing the anvil (into the screen, slanted down), turned a little so you see its side
            float leanDeg = Float.isNaN(pitchS) ? 15.0F : Math.max(-60.0F, Math.min(70.0F, 15.0F - (40.0F - pitchS) * 0.9F));   // (swung with your arm: lifted, the head tips back toward you; coming down, it whips onto the anvil)
            float lean = (float) Math.toRadians(leanDeg), turn = (float) Math.toRadians(25.0F);
            float cl = (float) Math.cos(lean), sl = (float) Math.sin(lean), ct = (float) Math.cos(turn), st = (float) Math.sin(turn);
            org.joml.Vector3f X = new org.joml.Vector3f(0.0F, -cl, -sl);                       // (screen: x right, y down, z toward you)
            org.joml.Vector3f Y = new org.joml.Vector3f(st, ct * sl, -ct * cl);
            org.joml.Vector3f Z = new org.joml.Vector3f(Y.y * X.z - Y.z * X.y, Y.z * X.x - Y.x * X.z, Y.x * X.y - Y.y * X.x);                          // (y-down screen: the model's y-up flipped)
            float g0 = 1.0F / 16.0F, h = 7.5F / 16.0F;                                         // (the grip on the handle, its middle)
            float tx = fist.x - S * (X.x * g0 + Y.x * h + Z.x * h), ty = fist.y - S * (X.y * g0 + Y.y * h + Z.y * h), tz = fist.z - S * (X.z * g0 + Y.z * h + Z.z * h);
            tz -= S * 0.35F;                                                                   // (behind your hand: your fingers close over the handle)
            pm.set(new org.joml.Matrix4f(X.x * S, X.y * S, X.z * S, 0,   Y.x * S, Y.y * S, Y.z * S, 0,   Z.x * S, Z.y * S, Z.z * S, 0,   tx, ty, tz, 1));
            com.mojang.blaze3d.vertex.VertexConsumer vc = buf.m_6299_(net.minecraft.client.renderer.Sheets.m_110790_());
            org.joml.Matrix4f pose = ps.m_85850_().m_252922_();
            org.joml.Vector3f v = new org.joml.Vector3f();
            for (int di = -1; di < dirs.length; di++) {
                java.util.List<?> qs = (java.util.List<?>) mQuads.invoke(model, null, di < 0 ? null : dirs[di], null);
                if (qs == null) continue;
                for (Object q : qs) {
                    if (mVerts == null)
                        for (java.lang.reflect.Method m : q.getClass().getMethods())
                            if (m.getParameterCount() == 0 && m.getReturnType() == int[].class) { mVerts = m; break; }
                    int[] d = (int[]) mVerts.invoke(q);
                    if (d == null || d.length < 32) continue;
                    float ax = Float.intBitsToFloat(d[8]) - Float.intBitsToFloat(d[0]), ay = Float.intBitsToFloat(d[9]) - Float.intBitsToFloat(d[1]), az = Float.intBitsToFloat(d[10]) - Float.intBitsToFloat(d[2]);
                    float bx = Float.intBitsToFloat(d[16]) - Float.intBitsToFloat(d[0]), by = Float.intBitsToFloat(d[17]) - Float.intBitsToFloat(d[1]), bz = Float.intBitsToFloat(d[18]) - Float.intBitsToFloat(d[2]);
                    float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                    float ab = Math.abs(cx) + Math.abs(cy) + Math.abs(cz) + 1e-6F;
                    float sh = Math.abs(cy) / ab > 0.6F ? (cy > 0 ? 1.0F : 0.55F) : Math.abs(cz) / ab > 0.6F ? 0.8F : 0.65F;
                    for (int i = 0; i < 4; i++) {
                        int o = i * 8;
                        v.set(Float.intBitsToFloat(d[o]), Float.intBitsToFloat(d[o + 1]), Float.intBitsToFloat(d[o + 2]));
                        pose.transformPosition(v);
                        vc.m_5954_(v.x, v.y, v.z, sh, sh, sh, 1.0F, Float.intBitsToFloat(d[o + 4]), Float.intBitsToFloat(d[o + 5]), 655360, 0xF000F0, 0.0F, 1.0F, 0.0F);
                    }
                }
            }
    }

    // ------------------------------------------------------------------ in your own hand
    private static java.lang.reflect.Method mGetModel, mQuads, mVerts;
    private static Object platform;
    private static Object[] dirs = new Object[0];
    /**
     * (HandCursor.arm, right after your arm's drawn, in its model space) Hands On Vanilla's own hammer model, held in
     * your hand the way Minecraft holds a tool in it: to the hand (the arm's pivot, its sway), the held-item turn, the
     * handheld tool's third-person hold, then the hammer laid along the tool's diagonal (handle low in your fist, head
     * up top), tipped round your grip as you swing it.
     */
    static void inHand(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, boolean slim) {
        if (USE_SCENE_HAMMER) return;                                    // (the scene's own big hammer is the one in your hand now)
        try {
            if (mGetModel == null) {
                Class<?> cp = Class.forName("com.pockyl.diegesis.platform.ClientPlatform");
                platform = cp.getField("INSTANCE").get(null);
                mGetModel = cp.getMethod("getModel", net.minecraft.resources.ResourceLocation.class);
            }
            Object model = mGetModel.invoke(platform, new net.minecraft.resources.ResourceLocation("handson_vanilla", "diegesis/smithing_hammer"));
            if (model == null) return;
            if (mQuads == null)
                for (java.lang.reflect.Method m : model.getClass().getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 3 && java.util.List.class.isAssignableFrom(m.getReturnType()) && p[1].isEnum()) { mQuads = m; dirs = p[1].getEnumConstants(); break; }
                }
            ps.m_85836_();
            // the fist: in the arm's own space (as renderRightHand draws it), its pivot, then the hand at the arm's end
            ps.m_252880_(-5.0F / 16.0F, (slim ? 2.5F : 2.0F) / 16.0F, 0.0F);
            ps.m_252880_((slim ? -0.5F : -1.0F) / 16.0F, 8.0F / 16.0F, 0.0F);
            org.joml.Matrix4f pm = ps.m_85850_().m_252922_();
            org.joml.Vector3f fist = pm.transformPosition(new org.joml.Vector3f(0.0F, 0.0F, 0.0F));
            float S = 2.1F * pm.transformDirection(new org.joml.Vector3f(1.0F, 0.0F, 0.0F)).length();   // (1 block of hammer = 16 x 1.35 arm pixels)
            drawAt(ps, buf, fist, S, model);
            ps.m_85849_();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
