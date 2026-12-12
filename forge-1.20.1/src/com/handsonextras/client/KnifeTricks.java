package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;
import java.lang.reflect.Field;
import java.util.Random;

/**
 * The knife at the cutting board, held properly in your hand: the board's own floating knife (and its see-through hint)
 * is hidden, and we draw the knife in your fist instead, handle in your grip and blade out in front.
 *  - Every cut: your hand chops down with it and bounces back up.
 *  - Bring it over the food: a quick twirl in your fingers.
 *  - R: a trick (a toss, end over end, and the catch; or a spin on your fingertip).
 * (KnifeTrickMixin calls after() each frame the board places its knife; HandCursor calls drawHeld() before the arm.)
 */
public final class KnifeTricks {
    private KnifeTricks() { }

    private static final Random R = new Random();
    private static final int NONE = 0, TWIRL = 1, TOSS = 2, SPIN = 3, FLOURISH = 4, RAINBOW = 5;
    private static final float TWIRL_T = 0.7F, TOSS_T = 1.45F, TOSS_REL = 0.30F, TOSS_AIR = 1.02F, SPIN_T = 1.2F, CHOP_T = 0.46F;
    private static final float FLOURISH_T = 0.95F, RAIN_T = 1.7F, RAIN_REL = 0.26F, RAIN_AIR = 1.28F;
    private static final int[] PRESS_TRICKS = { TOSS, SPIN, FLOURISH, RAINBOW };

    private static int trick = NONE;
    /** This throw's going wrong: the knife isn't caught, it clatters onto the board and you pick it back up. */
    private static boolean fumble;
    private static final float FUMBLE_FALL = 0.16F, FUMBLE_REST = 0.62F, FUMBLE_PICK = 0.34F;   // (after the missed catch)
    private static float t, chopT = 99.0F;
    private static long lastNs, hiddenSinceNs, seenNs;
    private static boolean wasVisible, rWas, caught, sounded, wasChopping;
    private static StationView st;
    private static Field fChop;

