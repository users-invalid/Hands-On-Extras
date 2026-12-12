package com.handsonextras.client;

import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * A secret: at the cutting board, holding an egg over the board, press R. Your right hand smashes the egg to dust on
 * the board (three hits), scrapes the dust into a line, and you lean in and snort it. Just a show: nothing in the
 * world or your inventory changes.
 */
public final class BoardEgg {
    private BoardEgg() { }

    private static boolean on, rWas;
    private static float t;
    private static long lastNs;
    private static StationView st;
    private static ItemStack egg = ItemStack.f_41583_;
    private static final Random R = new Random();

    // the board, on the screen: screen = o + ax * (x - 8) + az * (z - 8) (board px around its middle)
    private static float ox, oy, axx, axy, azx, azy, pxPerPx = 4.0F;
    private static final float BX = 8.0F, BZ = 8.0F, BY = 1.02F;

    // the dust: board positions (pile and line), shown or snorted
    private static final int N = 110;
    private static final float[] pileX = new float[N], pileZ = new float[N], lineX = new float[N], lineZ = new float[N];
    private static final int[] grainCol = new int[N];
    private static final float[] grainSize = new float[N];
    private static final List<float[]> bits = new ArrayList<>();   // flying shell/dust: x, y, vx, vy, age, life, size, colour
    private static boolean[] hitDone = new boolean[3];
    private static boolean sc1, sc2, sc3, sn1, sn2, sn3, boom;

    private static final float[] HIT = {0.40F, 0.82F, 1.24F};
    // after the smash: your left arm comes up; your right hand scoops the pile, sprinkles it on your forearm and
    // scrapes it into a line; you snort it off your arm
    private static final float T_ARM_UP0 = 1.3F, T_ARM_UP1 = 1.85F, T_SCOOP = 1.85F, T_GRABBED = 2.1F, T_OVER = 2.5F,
            T_SPRINKLE1 = 2.95F, T_LINE0 = 3.0F, T_LINE1 = 3.9F, T_AWAY = 4.25F, T_SNORT0 = 4.45F, T_SNORT1 = 5.85F,
            T_ARM_DOWN0 = 6.1F, T_ARM_DOWN1 = 6.6F, T_BACK = 7.6F, T_END = 8.0F;
    // the forearm: grains at a (0 the wrist .. 1 toward the elbow) and b (across, -1..1)
    private static final float[] patchA = new float[N], patchB = new float[N], lineA = new float[N], lineB = new float[N];
    private static boolean eggUsed;
    private static final float ARM_MID = 0.42F;   // the middle of the line on your forearm (0 the hand, 1 the elbow)

    private static float startMX, startMY;
    /** Running right now (and only if it's really being shown: never stuck on, blocking your clicks). */
    static boolean active() {
        if (!on) return false;
        if (System.nanoTime() - lastNs > 300_000_000L || t > T_END + 0.5F) { stop(); return false; }
        return true;
    }
    /** Where your mouse was when it started (it's held there till the end, and your hand comes back to it). */
    static float startX() { return startMX; }
    static float startY() { return startMY; }