    /** (KnifeTrickMixin, after BoardBehavior.moveKnife) */
    public static void after(Object board, StationView s) {
        st = s;
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now; seenNs = now;
        NodeView knife = s.node("knife").orElse(null);
        if (knife == null) return;
        boolean shown = knife.isVisible();
        knife.setVisible(false);                                        // ours is in your hand; no floating knife, no hint
        holding = holdingKnife();
        boolean visible = shown && holding;
        if (holding) {                                                  // and not the "about to set it down" look either
            try { s.setCarriedHidden(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            s.node("lift").ifPresent(n -> n.setVisible(false));
            for (int i = 0; i < 9; i++) s.node("lift_" + i).ifPresent(n -> n.setVisible(false));
            cutLine(board, s, shown);
        }

        boolean r = false;
        try {
            Minecraft mc = Minecraft.m_91087_();
            r = mc.f_91080_ != null && Keys.down(Keys.TRICK);
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        boolean pressed = r && !rWas;
        rWas = r;

        // a cut just happened (the board's chop started): your hand chops with it
        boolean chopping = false;
        try {
            if (fChop == null) { fChop = board.getClass().getDeclaredField("chopAge"); fChop.setAccessible(true); }
            chopping = !Float.isNaN(fChop.getFloat(board));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (holding && shown && trick == NONE && !chopping) swipe(board, s, now);   // a quick drag across a line cuts it
        if (chopping && !wasChopping && trick == NONE) { if (quietChop) quietChop = false; else chopT = 0.0F; }
        wasChopping = chopping;
        chopT += dt;

        if (pressed && holding && trick == NONE && sharpT < 0.0F && !secret()) {                 // (anywhere at the board)
            start(PRESS_TRICKS[R.nextInt(PRESS_TRICKS.length)]);
            fumble = (trick == TOSS || trick == RAINBOW) && R.nextInt(8) == 0;   // now and then a throw's not caught
            if (fumble) landOnBoard(board, s);
        }
        juiceAndCombo(board, s, now);
        sharpenTick(s, holding, now, dt);
        if (!visible && trick != TOSS && trick != SPIN && trick != RAINBOW && trick != FLOURISH) {
            if (wasVisible) hiddenSinceNs = now;
            wasVisible = false;
            trick = NONE;
            return;
        }
        if (!wasVisible) {
            wasVisible = true;
            boolean longAway = hiddenSinceNs == 0L || now - hiddenSinceNs > 1_200_000_000L;
            if (longAway && trick == NONE) start(TWIRL);
        }
        if (trick == NONE) return;
        t += dt;
        switch (trick) {
            case TWIRL -> { if (!sounded) { sounded = true; sfx("entity.player.attack.sweep", 0.18F, 1.9F); } if (t >= TWIRL_T) trick = NONE; }
            case TOSS -> {
                if (!sounded && t >= TOSS_REL - 0.02F) { sounded = true; sfx("item.trident.throw", 0.22F, 1.7F); sfx("entity.player.attack.sweep", 0.15F, 2.0F); }
                if (fumble) fumbleSounds(TOSS_AIR);
                else if (t >= TOSS_AIR && !caught) { caught = true; sfx("item.armor.equip_iron", 0.4F, 1.5F); sfx("block.wood.hit", 0.25F, 1.6F); }
                if (t >= (fumble ? fumbleEnd(TOSS_AIR) : TOSS_T)) trick = NONE;
            }
            case SPIN -> {
                if (!sounded) { sounded = true; sfx("entity.player.attack.sweep", 0.22F, 1.6F); }
                if (t / SPIN_T > 0.92F && !caught) { caught = true; sfx("block.wood.hit", 0.2F, 1.8F); }
                if (t >= SPIN_T) trick = NONE;
            }
            case FLOURISH -> {                                           // a quick figure-eight flourish, two wrist rolls
                if (!sounded) { sounded = true; sfx("entity.player.attack.sweep", 0.20F, 1.5F); }
                if (t > FLOURISH_T * 0.5F && !caught) { caught = true; sfx("entity.player.attack.sweep", 0.16F, 2.1F); }
                if (t >= FLOURISH_T) trick = NONE;
            }
            case RAINBOW -> {                                            // a tall arcing toss, end over end, caught across your body
                if (!sounded && t >= RAIN_REL - 0.02F) { sounded = true; sfx("item.trident.throw", 0.24F, 1.5F); sfx("entity.player.attack.sweep", 0.15F, 1.8F); }
                if (fumble) fumbleSounds(RAIN_AIR);
                else if (t >= RAIN_AIR && !caught) { caught = true; sfx("item.armor.equip_iron", 0.42F, 1.4F); sfx("block.wood.hit", 0.25F, 1.5F); }
                if (t >= (fumble ? fumbleEnd(RAIN_AIR) : RAIN_T)) trick = NONE;
            }
            default -> { }
        }
    }

    public static boolean active() { return trick != NONE; }

    // ---- the missed catch: it drops past your hand, clatters on the board (a bounce or two), lies there, you pick it up
    private static int fumbleStep;
    private static float landX = Float.NaN, landY, missX = Float.NaN, missY;
    private static Field fMidX, fMidZ;
    /** Where the dropped knife comes down: on the board, beside the food (its screen spot). */
    private static void landOnBoard(Object board, StationView s) {
        landX = Float.NaN; missX = Float.NaN;
        try {
            Class<?> c = board.getClass();
            if (fMidX == null) { fMidX = c.getDeclaredField("middleX"); fMidZ = c.getDeclaredField("middleZ"); fMidX.setAccessible(true); fMidZ.setAccessible(true); }
            if (fKX == null) { fKX = c.getDeclaredField("knifeX"); fKZ = c.getDeclaredField("knifeZ"); fKX.setAccessible(true); fKZ.setAccessible(true); }
            float mx = fMidX.getFloat(board), mz = fMidZ.getFloat(board), kx = fKX.getFloat(board), kz = fKZ.getFloat(board);
            float side = kx >= 0.0F ? 1.0F : -1.0F;
            float[] p = HandCursor.screenOfSceneKey(s, "hoxFumble", mx + side * 5.0F, 1.0F, mz + Math.max(-2.5F, Math.min(2.5F, kz)));
            if (p != null) { landX = p[0]; landY = p[1]; }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static float fumbleEnd(float air) { return air + FUMBLE_FALL + FUMBLE_REST + FUMBLE_PICK; }
    private static void fumbleSounds(float air) {
        float u = t - air;
        if (fumbleStep == 0 && u >= 0.0F) { fumbleStep = 1; sfx("entity.player.attack.nodamage", 0.35F, 1.4F); }        // a grab at thin air
        if (fumbleStep == 1 && u >= FUMBLE_FALL) { fumbleStep = 2; sfx("block.wood.hit", 0.7F, 1.25F); sfx("item.armor.equip_iron", 0.45F, 0.75F); }   // clatter
        if (fumbleStep == 2 && u >= FUMBLE_FALL + 0.16F) { fumbleStep = 3; sfx("block.wood.hit", 0.35F, 1.5F); sfx("item.armor.equip_iron", 0.2F, 1.0F); }   // a smaller bounce
        if (fumbleStep == 3 && u >= FUMBLE_FALL + 0.27F) { fumbleStep = 4; sfx("block.wood.hit", 0.15F, 1.8F); }
        if (fumbleStep == 4 && u >= FUMBLE_FALL + FUMBLE_REST + FUMBLE_PICK * 0.6F) { fumbleStep = 5; sfx("item.armor.equip_iron", 0.3F, 1.3F); }   // picked back up
    }
    /** Where the dropped knife is: {down from your grip (x H), across (x H), how far it's turned to lie flat (0..1), picked up (0..1)}. */
    private static float[] fumbleAt(float air) {
        float u = t - air;
        if (u < FUMBLE_FALL) { float e = u / FUMBLE_FALL; return new float[]{0.15F * e * e, 0.02F * e, e * 0.7F, 0.0F}; }
        u -= FUMBLE_FALL;
        if (u < FUMBLE_REST) {
            float hop = u < 0.16F ? 0.030F * (float) Math.sin(u / 0.16F * Math.PI) : u < 0.27F ? 0.010F * (float) Math.sin((u - 0.16F) / 0.11F * Math.PI) : 0.0F;
            return new float[]{0.15F - hop, 0.02F + 0.01F * Math.min(1.0F, u / 0.27F), 0.7F + 0.3F * Math.min(1.0F, u / 0.2F), 0.0F};
        }
        u -= FUMBLE_REST;
        return new float[]{0.15F, 0.03F, 1.0F, easeInOut(u / FUMBLE_PICK)};
    }

    // ---- cutting by dragging: sweep the knife across a line, fast, and it cuts (just as a click would)
    private static double lastMX = Double.NaN, lastMY;
    private static long lastMoveNs, lastSwipeNs;
    private static float speedAvg;
    private static java.lang.reflect.Method mChop, mOverItem;
    private static float lastLineD = Float.NaN;
    private static int lastIdx = -1;
    /** Signed distance (food px) from where your knife is on the food to the next cut line, or NaN. */
    private static float lineDistance(Object board, StationView s) {
        try {
            Class<?> c = board.getClass();
            if (mOverItem == null) { mOverItem = c.getDeclaredMethod("overItem", StationView.class); mOverItem.setAccessible(true); }
            if (mNext == null) {
                mNext = c.getDeclaredMethod("nextMark", StationView.class); mNext.setAccessible(true);
                mMark = c.getDeclaredMethod("mark", StationView.class, ItemStack.class, int.class); mMark.setAccessible(true);
                fShown = c.getDeclaredField("shownItem"); fShown.setAccessible(true);
                fKX = c.getDeclaredField("knifeX"); fKY = c.getDeclaredField("knifeY"); fKZ = c.getDeclaredField("knifeZ");
                fKX.setAccessible(true); fKY.setAccessible(true); fKZ.setAccessible(true);
            }
            java.util.Optional<?> p = (java.util.Optional<?>) mOverItem.invoke(board, s);
            if (p.isEmpty()) return Float.NaN;
            org.joml.Vector3f v = (org.joml.Vector3f) p.get();
            int i = (Integer) mNext.invoke(board, s);
            if (i < 0) return Float.NaN;
            if (i != lastIdx) { lastIdx = i; lastLineD = Float.NaN; }    // (a new line: start fresh)
            Object cut = mMark.invoke(board, s, (ItemStack) fShown.get(board), i);
            if (cut == null) return Float.NaN;
            if (mDist == null) { mDist = cut.getClass().getDeclaredMethod("distance", float.class, float.class); mDist.setAccessible(true); }
            return (Float) mDist.invoke(cut, v.x, v.z);
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return Float.NaN; }
    }
    private static java.lang.reflect.Method mDist;
    private static Field fOver;
    private static void swipe(Object board, StationView s, long now) {
        try {
            Minecraft mc = Minecraft.m_91087_();
            long win = mc.m_91268_().m_85439_();
            double[] x = new double[1], y = new double[1];
            GLFW.glfwGetCursorPos(win, x, y);
            float dt = lastMoveNs == 0L ? 0.016F : Math.max(0.001F, Math.min(0.1F, (now - lastMoveNs) / 1.0e9F));
            lastMoveNs = now;
            if (Double.isNaN(lastMX)) { lastMX = x[0]; lastMY = y[0]; return; }
            double mdx = x[0] - lastMX, mdy = y[0] - lastMY, d = Math.hypot(mdx, mdy);
            lastMX = x[0]; lastMY = y[0];
            int winH = Math.max(1, mc.m_91268_().m_85444_());
            float speed = (float) (d / winH / dt);                     // screen heights a second
            speedAvg += (speed - speedAvg) * Math.min(1.0F, dt * 25.0F);
            // a cut is a real chop: the knife brought DOWN (the way its sharp edge faces), quickly, onto the line.
            // Moving it up (backwards), sideways, slowly, or just hovering over the food does nothing.
            float dNow = lineDistance(board, s);
            float dWas = lastLineD;
            lastLineD = dNow;
            boolean down = mdy > 0.0 && mdy >= d * 0.7 && speedAvg > 0.55F;
            if (down) {
                strokeLen += (float) (mdy / winH);
                if (!Float.isNaN(dNow) && (Math.abs(dNow) < 1.1F
                        || (!Float.isNaN(dWas) && Math.signum(dNow) != Math.signum(dWas) && Math.abs(dNow - dWas) < 9.0F))) strokeHit = true;
            } else if (mdy < 0.0 || d > 0.0) {                            // backwards or sideways: the stroke's over
                if (mdy < 0.0 || speedAvg < 0.3F) { strokeLen = 0.0F; strokeHit = false; }
            }
            if (!strokeHit || strokeLen < 0.045F || now - lastSwipeNs < 200_000_000L) return;
            strokeLen = 0.0F; strokeHit = false;
            if (fOver == null) { fOver = board.getClass().getDeclaredField("overMark"); fOver.setAccessible(true); }
            fOver.setInt(board, lastIdx);                                // (the line you crossed)
            if (mChop == null) { mChop = board.getClass().getDeclaredMethod("chop", StationView.class); mChop.setAccessible(true); }
            mChop.invoke(board, s);                                      // the board's own cut, as if you'd clicked
            lastSwipeNs = now;
            sfx("entity.player.attack.sweep", 0.12F, 1.9F);
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    private static boolean holding;
    private static float strokeLen;
    private static boolean strokeHit;
    private static boolean live() { return System.nanoTime() - seenNs < 250_000_000L && holding; }

    // the cut line the board's showing, on the screen (a unit direction), so your knife (and arm) line up with it
    private static boolean cutOk;
    private static float cutX, cutY;
    private static java.lang.reflect.Method mNext, mMark, mNx, mNz;
    private static Field fShown, fKX, fKY, fKZ;
    private static void cutLine(Object board, StationView s, boolean overFood) {
        cutOk = false;
        if (!overFood) return;
        try {
            Class<?> c = board.getClass();
            if (mNext == null) {
                mNext = c.getDeclaredMethod("nextMark", StationView.class); mNext.setAccessible(true);
                mMark = c.getDeclaredMethod("mark", StationView.class, ItemStack.class, int.class); mMark.setAccessible(true);
                fShown = c.getDeclaredField("shownItem"); fShown.setAccessible(true);
                fKX = c.getDeclaredField("knifeX"); fKY = c.getDeclaredField("knifeY"); fKZ = c.getDeclaredField("knifeZ");
                fKX.setAccessible(true); fKY.setAccessible(true); fKZ.setAccessible(true);
            }
            int i = (Integer) mNext.invoke(board, s);
            if (i < 0) return;
            Object cut = mMark.invoke(board, s, (ItemStack) fShown.get(board), i);
            if (cut == null) return;
            if (mNx == null) {
                mNx = cut.getClass().getDeclaredMethod("normalX"); mNx.setAccessible(true);
                mNz = cut.getClass().getDeclaredMethod("normalZ"); mNz.setAccessible(true);
            }
            float nx = (Float) mNx.invoke(cut), nz = (Float) mNz.invoke(cut);
            float dx = -nz, dz = nx;                                     // along the line
            float kx = fKX.getFloat(board), ky = fKY.getFloat(board) + 1.0F, kz = fKZ.getFloat(board);
            float[] a = HandCursor.screenOfSceneKey(s, "cutA", kx, ky, kz);
            float[] b = HandCursor.screenOfSceneKey(s, "cutB", kx + dx * 4.0F, ky, kz + dz * 4.0F);
            if (a == null || b == null) return;
            float vx = b[0] - a[0], vy = b[1] - a[1], l = (float) Math.hypot(vx, vy);
            if (l < 0.5F) return;
            cutX = vx / l; cutY = vy / l; cutOk = true;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    // your forearm's way (from shoulder to hand), eased toward the cut line's
    private static float armUX = Float.NaN, armUY, finUX = Float.NaN, finUY;
    private static final double GRIP_TURN = Math.toRadians(40.0);   // the blade comes up out of your fist, this far round from the forearm
    /** (HandCursor) where to put your right shoulder so the knife lies along the cut line, or null for the usual. */
    public static float[] shoulder(float hx, float hy, float W, float H, float dt) {
        if (!live()) { armUX = Float.NaN; finUX = Float.NaN; return null; }
        float sx = W * 0.92F, sy = H + 30.0F;
        float ux = hx - sx, uy = hy - sy, ul = (float) Math.max(1.0, Math.hypot(ux, uy));
        ux /= ul; uy /= ul;                                             // the usual way
        if (false && cutOk) {                                             // (lining up with the cut: off, your arm stays your arm)
            // the forearm that puts the knife along the line: the line turned back by the grip; pick the one coming up from below
            float best = Float.NaN, bx = 0, by = 0;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float dx = cutX * sgn, dy = cutY * sgn;
                float fx = (float) (dx * Math.cos(-GRIP_TURN) - dy * Math.sin(-GRIP_TURN)), fy = (float) (dx * Math.sin(-GRIP_TURN) + dy * Math.cos(-GRIP_TURN));
                float score = fy + 0.4F * Math.abs(fx - ux);                 // up the screen, and not far from how it was
                if (Float.isNaN(best) || score < best) { best = score; bx = fx; by = fy; }
            }
            if (by < 0.2F) { ux = bx; uy = by; }
        }
        if (Float.isNaN(armUX)) { armUX = ux; armUY = uy; }
        float k = Math.min(1.0F, dt * 12.0F);
        armUX += (ux - armUX) * k; armUY += (uy - armUY) * k;
        float l = (float) Math.max(1e-4, Math.hypot(armUX, armUY));
        armUX /= l; armUY /= l;
        float rot = trick != NONE ? (float) Math.toRadians(trickPose()[2]) : 0.0F;   // the trick turns your forearm
        finUX = (float) (armUX * Math.cos(rot) - armUY * Math.sin(rot)); finUY = (float) (armUX * Math.sin(rot) + armUY * Math.cos(rot));
        return new float[]{hx - finUX * 600.0F, hy - finUY * 600.0F};
    }

    /** (HandCursor) how far your hand moves down (screen px) for the chop or the trick right now. */
    public static float armDY(float H) {
        if (!live()) return 0.0F;
        if (sharpT >= 0.0F) return sharpHand()[1] - HandCursor.mouseGY;
        if (trick != NONE) return trickPose()[1] * H;
        if (chopT < chopDur()) return chopPose()[0] * H;
        return 0.0F;
    }
    /** ...and across (screen px, + is right). */
    public static float armDX(float H) {
        if (live() && sharpT >= 0.0F) return sharpHand()[0] - HandCursor.mouseGX;
        if (!live() || trick == NONE) return 0.0F;
        return trickPose()[0] * H;
    }

    /**
     * Your hand through a trick: {across, down (both x screen height), forearm turn (deg, + clockwise)}. All eased, no
     * jumps: every phase starts where the last one stopped.
     */
    private static float[] trickPose() {
        if (fumble && (trick == TOSS || trick == RAINBOW)) {
            float air = trick == TOSS ? TOSS_AIR : RAIN_AIR;
            if (t >= air) {
                float u = t - air;
                if (u < FUMBLE_FALL) { float e = easeInOut(u / FUMBLE_FALL); return new float[]{0.0F, -0.05F + 0.06F * e, -10.0F + 14.0F * e}; }   // grabbed at it, missed
                u -= FUMBLE_FALL;
                if (u < FUMBLE_REST * 0.5F) return new float[]{0.0F, 0.01F, 4.0F};
                float H = Math.max(1.0F, HandCursor.guiH);
                float rx = Float.isNaN(landX) ? 0.02F : (landX - HandCursor.mouseGX) / H, ry = Float.isNaN(landX) ? 0.14F : (landY - HandCursor.mouseGY) / H + 0.03F;
                if (u < FUMBLE_REST) { float e = easeInOut((u - FUMBLE_REST * 0.5F) / (FUMBLE_REST * 0.5F)); return new float[]{rx * e, 0.01F + (ry - 0.01F) * e, 4.0F - 10.0F * e}; }   // reach down for it
                u -= FUMBLE_REST;
                float e = easeInOut(u / FUMBLE_PICK);                    // and back up with it
                return new float[]{rx * (1.0F - e), ry * (1.0F - e), -6.0F * (1.0F - e)};
            }
        }
        switch (trick) {
            case TOSS -> {
                if (t < 0.20F) {                                        // cock the wrist back, dipping
                    float e = easeInOut(t / 0.20F);
                    return new float[]{0.010F * e, 0.022F * e, -20.0F * e};
                }
                if (t < TOSS_REL + 0.06F) {                             // FLICK: snap up and round (the knife leaves at TOSS_REL)
                    float e = easeOutBack((t - 0.20F) / (TOSS_REL + 0.06F - 0.20F));
                    return new float[]{0.010F - 0.030F * e, 0.022F - 0.100F * e, -20.0F + 48.0F * e};
                }
                if (t < 0.62F) {                                        // follow through, then easing back down while it flies
                    float e = easeInOut((t - TOSS_REL - 0.06F) / (0.62F - TOSS_REL - 0.06F));
                    return new float[]{-0.020F + 0.020F * e, -0.078F + 0.070F * e, 28.0F - 30.0F * e};
                }
                if (t < TOSS_AIR) {                                     // tracking it, reaching up for the catch
                    float e = easeInOut((t - 0.62F) / (TOSS_AIR - 0.62F));
                    return new float[]{0.0F, -0.008F - 0.040F * e, -2.0F - 8.0F * e};
                }
                // caught: it drives your hand down, then springs back and settles
                float u = (t - TOSS_AIR) / (TOSS_T - TOSS_AIR);
                float spring = (float) (Math.exp(-5.0 * u) * Math.cos(u * Math.PI * 3.0));
                float settle = 1.0F - easeInOut(u);
                return new float[]{0.0F, -0.048F * settle + 0.035F * spring * (1.0F - u * 0.3F), -10.0F * settle + 9.0F * spring};
            }
            case SPIN -> {                                              // your hand flat, circling with the spin, the wrist rolling
                float u = Math.min(1.0F, t / SPIN_T);
                float env = (float) Math.sin(Math.min(1.0F, u * 1.15F) * Math.PI);   // in and out smoothly
                float ph = (float) (u * Math.PI * 6.0 * (1.0F - 0.35F * u));
                return new float[]{0.012F * env * (float) Math.cos(ph), -0.018F * env + 0.010F * env * (float) Math.sin(ph), 14.0F * env * (float) Math.sin(ph + 0.6F)};
            }
            case TWIRL -> {                                             // a wrist roll as it turns in your fingers
                float u = Math.min(1.0F, t / TWIRL_T);
                float env = (float) Math.sin(u * Math.PI);
                return new float[]{0.010F * env * (float) Math.sin(u * Math.PI * 2.0), -0.014F * env, 18.0F * (float) Math.sin(u * Math.PI * 2.0) * env};
            }
            case FLOURISH -> {                                          // your hand traces a figure-eight, the wrist rolling
                float u = Math.min(1.0F, t / FLOURISH_T);
                float env = (float) Math.sin(u * Math.PI);              // in and out
                float ph = u * (float) Math.PI * 2.0F;
                return new float[]{0.026F * env * (float) Math.sin(ph), -0.016F * env + 0.012F * env * (float) Math.sin(ph * 2.0F), 22.0F * env * (float) Math.sin(ph + 0.5F)};
            }
            case RAINBOW -> {
                if (t < 0.18F) {                                        // dip and cock the wrist deeper than the toss
                    float e = easeInOut(t / 0.18F);
                    return new float[]{0.014F * e, 0.028F * e, -26.0F * e};
                }
                if (t < RAIN_REL + 0.06F) {                             // a big upward flick across your body (knife leaves at RAIN_REL)
                    float e = easeOutBack((t - 0.18F) / (RAIN_REL + 0.06F - 0.18F));
                    return new float[]{0.014F - 0.058F * e, 0.028F - 0.120F * e, -26.0F + 60.0F * e};
                }
                if (t < 0.72F) {                                        // follow through, hand drifting back across for the catch
                    float e = easeInOut((t - RAIN_REL - 0.06F) / (0.72F - RAIN_REL - 0.06F));
                    return new float[]{-0.044F + 0.066F * e, -0.092F + 0.080F * e, 34.0F - 36.0F * e};
                }
                if (t < RAIN_AIR) {                                     // reaching up to meet it
                    float e = easeInOut((t - 0.72F) / (RAIN_AIR - 0.72F));
                    return new float[]{0.022F - 0.022F * e, -0.012F - 0.050F * e, -2.0F - 10.0F * e};
                }
                float u = (t - RAIN_AIR) / (RAIN_T - RAIN_AIR);          // caught: it drives the hand down, then springs back
                float spring = (float) (Math.exp(-5.0 * u) * Math.cos(u * Math.PI * 3.0));
                float settle = 1.0F - easeInOut(u);
                return new float[]{0.0F, -0.056F * settle + 0.040F * spring * (1.0F - u * 0.3F), -12.0F * settle + 10.0F * spring};
            }
            default -> { return new float[]{0, 0, 0}; }
        }
    }
    private static float easeInOut(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x < 0.5F ? 4 * x * x * x : 1 - (float) Math.pow(-2 * x + 2, 3) / 2; }
    private static float easeOutBack(float x) {
        x = Math.max(0.0F, Math.min(1.0F, x));
        float c1 = 1.70158F, c3 = c1 + 1.0F;
        return 1.0F + c3 * (float) Math.pow(x - 1.0F, 3) + c1 * (float) Math.pow(x - 1.0F, 2);
    }

    /** (HandCursor, before your arm) the knife in your fist at (hx, hy): handle in the grip, blade out in front. */
    public static void drawHeld(GuiGraphics g, Minecraft mc, float hx, float hy) {
        if (!live()) {
            long nn = System.nanoTime(); float ldt = labelNs == 0L ? 0.016F : Math.min(0.1F, (nn - labelNs) / 1.0e9F); labelNs = nn;
            drawLabel(g, mc, hx, hy - g.m_280206_() * 0.08F, ldt);
            sharpT = -1.0F;
            return;
        }
        drawSharpen(g, mc);
        ItemStack knife;
        try { knife = mc.f_91074_.f_36096_.m_142621_(); } catch (Throwable e) { com.handsonextras.HO.oops(e); return; }
        if (knife == null || knife.m_41619_()) return;
        float W = g.m_280182_(), H = g.m_280206_();
        { long nn = System.nanoTime(); float ldt = labelNs == 0L ? 0.016F : Math.min(0.1F, (nn - labelNs) / 1.0e9F); labelNs = nn; drawLabel(g, mc, hx, hy - H * 0.16F, ldt); }
        // across your fist (like you'd hold it to cut): turned round from your forearm
        float ux = Float.isNaN(finUX) ? hx - W * 0.92F : finUX, uy = Float.isNaN(finUX) ? hy - H - 30.0F : finUY;
        float ul = (float) Math.max(1e-4, Math.hypot(ux, uy)); ux /= ul; uy /= ul;
        float bx = (float) (ux * Math.cos(GRIP_TURN) - uy * Math.sin(GRIP_TURN)), by = (float) (ux * Math.sin(GRIP_TURN) + uy * Math.cos(GRIP_TURN));
        float armW = Math.max(36.0F, H * 0.17F);
        float L = armW * 1.75F;
        float gripX = hx - ux * armW * 0.5F, gripY = hy - uy * armW * 0.5F;   // in the middle of your fist
        float angle = 0.0F, lift = 0.0F, scale = 1.0F, fore = 1.0F, flip = 0.0F, rainX = 0.0F;
        if (chopT < chopDur() && trick == NONE) {                            // the blade swings down into the cut (shorter from above), and back up
            float[] cp = chopPose();
            fore = cp[1]; angle = cp[2];
        }
        switch (trick) {
            case TWIRL -> angle = 360.0F * easeInOut(Math.min(1.0F, t / TWIRL_T));
            case SPIN -> { float u = Math.min(1.0F, t / SPIN_T); angle = 1080.0F * (1.0F - (1.0F - u) * (1.0F - u) * (1.0F - u)); }
            case TOSS -> {
                if (t >= TOSS_REL && t < TOSS_AIR) {                        // let go: up, end over end, toward you, and down
                    float u = (t - TOSS_REL) / (TOSS_AIR - TOSS_REL);
                    lift = 4.0F * u * (1.0F - u) * H * 0.30F;
                    flip = (float) Math.toRadians(720.0 * easeInOut(u));    // end over end: seen from above it shortens, flips, grows back
                    angle = 12.0F * (float) Math.sin(u * Math.PI * 2.0);    // (and wobbles a touch)
                }
            }
            case FLOURISH -> {                                             // two quick wrist rolls, the blade never leaving your hand
                float u = Math.min(1.0F, t / FLOURISH_T);
                angle = 720.0F * easeInOut(u) + 20.0F * (float) Math.sin(u * Math.PI * 4.0);
                scale = 1.0F - 0.06F * (float) Math.sin(u * Math.PI);       // a touch of foreshortening as it turns
                fore = scale;
            }
            case RAINBOW -> {
                if (t >= RAIN_REL && t < RAIN_AIR) {                        // a tall arc across your body, two and a half flips
                    float u = (t - RAIN_REL) / (RAIN_AIR - RAIN_REL);
                    lift = 4.0F * u * (1.0F - u) * H * 0.48F;               // higher than the toss
                    rainX = (float) Math.sin(u * Math.PI) * W * 0.12F;      // sailing out to the side and back
                    flip = (float) Math.toRadians(900.0 * easeInOut(u));    // two and a half turns
                    angle = 14.0F * (float) Math.sin(u * Math.PI * 2.0);
                }
            }
            default -> { }
        }
        if (fumble && (trick == TOSS || trick == RAINBOW) && t >= (trick == TOSS ? TOSS_AIR : RAIN_AIR)) {
            float[] f = fumbleAt(trick == TOSS ? TOSS_AIR : RAIN_AIR);
            float k = f[3];                                              // 1: back in your fist
            if (k < 1.0F) {
                if (Float.isNaN(missX)) { missX = gripX + bx * L * 0.43F; missY = gripY; }   // where it slipped past your fingers
                float lx = Float.isNaN(landX) ? missX + 0.03F * H : landX, ly = Float.isNaN(landX) ? missY + 0.15F * H : landY;
                float u = t - (trick == TOSS ? TOSS_AIR : RAIN_AIR);
                float cx, cy;
                if (u < FUMBLE_FALL) { float e = u / FUMBLE_FALL; cx = missX + (lx - missX) * e; cy = missY + (ly - missY) * e * e; }   // falling
                else { cx = lx; cy = ly - Math.max(0.0F, 0.15F - f[0]) * H; }   // on the board (a hop or two)
                float lieA = (float) Math.toRadians(70.0F * f[2] + 25.0F);
                float dx = (float) (bx * Math.cos(lieA) - by * Math.sin(lieA)), dy = (float) (bx * Math.sin(lieA) + by * Math.cos(lieA));
                float half = L * 0.58F * (0.75F + 0.25F * f[2]);
                float hx0 = cx - dx * half, hy0 = cy - dy * half * 0.55F, tx0 = cx + dx * half, ty0 = cy + dy * half * 0.55F;   // (flat: squashed toward you)
                float hlx = gripX - bx * L * 0.15F, hly = gripY - by * L * 0.15F, tpx = gripX + bx * L * 1.01F, tpy = gripY + by * L * 1.01F;
                drawAlong(g, knife, hx0 + (hlx - hx0) * k, hy0 + (hly - hy0) * k, tx0 + (tpx - tx0) * k, ty0 + (tpy - ty0) * k, 100.0F);
                return;
            }
        }
        if (sharpT >= 0.0F) { edgeHX = gripX + bx * L * 0.12F; edgeHY = gripY + by * L * 0.12F; edgeTX = gripX + bx * L * 0.98F; edgeTY = gripY + by * L * 0.98F; }   // (the edge, for the flint)
        // the knife's ends, then spun about the grip
        float fc = (float) Math.cos(flip);
        if (flip != 0.0F) {                                                   // in the air: spinning about its middle
            gripX += rainX;                                                   // (rainbow: sailing across)
            gripX += bx * L * 0.43F; gripY += by * L * 0.43F;
            float hx2 = gripX - bx * L * 0.58F * fc, hy2 = gripY - by * L * 0.58F * fc;
            float tx2 = gripX + bx * L * 0.58F * fc, ty2 = gripY + by * L * 0.58F * fc;
            if (Math.abs(fc) < 0.12F) { float k2 = 0.12F * Math.signum(fc == 0 ? 1 : fc); hx2 = gripX - bx * L * 0.58F * k2; hy2 = gripY - by * L * 0.58F * k2; tx2 = gripX + bx * L * 0.58F * k2; ty2 = gripY + by * L * 0.58F * k2; }
            double a2 = Math.toRadians(angle);
            float[] q0 = rot(hx2 - gripX, hy2 - gripY, a2, 1.0F), q1 = rot(tx2 - gripX, ty2 - gripY, a2, 1.0F);
            drawAlong(g, knife, gripX + q0[0], gripY - lift + q0[1], gripX + q1[0], gripY - lift + q1[1], 460.0F);
            return;
        }
        float hlx = gripX - bx * L * 0.15F, hly = gripY - by * L * 0.15F;   // (your fist round the handle, the butt just peeking out)
        float tpx = gripX + bx * L * 1.01F * fore, tpy = gripY + by * L * 1.01F * fore;
        double a = Math.toRadians(angle);
        float cx = gripX, cy = gripY - lift;
        float[] p0 = rot(hlx - gripX, hly - gripY, a, scale), p1 = rot(tpx - gripX, tpy - gripY, a, scale);
        drawAlong(g, knife, cx + p0[0], cy + p0[1], cx + p1[0], cy + p1[1], 100.0F);   // (under your hand: the handle's inside your fist, the blade out the side)
    }

    /**
     * The chop, smooth: {hand down (x screen height), blade length seen from above (1 = upright), turn (deg)}.
     * A fast swing down (easing in, so it whips), a hard stop with a little shudder as it bites, then back up with a
     * slight overshoot and settle.
     */
    private static float[] chopPose() {
        float k = Math.max(0.0F, Math.min(1.0F, chopT / chopDur()));
        float dy, fore, rot;
        if (k < 0.20F) {                                                // the swing down
            float u = k / 0.20F, e = u * u * u;
            dy = 0.035F * e; fore = 1.0F - 0.16F * e; rot = -22.0F * e;
        } else if (k < 0.36F) {                                         // bitten in: a little shudder
            float u = (k - 0.20F) / 0.16F;
            float sh = (float) Math.sin(u * Math.PI * 3.0) * (1.0F - u);
            dy = 0.035F + 0.004F * sh; fore = 0.84F + 0.02F * sh; rot = -22.0F + 2.0F * sh;
        } else {                                                        // back up, past where it was, and settling
            float u = (k - 0.36F) / 0.64F;
            float c1 = 1.70158F, c3 = c1 + 1.0F;
            float e = 1.0F + c3 * (float) Math.pow(u - 1.0F, 3) + c1 * (float) Math.pow(u - 1.0F, 2);   // ease out, with overshoot
            dy = 0.035F * (1.0F - e); fore = 0.84F + 0.16F * e; rot = -22.0F * (1.0F - e);
        }
        return new float[]{dy, fore, rot};
    }



    // ---------------------------------------------------------------- a dull knife: out comes the flint, and you sharpen it
    private static float sharpT = -1.0F;
    private static long sharpAgainNs;
    private static final float SHARP_IN = 0.35F, SHARP_OUT = 0.35F;
    private static final int STROKES = 5;
    private static final java.util.List<float[]> sparks = new java.util.ArrayList<>();   // x, y, vx, vy, age, life, colour
    private static ItemStack flint = ItemStack.f_41583_;

    private static float doneT = -1.0F, passT = -1.0F, hintT, nextScrape;
    private static int strokesDone, strokesNeeded = 6, passDir;
    private static float passFrom;
    private static boolean flintOn;
    /** The edge {heel x, y, tip x, y}: as drawn this frame, or (not drawn yet) where it'd be from the resting hand. */
    private static float[] edge() {
        if (!Float.isNaN(edgeHX)) return new float[]{edgeHX, edgeHY, edgeTX, edgeTY};
        float[] r = knifeRest(); float H = HandCursor.guiH;
        return new float[]{r[0] - H * 0.02F, r[1] - H * 0.06F, r[0] - H * 0.14F, r[1] - H * 0.30F};
    }
    /** The knife's edge on the screen this frame (drawHeld): heel {x, y} to tip {x, y}. */
    private static float edgeHX = Float.NaN, edgeHY, edgeTX, edgeTY;

    /**
     * Dull: your knife hand holds still and the flint pops up in your other hand, which is now your mouse. Drag the
     * flint all the way down the knife's edge, from the heel by your fist to the tip: that's a stroke (sparks, the
     * scrape all the way). Leave the edge or go back and the stroke's lost. Five to eight strokes and it's sharp.
     */
    private static void sharpenTick(StationView s, boolean ready, long now, float dt) {
        if (sharpT >= 0.0F) {
            if (!holding) { sharpT = -1.0F; return; }
            float was = sharpT;
            sharpT += dt;
            if (was < 0.05F) { sfx("entity.item.pickup", 0.6F, 1.2F); sfx("item.armor.equip_chain", 0.5F, 1.4F); }   // the flint pops up into your hand
            if (doneT >= 0.0F) {                                          // finished: the flint goes away
                if (sharpT - doneT >= SHARP_OUT) sharpT = -1.0F;
                return;
            }
            float H = Math.max(1.0F, HandCursor.guiH);
            hintT += dt;
            if (sharpT >= SHARP_IN) {
                float[] e = edge();
                float ex = e[2] - e[0], ey = e[3] - e[1], el = Math.max(1.0F, (float) Math.hypot(ex, ey));
                float ux = ex / el, uy = ey / el;
                float[] f = flintAt();
                float rx = f[0] - e[0], ry = f[1] - e[1];
                float along = (rx * ux + ry * uy) / el;                   // 0 at the heel .. 1 at the tip
                float off = Math.abs(rx * uy - ry * ux);                  // how far off the edge
                boolean onEdge = off < H * 0.11F && along > -0.25F && along < 1.25F;
                flintOn = onEdge;
                if (passDir == 0) {                                       // waiting at either end
                    if (onEdge && along < 0.3F) { passDir = 1; passFrom = along; passT = 0.0F; nextScrape = 0.15F; }
                    else if (onEdge && along > 0.7F) { passDir = -1; passFrom = along; passT = 0.0F; nextScrape = 0.15F; }
                } else if (!onEdge) {
                    passDir = 0; passT = -1.0F;                           // came off the edge: start again from an end
                } else {
                    float done = passDir > 0 ? along - passFrom : passFrom - along;   // how far along you've drawn it
                    float span = passDir > 0 ? 1.0F - passFrom : passFrom;
                    float prog = span > 0.05F ? done / span : 0.0F;
                    if (prog < passT - 0.25F) { passDir = 0; passT = -1.0F; }   // went back: start again
                    else {
                        passT = Math.max(passT, prog);
                        if (passT >= nextScrape) {                        // scraping along as you go
                            nextScrape = passT + 0.18F;
                            sfx("item.axe.scrape", 0.55F, 1.4F + 0.5F * passT); sfx("item.flintandsteel.use", 0.3F, 1.5F + 0.4F * passT);
                            sparkBurst = true;
                        }
                        if (passT >= 0.9F) {                              // all the way along: a stroke
                            passDir = 0; passT = -1.0F;
                            int k = strokesDone++;
                            sfx("entity.player.attack.sweep", 0.4F, 1.8F + 0.05F * k); sfx("block.grindstone.use", 0.4F, 1.7F + 0.06F * k);
                            sparkBurst = true;
                            if (strokesDone < strokesNeeded) showLabel("Sharpening " + strokesDone + "/" + strokesNeeded, 0xFFF2D18A);
                        }
                    }
                }
            }
            if (strokesDone == 0 && sharpT >= SHARP_IN && hintT > 1.4F) { hintT = 0.0F; showLabel("Drag the flint along the knife's edge, end to end", 0xFFE0A060); }
            if (strokesDone >= strokesNeeded) {                           // done: the knife's sharp again
                doneT = sharpT;
                try { s.sendAction("hox_sharpen", new net.minecraft.nbt.CompoundTag()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
                sfx("block.amethyst_block.chime", 1.0F, 1.6F); sfx("block.anvil.use", 0.2F, 2.0F); sfx("item.armor.equip_chain", 0.4F, 1.0F);   // a ring off the edge, the flint away
                showLabel("Sharp again!", 0xFF9FE870);
                sharpAgainNs = now + 3_000_000_000L;                     // (time for the server to say so)
                glCount = 0; glMark = -1;
            }
            return;
        }
        if (!ready || trick != NONE || now < sharpAgainNs || chopT < chopDur()) return;
        try {
            ItemStack k = Minecraft.m_91087_().f_91074_.f_36096_.m_142621_();
            if (com.handsonextras.KnifeWear.wear(k) < com.handsonextras.KnifeWear.DULL) return;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return; }
        sharpT = 0.0F; doneT = -1.0F; strokesDone = 0; passT = -1.0F; passDir = 0; hintT = 99.0F;
        strokesNeeded = 5 + R.nextInt(4);                                 // five to eight
        showLabel("Dull! Drag the flint along the knife's edge", 0xFFE0A060);
        com.handsonextras.HO.debug("[HOD-KNIFE] dull: out comes the flint (" + strokesNeeded + " strokes)");
    }
    private static boolean sparkBurst;

    /** Your knife hand while sharpening: held still, a little right of the middle (the flint does the moving). */
    private static float[] knifeRest() { return new float[]{HandCursor.guiW * 0.60F, HandCursor.guiH * 0.74F}; }

    /** The flint, in your other hand: it rises in from below to where your mouse is, then follows it (and drops away at the end). */
    private static float[] flintAt() {
        float W = HandCursor.guiW, H = HandCursor.guiH;
        float in = easeOutBack(Math.min(1.0F, sharpT / SHARP_IN)), out = doneT < 0.0F ? 0.0F : easeInOut(Math.min(1.0F, (sharpT - doneT) / SHARP_OUT));
        float sx = W * 0.40F, sy = H * 1.08F;                             // (below the screen)
        float mx = HandCursor.mouseGX, my = HandCursor.mouseGY;
        float k = in * (1.0F - out);
        return new float[]{sx + (mx - sx) * k, sy + (my - sy) * k};
    }
    /** Your knife hand while sharpening: eased to its resting spot and held there. */
    private static float[] sharpHand() {
        float[] r = knifeRest();
        float in = easeInOut(Math.min(1.0F, sharpT / SHARP_IN)), out = doneT < 0.0F ? 0.0F : easeInOut(Math.min(1.0F, (sharpT - doneT) / SHARP_OUT));
        float k = in * (1.0F - out);
        float mx = HandCursor.mouseGX, my = HandCursor.mouseGY;
        return new float[]{mx + (r[0] - mx) * k, my + (r[1] - my) * k};
    }

    /** (drawHeld) the flint in your left hand, and the sparks. */
    private static void drawSharpen(GuiGraphics g, Minecraft mc) {
        float dt = 0.016F;
        PoseStack ps = g.m_280168_();
        if (sharpT >= 0.0F) {
            float H = g.m_280206_();
            float[] f = flintAt();
            if (flint.m_41619_()) {
                net.minecraft.world.item.Item fi = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "flint"));
                if (fi != null) flint = new ItemStack(fi);
            }
            try { HandCursor.leftArm(g, mc, f[0] - H * 0.02F, f[1] + H * 0.05F, 0.0F, 1.0F); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            float sc = H * 0.11F / 16.0F;
            ps.m_85836_();
            ps.m_252880_(f[0], f[1], 360.0F);                            // (in your left fist, over the arm)
            ps.m_252781_(new Quaternionf().rotationZ((float) Math.toRadians(-20.0)));
            ps.m_85841_(sc, sc, 1.0F);
            ps.m_252880_(-8.0F, -12.0F, 0.0F);
            g.m_280480_(flint, 0, 0);
            ps.m_85849_();
            if (sparkBurst) {
                sparkBurst = false;
                float[] h = sharpHand();
                for (int i = 0; i < 14; i++) {
                    double a = -Math.PI * (0.15 + 0.7 * R.nextDouble());
                    float sp = 60.0F + R.nextFloat() * 200.0F;
                    int col = R.nextInt(3) == 0 ? 0xFFFFFF : R.nextBoolean() ? 0xFFE27A : 0xFFB13A;
                    sparks.add(new float[]{f[0] + H * 0.02F, f[1] - H * 0.03F, (float) Math.cos(a) * sp - 60.0F, (float) Math.sin(a) * sp, 0.0F, 0.25F + R.nextFloat() * 0.3F, Float.intBitsToFloat(col)});
                }
            }
        }
        if (sharpT >= SHARP_IN && doneT < 0.0F) {                        // the guide along the edge
            float[] e = edge();
            float H2 = g.m_280206_();
            int n = 24;
            ps.m_85836_();
            ps.m_252880_(0.0F, 0.0F, 355.0F);
            for (int i = 0; i <= n; i++) {
                if (i % 2 == 1) continue;                                // (dashed)
                float u = i / (float) n;
                float x = e[0] + (e[2] - e[0]) * u, y = e[1] + (e[3] - e[1]) * u;
                boolean lit = passDir != 0 && passT >= 0.0F && (passDir > 0 ? u >= passFrom && u <= passFrom + (1.0F - passFrom) * passT
                        : u <= passFrom && u >= passFrom - passFrom * passT);
                int col = lit ? 0xF0FFD27A : flintOn ? 0x90FFFFFF : 0x60FFFFFF;
                int sz = Math.max(1, Math.round(H2 * 0.006F));
                g.m_280509_(Math.round(x) - sz, Math.round(y) - sz, Math.round(x) + sz, Math.round(y) + sz, col);
            }
            ps.m_85849_();
        }
        if (sparks.isEmpty()) return;
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 640.0F);
        for (java.util.Iterator<float[]> it = sparks.iterator(); it.hasNext(); ) {
            float[] p = it.next();
            p[4] += dt;
            if (p[4] >= p[5]) { it.remove(); continue; }
            p[3] += 500.0F * dt; p[0] += p[2] * dt; p[1] += p[3] * dt;
            float a = 1.0F - p[4] / p[5];
            int x = Math.round(p[0]), y = Math.round(p[1]);
            g.m_280509_(x, y, x + 2, y + 2, (Math.round(a * 255.0F) << 24) | (Float.floatToRawIntBits(p[6]) & 0xFFFFFF));
        }
        ps.m_85849_();
    }

    // ---------------------------------------------------------------- a dull knife, and chopping in rhythm
    private static int combo, glMark = -1, glCount;
    private static long lastChopNs, finishNs;
    private static Object glItem, finishItem;
    private static boolean finishPending;
    private static float labelT = 99.0F;
    private static String label = "";
    private static int labelColor;
    private static Field fChopAge, fOverMark, fStroke;
    private static java.lang.reflect.Method mNextMark2;

    /** How long your chop takes: quicker as you get into a rhythm (up to about half again as fast). */
    private static float chopDur() { return CHOP_T / (1.0F + 0.16F * Math.max(0, Math.min(4, combo - 1))); }

    /**
     * (KnifeTrickMixin, at the start of the board's own chop) true = this chop glances off (the knife's dull): your hand
     * and the knife still chop down, the cut doesn't happen yet. Also keeps the rhythm count.
     */
    private static boolean quietChop;
    public static boolean chopping(Object board, StationView s) {
        try {
            st = s;
            if (BoardSlice.autoCutting()) { quietChop = true; return false; }          // (the fish's last cuts, made for you: quietly)
            Class<?> c = board.getClass();
            if (fChopAge == null) {
                fChopAge = c.getDeclaredField("chopAge"); fChopAge.setAccessible(true);
                fOverMark = c.getDeclaredField("overMark"); fOverMark.setAccessible(true);
                fStroke = c.getDeclaredField("stroke"); fStroke.setAccessible(true);
                if (fShown == null) { fShown = c.getDeclaredField("shownItem"); fShown.setAccessible(true); }
            }
            if (needsKnifeInHand(board, s)) return true;                            // no cutting with your bare hand: get the knife out
            if (!"CUT".equals(String.valueOf(fStroke.get(board)))) return false;     // (another tool's stroke)
            if (sharpT >= 0.0F) return true;                                         // (sharpening)
            if (!Float.isNaN(fChopAge.getFloat(board))) return false;                // (mid-chop: the board ignores it anyway)
            int mark = fOverMark.getInt(board);
            int fishStep = BoardSlice.fishChop(mark >= 0);                                    // a whole fish: scale, head, belly, then fillets
            if (fishStep == 1) { if (!BoardSlice.scraping()) showLabel("Scale it first - hold the mouse and drag back and forth", 0xFFE0C080); return true; }
            if (fishStep == 3) { if (!BoardSlice.scraping()) showLabel("Gut it first - hold the mouse and drag to pull the guts out", 0xFFE0C080); return true; }
            if (fishStep == 4) { if (!BoardSlice.scraping()) showLabel("Hold the mouse and drag to slide the fillet off", 0xFFE0C080); return true; }
            if (fishStep == 5) { showLabel("Chop on the line", 0xFFE0C080); return true; }
            if (fishStep == 6 || fishStep == 7) return true;
            if (fishStep == 2) { fChopAge.setFloat(board, 0.0F); return true; }    // (the knife comes down: our cut, not the board's)
            if (mark < 0) return false;                                              // (a miss: the board's own little tap)
            long now = System.nanoTime();
            // the rhythm: chops coming steadily and quick (not mashed) build it up
            float gap = lastChopNs == 0L ? 99.0F : (now - lastChopNs) / 1.0e9F;
            combo = gap > 0.10F && gap < 0.62F ? combo + 1 : 1;
            lastChopNs = now;
            if (combo >= 2) {
                sfx("block.wood.hit", 0.16F, 1.25F + 0.10F * Math.min(6, combo));
                if (combo >= 3) showLabel("x" + combo, 0xFFF2D18A);
            }
            ItemStack knife = Minecraft.m_91087_().f_91074_.f_36096_.m_142621_();
            int need = com.handsonextras.KnifeWear.extraChops(knife);
            Object item = fShown.get(board);
            if (mark != glMark || item != glItem) { glMark = mark; glItem = item; glCount = 0; }
            if (glCount < need) {                                                    // dull: it glances off
                glCount++;
                fChopAge.setFloat(board, 0.0F);                                      // (the knife still comes down)
                sfx("block.wood.hit", 0.45F, 0.65F); sfx("entity.player.attack.weak", 0.4F, 0.8F);
                showLabel(need >= 2 ? "Very dull knife - chop again" : "Dull knife - chop again", 0xFFE0A060);
                return true;
            }
            glCount = 0; glMark = -1;
            if (need > 0) sfx("block.wood.hit", 0.3F, 0.6F);                       // (even the cut that goes through sounds blunt)
            finishPending = true; finishItem = item; finishNs = now;
            try { BoardJuice.cut(board, s, item instanceof ItemStack it ? it : ItemStack.f_41583_); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return false;
    }

    /** (after, every frame at the board) the juice on the board; the rhythm running out; the finishing cut. */
    private static void juiceAndCombo(Object board, StationView s, long now) {
        try { BoardJuice.frame(board, s); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (combo > 0 && lastChopNs != 0L && now - lastChopNs > 800_000_000L) combo = 0;
        if (!finishPending) return;
        try {
            if (now - finishNs > 900_000_000L) { finishPending = false; return; }
            if (mNextMark2 == null) { mNextMark2 = board.getClass().getDeclaredMethod("nextMark", StationView.class); mNextMark2.setAccessible(true); }
            Object item = fShown == null ? null : fShown.get(board);
            int next = (Integer) mNextMark2.invoke(board, s);
            if (next < 0 || item != finishItem) {                                    // that was the last cut
                finishPending = false;
                if (combo >= 3) {
                    sfx("entity.experience_orb.pickup", 0.35F, 1.5F); sfx("block.amethyst_block.chime", 0.8F, 1.3F); sfx("entity.player.attack.crit", 0.35F, 1.4F);
                    showLabel("x" + combo + " - clean cuts!", 0xFF9FE870);
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); finishPending = false; }
    }

    static void say(String text, int color) { showLabel(text, color); }
    private static void showLabel(String text, int color) { label = text; labelColor = color; labelT = 0.0F; }

    /** (drawHeld) the little label by your hand: the combo count, or "dull knife". */
    private static void drawLabel(GuiGraphics g, Minecraft mc, float x, float y, float dt) {
        labelT += dt;
        if (labelT > 0.9F || label.isEmpty()) return;
        float a = labelT < 0.6F ? 1.0F : 1.0F - (labelT - 0.6F) / 0.3F;
        int al = Math.max(8, Math.min(255, Math.round(a * 255.0F)));
        int w = mc.f_91062_.m_92895_(label);
        PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, -labelT * 14.0F, 650.0F);                               // (drifting up)
        g.m_280056_(mc.f_91062_, label, Math.round(x - w / 2.0F), Math.round(y), (al << 24) | (labelColor & 0xFFFFFF), true);
        ps.m_85849_();
    }
    private static long labelNs;

    private static float[] rot(float x, float y, double a, float s) {
        return new float[]{(float) (x * Math.cos(a) - y * Math.sin(a)) * s, (float) (x * Math.sin(a) + y * Math.cos(a)) * s};
    }

    /** An item drawn along a line, its sprite's bottom-left (handle) to top-right (tip). */
    private static void drawAlong(GuiGraphics g, ItemStack it, float x0, float y0, float x1, float y1, float z) {
        float vx = x1 - x0, vy = y1 - y0, len = (float) Math.hypot(vx, vy);
        if (len < 2.0F) return;
        float ang = (float) Math.atan2(vy, vx) - (float) Math.atan2(-11.0, 11.0);
        float sc = len / 15.556F;
        PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(x0, y0, z);
        ps.m_252781_(new Quaternionf().rotationZ(ang));
        ps.m_85841_(sc, sc, 1.0F);
        ps.m_252880_(-2.5F, -13.5F, 0.0F);
        g.m_280480_(it, 0, 0);
        ps.m_85849_();
    }

    private static void start(int k) { trick = k; t = 0.0F; caught = false; sounded = false; fumble = false; fumbleStep = 0; }

    private static java.lang.reflect.Method mTool;
    private static boolean gateSaid;
    /**
     * (the board's chop, and its tool strokes) Hands-On cuts with a knife from anywhere in your inventory; here you have
     * to be holding it (take it out of your bag). True = not holding one, so no cut (and a hint).
     */
    public static boolean needsKnifeInHand(Object board, StationView s) {
        try {
            if (holdingKnife()) return false;
            if (mTool == null) { mTool = board.getClass().getDeclaredMethod("tool", StationView.class); mTool.setAccessible(true); }
            Object t = ((java.util.Optional<?>) mTool.invoke(board, s)).orElse(null);
            ItemStack carried = Minecraft.m_91087_().f_91074_.f_36096_.m_142621_();
            boolean bare = carried == null || carried.m_41619_();
            boolean knifeTool = t instanceof ItemStack ts && com.handsonextras.KnifeWear.isKnife(ts);
            if (!knifeTool) return false;                                      // (other tools: as Hands-On does)
            if (!gateSaid) { gateSaid = true; com.handsonextras.HO.warn("knife gate: no knife in hand, cut stopped"); }
            st = s;
            if (labelT > 0.8F || !label.startsWith("Grab")) { showLabel("Grab a knife from your bag", 0xFFF2D18A); sfx("block.wood.hit", 0.2F, 1.6F); }
            com.handsonextras.HO.debug("[HOD-KNIFE] no knife in hand: no cut");
            return true;
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    static boolean isKnifeHeld() { return holdingKnife(); }
    private static boolean holdingKnife() {
        try {
            ItemStack c = Minecraft.m_91087_().f_91074_.f_36096_.m_142621_();
            if (c == null || c.m_41619_()) return false;
            ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(c.m_41720_());
            return k != null && (k.m_135815_().contains("knife") || k.m_135815_().contains("cleaver"));
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    private static boolean secret() {
        try { return HandCursor.secretBusy(); } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    private static float smooth(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x * x * (3.0F - 2.0F * x); }

    private static void sfx(String id, float vol, float pitch) {
        if (st == null) return;
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.m_262824_(new ResourceLocation("minecraft", id));
            st.playSound(e, null, vol, pitch * (0.95F + R.nextFloat() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
}