    private static boolean isEgg(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try {
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null) return false;
            String p = k.m_135815_();
            if (p.equals("egg")) return true;
            if (!p.contains("egg")) return false;
            for (String no : new String[]{"spawn", "fried", "cooked", "boiled", "scrambled", "plant", "nog", "roll", "salad",
                    "sandwich", "toast", "benedict", "omelet", "omelette", "_eggs", "deviled", "poached", "custard"})
                if (p.contains(no)) return false;
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** (HandCursor, at the board, each frame) watch for R; run the show. */
    static void frame(StationView s, Minecraft mc, float mouseX, float mouseY, float W, float H) {
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        long win = mc.m_91268_().m_85439_();
        boolean r = GLFW.glfwGetKey(win, 80) == 1;   // (P)
        boolean pressed = r && !rWas;
        rWas = r;
        if (!on) {
            if (!pressed) return;
            try { if (BoardStick.active() || BoardSandwich.active() || BoardKelp.active()) return; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            ItemStack c;
            try { c = mc.f_91074_.f_36096_.m_142621_(); } catch (Throwable e) { com.handsonextras.HO.oops(e); return; }
            if (!isEgg(c)) return;
            if (!overBoard(s, mouseX / W, mouseY / H)) return;
            start(s, c, W, H);
            startMX = mouseX; startMY = mouseY;
        }
        if (s != st) { stop(); return; }
        t += dt;
        hideHeld(s);
        float prev = t - dt;
        // the smash: three hits
        for (int i = 0; i < 3; i++) if (!hitDone[i] && t >= HIT[i]) { hitDone[i] = true; hit(i); }
        if (!eggUsed && hitDone[2]) { eggUsed = true; useEgg(s); }
        // the scrape: grains slide from the pile into a line
        if (!sc1 && t >= T_GRABBED - 0.05F) { sc1 = true; sfx("block.sand.hit", 0.9F, 1.3F); }
        if (!sc2 && t >= T_OVER + 0.05F) { sc2 = true; sfx("block.sand.fall", 0.8F, 1.5F); }
        if (!sc3 && t >= T_LINE0 + 0.2F) { sc3 = true; sfx("block.sand.step", 0.8F, 1.4F); }
        // the snort
        if (!sn1 && t >= T_SNORT0 + 0.02F) { sn1 = true; sfx("entity.sniffer.sniffing", 1.3F, 1.9F); }
        if (!sn2 && t >= T_SNORT0 + 0.55F) { sn2 = true; sfx("entity.fox.sniff", 1.2F, 1.5F); }
        if (!sn3 && t >= T_SNORT0 + 0.95F) { sn3 = true; sfx("entity.fox.sniff", 1.3F, 1.75F); }
        if (!boom && t >= T_SNORT1) {
            boom = true;
            sfx("entity.firework_rocket.twinkle", 1.2F, 1.0F);
            sfx("entity.player.levelup", 0.7F, 1.6F);
        }
        if (t >= T_END) stop();
    }

    /** What you're holding stays out of sight while it plays: the held piece and the board's ghost of where it'd land. */
    private static void hideHeld(StationView s) {
        try { s.setCarriedHidden(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        s.node("lift").ifPresent(n -> n.setVisible(false));
        for (int i = 0; i < 9; i++) s.node("lift_" + i).ifPresent(n -> n.setVisible(false));
    }

    private static boolean overBoard(StationView s, float u, float v) {
        try {
            Optional<Vector3f> p = s.screenOn(u, v, BY);
            if (p.isEmpty()) return false;
            return p.get().x > 1.5F && p.get().x < 14.5F && p.get().z > 1.5F && p.get().z < 14.5F;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static void start(StationView s, ItemStack c, float W, float H) {
        float[] o = null, px = null, pz = null;
        for (int i = 0; i < 5; i++) {
            o = HandCursor.screenOfSceneKey(s, "eggO", BX, BY, BZ);
            px = HandCursor.screenOfSceneKey(s, "eggX", BX + 4.0F, BY, BZ);
            pz = HandCursor.screenOfSceneKey(s, "eggZ", BX, BY, BZ + 4.0F);
        }
        if (o == null || px == null || pz == null) return;
        ox = o[0]; oy = o[1];
        axx = (px[0] - o[0]) / 4.0F; axy = (px[1] - o[1]) / 4.0F;
        azx = (pz[0] - o[0]) / 4.0F; azy = (pz[1] - o[1]) / 4.0F;
        pxPerPx = (float) Math.max(1.0, Math.hypot(axx, axy));
        // which way runs across your view (the line goes left to right on screen)
        boolean xAcross = Math.abs(axx) >= Math.abs(azx);
        for (int i = 0; i < N; i++) {
            double a = R.nextDouble() * Math.PI * 2.0, rr = Math.sqrt(R.nextDouble()) * 1.3;
            pileX[i] = (float) (Math.cos(a) * rr); pileZ[i] = (float) (Math.sin(a) * rr * 0.8);
            float along = -3.2F + 6.4F * (i / (float) (N - 1)) + (R.nextFloat() - 0.5F) * 0.15F;
            float across = (R.nextFloat() - 0.5F) * 0.32F;
            if (xAcross) { lineX[i] = along * Math.signum(axx == 0 ? 1 : axx); lineZ[i] = across + 0.6F; }
            else { lineZ[i] = along * Math.signum(azx == 0 ? 1 : azx); lineX[i] = across; }
            int base = R.nextFloat() < 0.18F ? 0xE8D6B8 : (R.nextFloat() < 0.5F ? 0xF4F1EA : 0xFFFFFF);
            grainCol[i] = base;
            grainSize[i] = 0.18F + R.nextFloat() * 0.16F;
        }
        // keep the line in left-to-right order on screen (so the snort runs along it)
        sortLine();
        // on your arm: the very same line as it was on the board (its length, width and grains), laid along the forearm
        float len = Math.max(36.0F, H * 0.17F) * 3.0F, acrossPx = Math.max(36.0F, H * 0.17F) * 0.30F;
        for (int i = 0; i < N; i++) {
            patchA[i] = ARM_MID + pileX[i] * pxPerPx / len; patchB[i] = pileZ[i] * pxPerPx / acrossPx;
            float along = -3.2F + 6.4F * (i / (float) (N - 1)) + (R.nextFloat() - 0.5F) * 0.15F;   // in order: wrist to elbow
            lineA[i] = ARM_MID + along * pxPerPx / len;
            lineB[i] = (R.nextFloat() - 0.5F) * 0.32F * pxPerPx / acrossPx;
        }
        eggUsed = false;
        bits.clear();
        hitDone = new boolean[3];
        sc1 = sc2 = sc3 = sn1 = sn2 = sn3 = boom = false;
        t = 0.0F; st = s; egg = c.m_41777_(); on = true;
        try { s.setCarriedHidden(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        com.handsonextras.HO.debug("[HOD-EGG] ...you didn't see anything");
    }

    private static void sortLine() {
        Integer[] idx = new Integer[N];
        for (int i = 0; i < N; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (a, b) -> Float.compare(scrX(lineX[a], lineZ[a]), scrX(lineX[b], lineZ[b])));
        float[] lx = new float[N], lz = new float[N];
        for (int i = 0; i < N; i++) { lx[i] = lineX[idx[i]]; lz[i] = lineZ[idx[i]]; }
        System.arraycopy(lx, 0, lineX, 0, N); System.arraycopy(lz, 0, lineZ, 0, N);
    }
    private static float scrX(float x, float z) { return ox + axx * x + azx * z; }
    private static float scrY(float x, float z) { return oy + axy * x + azy * z; }

    private static void stop() {
        if (on && st != null) try { st.setCarriedHidden(false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        on = false; st = null; bits.clear();
    }

    private static void hit(int i) {
        sfx(i < 2 ? "entity.turtle.egg_crack" : "entity.turtle.egg_break", 1.3F, 1.1F - 0.1F * i);
        sfx("block.sand.break", 0.8F + 0.3F * i, 1.2F);
        if (i == 2) sfx("entity.player.attack.strong", 0.7F, 1.3F);
        float x = ox, y = oy;
        for (int k = 0; k < 14 + 10 * i; k++) {
            double a = Math.PI + R.nextDouble() * Math.PI;
            float sp = 50.0F + R.nextFloat() * (110.0F + 50.0F * i);
            int c = R.nextFloat() < 0.3F ? 0xE8D6B8 : 0xFAF8F2;
            bits.add(new float[]{x + (R.nextFloat() - 0.5F) * 10.0F, y, (float) Math.cos(a) * sp * 1.3F, (float) Math.sin(a) * sp - 40.0F,
                    0.0F, 0.4F + R.nextFloat() * 0.4F, Math.max(1.0F, pxPerPx * (0.2F + R.nextFloat() * 0.25F)), Float.intBitsToFloat(c)});
        }
    }

    /** A grain on your arm: sized to the arm, not the board. */
    private static void armGrain(GuiGraphics g, float sx, float sy, int i, float H) {
        int w = Math.max(1, Math.round(grainSize[i] * pxPerPx));      // (as big as they were on the board)
        int x0 = Math.round(sx - w / 2.0F), y0 = Math.round(sy - w / 2.0F);
        g.m_280509_(x0, y0, x0 + w, y0 + w, 0xFF000000 | grainCol[i]);
    }
    private static void grain(GuiGraphics g, float sx, float sy, int i) {
        int w = Math.max(1, Math.round(grainSize[i] * pxPerPx));
        int x0 = Math.round(sx - w / 2.0F), y0 = Math.round(sy - w / 2.0F);
        g.m_280509_(x0, y0, x0 + w, y0 + w, 0xFF000000 | grainCol[i]);
    }
    private static float smooth(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x * x * (3.0F - 2.0F * x); }

    /**
     * (HandCursor) where your right hand is during the show ({x, y, grip}), or null when it's yours. It's taken from
     * the mouse at the start and given back at the end.
     */
    static float[] hand(float mx, float my, float W, float H) {
        if (!on) return null;
        float baseX = ox + W * 0.01F, baseY = oy - H * 0.035F;      // the fist just over the middle of the board
        float upY = baseY - H * 0.15F;
        float x = baseX, y = baseY, grip = 1.0F;
        if (t < HIT[2] + 0.05F) {
            // up, and down hard -- three times
            int i = t < HIT[0] + 0.05F ? 0 : t < HIT[1] + 0.05F ? 1 : 2;
            float t0 = i == 0 ? 0.0F : HIT[i - 1] + 0.05F, hitT = HIT[i];
            float raiseEnd = hitT - 0.09F;
            if (t < raiseEnd) { float k = smooth((t - t0) / (raiseEnd - t0)); y = baseY + (upY - baseY) * k; }
            else { float k = (t - raiseEnd) / 0.09F; k = Math.min(1.0F, k * k); y = upY + (baseY - upY) * k; }
            if (i == 0 && t < raiseEnd) {                             // (from wherever you held it)
                float k = smooth(t / raiseEnd);
                x = mx + (baseX - mx) * k; y = my + (y - my) * k;
            }
            x += (float) Math.sin(t * 60.0) * (t > hitT - 0.02F && t < hitT + 0.08F ? 2.0F : 0.0F);
        } else if (t < T_SCOOP) {                                     // open your hand
            grip = 1.0F - smooth((t - HIT[2] - 0.05F) / 0.3F) * 0.9F;
        } else if (t < T_GRABBED) {                                   // scoop the pile up
            float k = smooth((t - T_SCOOP) / (T_GRABBED - T_SCOOP));
            y = baseY + H * 0.015F * (float) Math.sin(k * Math.PI); grip = 0.1F + 0.9F * k;
        } else if (t < T_OVER) {                                      // over to your arm
            float k = smooth((t - T_GRABBED) / (T_OVER - T_GRABBED));
            float[] p = armPoint(0.42F, 0.0F, W, H);
            float tx = p[0] + W * 0.02F, ty = p[1] - H * 0.07F;
            x = baseX + (tx - baseX) * k; y = baseY + (ty - baseY) * k; grip = 1.0F;
        } else if (t < T_LINE0) {                                     // sprinkle it on
            float[] p = armPoint(0.42F, 0.0F, W, H);
            x = p[0] + W * 0.02F + (float) Math.sin(t * 50.0) * 2.0F; y = p[1] - H * 0.07F; grip = 0.7F;
        } else if (t < T_LINE1) {                                     // the edge of your hand: scrape it into a line
            float k = (t - T_LINE0) / (T_LINE1 - T_LINE0);
            float a = ARM_MID + 0.5F * (lineA[N - 1] - lineA[0]) * (float) Math.sin(k * Math.PI * 2.5);
            float[] p = armPoint(a, 0.0F, W, H);
            x = p[0] + W * 0.012F; y = p[1] - H * 0.018F; grip = 0.1F;
        } else if (t < T_BACK) {                                      // out of the way while you lean in
            float k = smooth((t - T_LINE1) / (T_AWAY - T_LINE1));
            float[] p = armPoint(ARM_MID + 0.5F * (lineA[N - 1] - lineA[0]) * (float) Math.sin(Math.PI * 2.5), 0.0F, W, H);
            float sx = p[0] + W * 0.012F, sy = p[1] - H * 0.018F;
            float[] off = offAlong(sx, sy, W * 0.92F, H + 30.0F);       // back along the arm (past the shoulder it flipped round)
            x = sx + (off[0] - sx) * k; y = sy + (off[1] - sy) * k; grip = 0.6F;
        } else {                                                      // and back to your mouse
            float k = smooth((t - T_BACK) / (T_END - T_BACK));
            float[] off = offAlong(mx, my, W * 0.92F, H + 30.0F);       // up its own line to your mouse
            x = off[0] + (mx - off[0]) * k; y = off[1] + (my - off[1]) * k; grip = 1.0F;
        }
        return new float[]{x, y, grip};
    }
    /** Your left hand (the fingertips), raised across in front of you for the line, or null when it's down. */
    private static float[] leftHand(float W, float H) {
        float rx = W * 0.60F, ry = H * 0.58F;                         // up in front of your face
        float k;
        if (t < T_ARM_UP0 || t > T_ARM_DOWN1) return null;
        if (t < T_ARM_UP1) k = smooth((t - T_ARM_UP0) / (T_ARM_UP1 - T_ARM_UP0));
        else if (t < T_ARM_DOWN0) k = 1.0F;
        else k = 1.0F - smooth((t - T_ARM_DOWN0) / (T_ARM_DOWN1 - T_ARM_DOWN0));
        float lean = t < T_SNORT0 ? 0.0F : t < T_SNORT1 ? smooth((t - T_SNORT0) / 0.4F) : 1.0F - smooth((t - T_SNORT1) / 0.25F);
        ry -= lean * H * 0.16F;                                       // brought right up to your nose as you lean in
        rx -= lean * W * 0.08F;
        // as you snort, the arm slides along under your nose: the bit being snorted stays right in front of you,
        // and you go down the line from the wrist toward the elbow
        if (t >= T_SNORT0) {
            float p = Math.max(0.0F, Math.min(1.0F, (t - T_SNORT0) / (T_SNORT1 - T_SNORT0)));
            float sx = W * 0.08F, sy = H + 30.0F;                      // (the shoulder)
            float dx = sx - rx, dy = sy - ry, d = (float) Math.max(1.0, Math.hypot(dx, dy));
            float len = Math.max(36.0F, H * 0.17F) * 3.0F;
            float slide = len * (lineA[N - 1] - lineA[0]) * p;        // the line's length along the arm
            rx -= dx / d * slide; ry -= dy / d * slide;
        }
        float[] off = offAlong(rx, ry, W * 0.08F, H + 30.0F);        // in and out along its own line (never flipping round)
        return new float[]{off[0] + (rx - off[0]) * k, off[1] + (ry - off[1]) * k};
    }
    /** Just short of the shoulder on the line from it to (x, y): the hand there is off the screen, the arm still facing the same way. */
    private static float[] offAlong(float x, float y, float shX, float shY) {
        return new float[]{shX + (x - shX) * 0.04F, shY + (y - shY) * 0.04F};
    }
    /** A point on your left forearm (a: 0 at the hand .. 1 toward the elbow, b: across, -1..1), on the screen. */
    private static float[] armPoint(float a, float b, float W, float H) {
        float[] h = leftHand(W, H);
        if (h == null) h = new float[]{W * 0.60F, H * 0.58F};
        float sx = W * 0.08F, sy = H + 30.0F;                         // the left shoulder (as HandCursor's arm)
        float dx = sx - h[0], dy = sy - h[1], d = (float) Math.max(1.0, Math.hypot(dx, dy));
        float ux = dx / d, uy = dy / d, vx = -uy, vy = ux;
        float fullW = Math.max(36.0F, H * 0.17F), len = fullW * 3.0F;
        float along = len * a, across = fullW * 0.30F * b;
        return new float[]{h[0] + ux * along + vx * across, h[1] + uy * along + vy * across};
    }

    private static void useEgg(StationView s) {
        com.handsonextras.forge.PackReach.useEgg();          // the server takes it and tells you (no guessing here)
    }


    /** (HandCursor) the dust, the bits flying and the egg in your fist: under your arm. */
    static void drawUnder(GuiGraphics g, float handX, float handY, float H) {
        if (!on) return;
        long now = System.nanoTime();
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 330.0F);
        // the pile on the board, growing with each hit, until it's scooped up
        int shown = !hitDone[0] ? 0 : !hitDone[1] ? N / 3 : !hitDone[2] ? (2 * N) / 3 : N;
        if (t < T_GRABBED) {
            float gather = t < T_SCOOP ? 0.0F : smooth((t - T_SCOOP) / (T_GRABBED - T_SCOOP));
            for (int i = 0; i < shown; i++) {
                float bx = pileX[i] * (1.0F - gather), bz = pileZ[i] * (1.0F - gather);
                grain(g, scrX(bx, bz), scrY(bx, bz), i);
            }
        }
        ps.m_85849_();
        // your left arm up across in front of you, the dust on it
        float W = g.m_280182_();
        float[] lh = leftHand(W, H);
        if (lh != null) {
            HandCursor.leftArm(g, Minecraft.m_91087_(), lh[0], lh[1], 0.0F, 0.85F);
            ps.m_85836_();
            ps.m_252880_(0.0F, 0.0F, 440.0F);                         // on top of the arm (the arm's thick: at its own depth it hid the dust)
            if (t >= T_OVER) {
                float lk = t < T_LINE0 ? 0.0F : smooth((t - T_LINE0) / (T_LINE1 - T_LINE0 - 0.15F));
                float snorted = t < T_SNORT0 ? -1.0F : (t - T_SNORT0) / (T_SNORT1 - T_SNORT0) * N;   // wrist to elbow
                float[] fist = {handX - W * 0.01F, handY + H * 0.02F};
                for (int i = 0; i < N; i++) {
                    if (i < snorted) continue;
                    float drop = smooth((t - T_OVER - (i / (float) N) * (T_SPRINKLE1 - T_OVER - 0.12F)) / 0.12F);   // falling from your fist
                    if (drop <= 0.0F) continue;
                    float a = patchA[i] + (lineA[i] - patchA[i]) * lk, bb = patchB[i] + (lineB[i] - patchB[i]) * lk;
                    float[] p = armPoint(a, bb, W, H);
                    float sx = fist[0] + (p[0] - fist[0]) * drop, sy = fist[1] + (p[1] - fist[1]) * drop;
                    if (snorted >= 0 && i < snorted + 5) sy -= (1.0F - (i - snorted) / 5.0F) * H * 0.012F;   // lifting as they go
                    armGrain(g, sx, sy, i, H);
                }
            }
            ps.m_85849_();
        }
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 330.0F);
        // the shell and dust flying from the hits
        float dt = 0.016F;
        for (java.util.Iterator<float[]> it = bits.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            c[4] += dt;
            if (c[4] >= c[5]) { it.remove(); continue; }
            c[3] += 520.0F * dt; c[0] += c[2] * dt; c[1] += c[3] * dt; c[2] *= 0.97F;
            float a = 1.0F - Math.max(0.0F, (c[4] - c[5] * 0.6F) / (c[5] * 0.4F));
            int col = (Math.round(a * 255.0F) << 24) | (Float.floatToRawIntBits(c[7]) & 0xFFFFFF);
            int x = Math.round(c[0]), y = Math.round(c[1]), w = Math.max(1, Math.round(c[6]));
            g.m_280509_(x, y, x + w, y + w, col);
        }
        ps.m_85849_();
        // the egg in your fist, smaller with each hit, gone after the third
        if (t < HIT[2] && !egg.m_41619_()) {
            float size = H * 0.13F * (hitDone[1] ? 0.55F : hitDone[0] ? 0.8F : 1.0F);
            ps.m_85836_();
            ps.m_252880_(handX - size * 0.12F, handY - size * 0.30F, 150.0F);
            ps.m_85841_(size / 16.0F, size / 16.0F, 1.0F);
            ps.m_252880_(-8.0F, -8.0F, 0.0F);
            g.m_280480_(egg, 0, 0);
            ps.m_85849_();
        }
    }

    /** (HandCursor) over everything: leaning in (dark edges), then the rush (a white flash, colours swimming). */
    static void drawOver(GuiGraphics g, float W, float H) {
        if (!on) return;
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 600.0F);
        // leaning in
        float lean = t < T_AWAY ? 0.0F : t < T_SNORT1 ? smooth((t - T_AWAY) / 0.5F) : 1.0F - smooth((t - T_SNORT1) / 0.6F);
        if (lean > 0.01F) vignette(g, W, H, lean * 0.75F);
        // the rush
        if (t >= T_SNORT1) {
            float k = t - T_SNORT1;
            float flash = Math.max(0.0F, 1.0F - k / 0.7F);
            if (flash > 0.0F) g.m_280509_(0, 0, Math.round(W), Math.round(H), (Math.round(flash * 0.85F * 255.0F) << 24) | 0xFFFFFF);
            float swim = Math.max(0.0F, 1.0F - Math.max(0.0F, k - 1.2F) / 1.2F);
            if (swim > 0.0F) {
                float hue = (k * 0.9F) % 1.0F;
                int rgb = hueRgb(hue);
                float pulse = 0.10F + 0.06F * (float) Math.sin(k * 9.0);
                g.m_280509_(0, 0, Math.round(W), Math.round(H), (Math.round(swim * pulse * 255.0F) << 24) | rgb);
            }
        }
        ps.m_85849_();
    }
    private static int hueRgb(float h) {
        float r = Math.abs(h * 6.0F - 3.0F) - 1.0F, g = 2.0F - Math.abs(h * 6.0F - 2.0F), b = 2.0F - Math.abs(h * 6.0F - 4.0F);
        r = Math.max(0.0F, Math.min(1.0F, r)) * 0.8F + 0.2F; g = Math.max(0.0F, Math.min(1.0F, g)) * 0.8F + 0.2F; b = Math.max(0.0F, Math.min(1.0F, b)) * 0.8F + 0.2F;
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
    }
    /** (HandCursor) not at the board any more: the show's over. */
    static void away() { if (on) stop(); }

    private static void vignette(GuiGraphics g, float W, float H, float a) {
        int steps = 14;
        float m = Math.min(W, H) * 0.028F;
        for (int i = 0; i < steps; i++) {
            float f = 1.0F - i / (float) steps;
            int al = Math.round(a * f * f * 0.35F * 255.0F);
            if (al <= 0) continue;
            int c = al << 24;
            int in = Math.round(i * m), in2 = Math.round((i + 1) * m);
            int w = Math.round(W), h = Math.round(H);
            g.m_280509_(in, in, w - in, in2, c);            // top
            g.m_280509_(in, h - in2, w - in, h - in, c);    // bottom
            g.m_280509_(in, in2, in2, h - in2, c);          // left
            g.m_280509_(w - in2, in2, w - in, h - in2, c);  // right
        }
    }

    private static void sfx(String id, float vol, float pitch) {
        if (st == null) return;
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.m_262824_(new ResourceLocation("minecraft", id));
            st.playSound(e, null, Math.max(0.03F, vol * 0.55F), pitch * (0.95F + R.nextFloat() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
}
