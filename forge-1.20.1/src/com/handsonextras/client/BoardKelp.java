package com.handsonextras.client;

import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Another secret, like the egg: at the cutting board, holding kelp (or dried kelp, or seaweed) over the board, press
 * R. Your right hand grinds it up on the board, your left lays a kelp sheet down, you fill it, roll it up, light it
 * and smoke it. The kelp is used up (on the server); nothing else changes.
 */
public final class BoardKelp {
    private BoardKelp() { }

    private static boolean on, rWas;
    private static float t, startMX, startMY;
    private static long lastNs;
    private static StationView st;
    private static ItemStack kelp = ItemStack.f_41583_;
    private static final Random R = new Random();
    private static final ItemStack FLINT = flint();
    private static ItemStack flint() {
        try { return new ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "flint_and_steel"))); }
        catch (Throwable e) { com.handsonextras.HO.oops(e); return ItemStack.f_41583_; }
    }

    // the board on the screen: screen = o + ax * x + az * z (board px from its middle)
    private static float ox, oy, axx, axy, azx, azy, pxPerPx = 4.0F;
    private static final float BX = 8.0F, BZ = 8.0F, BY = 1.02F;

    // the pile (left of the middle) and the sheet (right of it), in board px from the middle
    private static final float PILE_X = -2.6F, PILE_Z = 0.2F, SHEET_X = 1.9F, SHEET_Z = 0.3F, SHEET_L = 4.6F, SHEET_W = 2.7F;
    private static final int N = 90;
    private static final float[] pX = new float[N], pZ = new float[N], fillX = new float[N], fillZ = new float[N];
    private static final int[] fCol = new int[N];
    private static final List<float[]> smoke = new ArrayList<>();   // x, y, vx, vy, age, life, size, grey
    private static final List<float[]> bits = new ArrayList<>();    // flakes / sparks flying: x, y, vx, vy, age, life, size, colour
    private static boolean used, sheetSnd, scoopSnd, rollSnd, pickSnd, lit, in1, out1, in2, out2;
    private static float nextGrind;

    // the timeline
    private static final float T_IN = 0.35F, T_CRUSH1 = 2.0F, T_SHEET1 = 2.6F, T_SCOOP1 = 3.6F, T_ROLL1 = 4.8F,
            T_PICK1 = 5.3F, T_LIGHT0 = 5.3F, T_SPARK = 5.85F, T_LIGHT1 = 6.25F, T_MOUTH1 = 6.7F,
            T_IN1 = 6.75F, T_OUT1 = 7.9F, T_IN2 = 8.6F, T_OUT2 = 9.6F, T_LOWER0 = 10.4F, T_LOWER1 = 10.9F, T_END = 11.4F;

    static boolean active() {
        if (!on) return false;
        if (System.nanoTime() - lastNs > 300_000_000L || t > T_END + 0.5F) { stop(); return false; }
        return true;
    }
    static float startX() { return startMX; }
    static float startY() { return startMY; }
    static void away() { if (on) stop(); }

    static boolean isKelp(ItemStack s) { return com.handsonextras.station.TakeOne.isKelp(s); }

    /** (HandCursor, at the board, each frame) watch for R; run the show. */
    static void frame(StationView s, Minecraft mc, float mouseX, float mouseY, float W, float H) {
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        boolean r = GLFW.glfwGetKey(mc.m_91268_().m_85439_(), 80) == 1;   // (P)
        boolean pressed = r && !rWas;
        rWas = r;
        if (!on) {
            if (!pressed) return;
            try { if (BoardStick.active() || BoardSandwich.active() || BoardEgg.active()) return; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            ItemStack c;
            try { c = mc.f_91074_.f_36096_.m_142621_(); } catch (Throwable e) { com.handsonextras.HO.oops(e); return; }
            if (!isKelp(c)) return;
            if (!overBoard(s, mouseX / W, mouseY / H)) return;
            if (!start(s, c)) return;
            startMX = mouseX; startMY = mouseY;
        }
        if (s != st) { stop(); return; }
        t += dt;
        hideHeld(s);
        // the sounds, as things happen
        if (t > T_IN && t < T_CRUSH1 && t >= nextGrind) {
            nextGrind = t + 0.32F;
            sfx(R.nextBoolean() ? "block.grass.break" : "block.moss.step", 0.8F, 1.3F + R.nextFloat() * 0.3F);
            for (int k = 0; k < 4; k++) flake(scrX(PILE_X, PILE_Z), scrY(PILE_X, PILE_Z));
        }
        if (!used && t >= T_CRUSH1 - 0.2F) { used = true; com.handsonextras.forge.PackReach.useHeld(1); }
        if (!sheetSnd && t >= T_SHEET1 - 0.15F) { sheetSnd = true; sfx("item.book.page_turn", 0.9F, 0.8F); }
        if (!scoopSnd && t >= T_SHEET1 + 0.35F) { scoopSnd = true; sfx("block.grass.step", 0.8F, 1.5F); }
        if (!rollSnd && t >= T_SCOOP1 + 0.2F) { rollSnd = true; sfx("item.book.page_turn", 0.8F, 1.3F); sfx("block.wool.step", 0.6F, 1.4F); }
        if (!pickSnd && t >= T_ROLL1 + 0.1F) { pickSnd = true; HandCursor.playPickup(s); }
        if (!lit && t >= T_SPARK) { lit = true; sfx("item.flintandsteel.use", 1.0F, 1.0F); sfx("item.firecharge.use", 0.25F, 1.8F); }
        if (!in1 && t >= T_IN1) { in1 = true; sfx("block.fire.ambient", 1.0F, 1.6F); sfx("entity.sniffer.sniffing", 0.5F, 1.2F); }
        if (!out1 && t >= T_OUT1) { out1 = true; sfx("block.fire.extinguish", 0.25F, 0.6F); sfx("entity.horse.breathe", 0.8F, 0.9F); puff(W, H, 1.0F); }
        if (!in2 && t >= T_IN2) { in2 = true; sfx("block.fire.ambient", 1.0F, 1.5F); sfx("entity.sniffer.sniffing", 0.5F, 1.1F); }
        if (!out2 && t >= T_OUT2) { out2 = true; sfx("entity.horse.breathe", 0.9F, 0.8F); puff(W, H, 1.4F); sfx("entity.player.hurt", 0.25F, 1.5F); }
        if (t >= T_END) stop();
    }

    /** What you're holding stays out of sight while it plays: the held piece and the board's ghost of where it'd land. */
    private static final java.util.Set<String> hidden = new java.util.HashSet<>();
    private static void hideHeld(StationView s) {
        try { s.setCarriedHidden(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        for (String id : new String[]{"item", "item_block", "pile"})     // (the board's big picture of what you hold)
            s.node(id).ifPresent(n -> { if (n.isVisible()) { hidden.add(id); n.setVisible(false); } });
        s.node("lift").ifPresent(n -> n.setVisible(false));
        for (int i = 0; i < 9; i++) s.node("lift_" + i).ifPresent(n -> n.setVisible(false));
    }

    private static boolean overBoard(StationView s, float u, float v) {
        try {
            Optional<Vector3f> p = s.screenOn(u, v, BY);
            if (p.isEmpty()) return false;
            return p.get().x > 1.5F && p.get().x < 14.5F && p.get().z > 1.5F && p.get().z < 14.5F;
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    private static boolean start(StationView s, ItemStack c) {
        float[] o = null, px = null, pz = null;
        for (int i = 0; i < 5; i++) {
            o = HandCursor.screenOfSceneKey(s, "kelpO", BX, BY, BZ);
            px = HandCursor.screenOfSceneKey(s, "kelpX", BX + 4.0F, BY, BZ);
            pz = HandCursor.screenOfSceneKey(s, "kelpZ", BX, BY, BZ + 4.0F);
        }
        if (o == null || px == null || pz == null) return false;
        ox = o[0]; oy = o[1];
        axx = (px[0] - o[0]) / 4.0F; axy = (px[1] - o[1]) / 4.0F;
        azx = (pz[0] - o[0]) / 4.0F; azy = (pz[1] - o[1]) / 4.0F;
        pxPerPx = (float) Math.max(1.0, Math.hypot(axx, axy));
        for (int i = 0; i < N; i++) {
            double a = R.nextDouble() * Math.PI * 2.0, rr = Math.sqrt(R.nextDouble()) * 1.2;
            pX[i] = PILE_X + (float) (Math.cos(a) * rr); pZ[i] = PILE_Z + (float) (Math.sin(a) * rr * 0.8);
            fillX[i] = SHEET_X + (R.nextFloat() - 0.5F) * SHEET_L * 0.8F; fillZ[i] = SHEET_Z + (R.nextFloat() - 0.5F) * 0.5F;
            fCol[i] = 0;
        }
        smoke.clear(); bits.clear();
        palette(c);
        for (int i = 0; i < N; i++) fCol[i] = PAL[R.nextInt(PAL.length)];   // the flakes: the kelp's own colours
        hidden.clear();
        used = sheetSnd = scoopSnd = rollSnd = pickSnd = lit = in1 = out1 = in2 = out2 = false;
        nextGrind = T_IN;
        t = 0.0F; st = s; kelp = c.m_41777_(); on = true;
        try { s.setCarriedHidden(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        com.handsonextras.HO.debug("[HOD-KELP] ...it's just seaweed");
        return true;
    }

    private static void stop() {
        if (on && st != null) try { st.setCarriedHidden(false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (st != null) for (String id : hidden) st.node(id).ifPresent(n -> n.setVisible(true));   // the board's own look, back as it was
        hidden.clear();
        on = false; st = null; smoke.clear(); bits.clear();
    }

    private static float scrX(float x, float z) { return ox + axx * x + azx * z; }
    private static float scrY(float x, float z) { return oy + axy * x + azy * z; }
    private static float smooth(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x * x * (3.0F - 2.0F * x); }
    private static float[] offAlong(float x, float y, float shX, float shY) {
        return new float[]{shX + (x - shX) * 0.04F, shY + (y - shY) * 0.04F};
    }
    private static float lerp(float a, float b, float k) { return a + (b - a) * k; }

    private static void flake(float x, float y) {
        double a = Math.PI + R.nextDouble() * Math.PI;
        float sp = 30.0F + R.nextFloat() * 60.0F;
        bits.add(new float[]{x, y, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp - 20.0F, 0.0F, 0.35F + R.nextFloat() * 0.25F,
                Math.max(1.0F, pxPerPx * 0.3F), Float.intBitsToFloat(fCol[R.nextInt(N)])});
    }
    private static void puff(float W, float H, float big) {
        float mx = W * 0.5F, my = H * 0.86F;
        for (int k = 0; k < (int) (34 * big); k++) {
            float ang = (float) (-Math.PI / 2 + (R.nextFloat() - 0.5F) * 1.6F);
            float sp = (60.0F + R.nextFloat() * 120.0F) * big;
            smoke.add(new float[]{mx + (R.nextFloat() - 0.5F) * 20.0F, my, (float) Math.cos(ang) * sp, (float) Math.sin(ang) * sp,
                    0.0F, 1.6F + R.nextFloat() * 1.4F, H * (0.02F + R.nextFloat() * 0.03F) * big, 170 + R.nextInt(60)});
        }
    }

    // ---------------------------------------------------------------- where things are (gui)
    /** The roll's two ends on the screen: {x0, y0 (the end you hold / your mouth end), x1, y1 (the lit end)}. */
    private static float[] rollEnds(float W, float H) {
        // on the board: along the sheet's long side
        float rz = SHEET_Z - SHEET_W * 0.5F, lift = pxPerPx * 0.35F * 0.6F;   // (where it finished rolling, as drawn there)
        float bx0 = scrX(SHEET_X - SHEET_L * 0.5F, rz), by0 = scrY(SHEET_X - SHEET_L * 0.5F, rz) - lift;
        float bx1 = scrX(SHEET_X + SHEET_L * 0.5F, rz), by1 = scrY(SHEET_X + SHEET_L * 0.5F, rz) - lift;
        float len = (float) Math.hypot(bx1 - bx0, by1 - by0);
        // in your hand, for lighting: held up in front of you, tip out to the left
        float hl = Math.max(len * 1.15F, H * 0.15F);                   // (not too long)
        float lx0 = W * 0.62F, ly0 = H * 0.62F, lx1 = lx0 - hl * 0.92F, ly1 = ly0 - hl * 0.38F;
        // at your mouth: the near end at your lips, the lit end out and up to the right
        float mx0 = W * 0.5F, my0 = H * 0.86F, mx1 = mx0 + hl * 0.85F, my1 = my0 - hl * 0.52F;
        if (t < T_ROLL1) return new float[]{bx0, by0, bx1, by1};
        if (t < T_PICK1) {
            float k = smooth((t - T_ROLL1) / (T_PICK1 - T_ROLL1));
            return new float[]{lerp(bx0, lx0, k), lerp(by0, ly0, k), lerp(bx1, lx1, k), lerp(by1, ly1, k)};
        }
        if (t < T_LIGHT1) return new float[]{lx0, ly0, lx1, ly1};
        if (t < T_LOWER0) {
            float k = smooth((t - T_LIGHT1) / (T_MOUTH1 - T_LIGHT1));
            float drag = 0.0F;                                        // pulled in a touch on each drag
            if (t >= T_IN1 && t < T_OUT1) drag = (float) Math.sin((t - T_IN1) / (T_OUT1 - T_IN1) * Math.PI);
            if (t >= T_IN2 && t < T_OUT2) drag = (float) Math.sin((t - T_IN2) / (T_OUT2 - T_IN2) * Math.PI);
            float dy = drag * H * 0.015F;
            return new float[]{lerp(lx0, mx0, k), lerp(ly0, my0, k) + dy, lerp(lx1, mx1, k), lerp(ly1, my1, k) + dy};
        }
        // lowered away with your hand
        float k = smooth((t - T_LOWER0) / (T_LOWER1 - T_LOWER0));
        float[] off = offAlong(mx0, my0, W * 0.92F, H + 30.0F);
        float dx = off[0] - mx0, dy = off[1] - my0;
        return new float[]{mx0 + dx * k, my0 + dy * k, mx1 + dx * k, my1 + dy * k};
    }

    /** (HandCursor) your right hand during the show ({x, y, grip}), or null when it's yours. */
    static float[] hand(float mx, float my, float W, float H) {
        if (!on) return null;
        float pileX = scrX(PILE_X, PILE_Z), pileY = scrY(PILE_X, PILE_Z);
        float x, y, grip = 1.0F;
        if (t < T_IN) {                                               // to the board, the kelp in your fist
            float k = smooth(t / T_IN);
            x = lerp(mx, pileX + W * 0.01F, k); y = lerp(my, pileY - H * 0.02F, k);
        } else if (t < T_CRUSH1) {                                    // grinding it up: little circles, pressing down
            float a = (t - T_IN) * 14.0F;
            x = pileX + W * 0.01F + (float) Math.cos(a) * W * 0.012F;
            y = pileY - H * 0.02F + (float) Math.sin(a) * H * 0.008F + (float) Math.abs(Math.sin(a * 0.5F)) * H * 0.006F;
        } else if (t < T_SHEET1) {                                    // open your hand while the sheet goes down
            x = pileX + W * 0.01F; y = pileY - H * 0.03F; grip = 1.0F - smooth((t - T_CRUSH1) / 0.3F) * 0.9F;
        } else if (t < T_SCOOP1) {                                    // scoop it onto the sheet
            float k = smooth((t - T_SHEET1) / (T_SCOOP1 - T_SHEET1));
            float sx = scrX(SHEET_X, SHEET_Z), sy = scrY(SHEET_X, SHEET_Z);
            x = lerp(pileX, sx, k) + W * 0.01F; y = lerp(pileY, sy, k) - H * 0.03F - (float) Math.sin(k * Math.PI) * H * 0.04F;
            grip = 0.6F;
        } else if (t < T_ROLL1) {                                     // roll it: flat hand, back and forth
            float k = (t - T_SCOOP1) / (T_ROLL1 - T_SCOOP1);
            float sx = scrX(SHEET_X, SHEET_Z), sy = scrY(SHEET_X, SHEET_Z);
            x = sx + W * 0.01F + (float) Math.sin(k * Math.PI * 5.0) * W * 0.012F;
            y = sy - H * 0.02F + (float) Math.cos(k * Math.PI * 5.0) * H * 0.006F;
            grip = 0.15F;
        } else if (t < T_LOWER1) {                                    // holding the roll (near its end)
            float[] e = rollEnds(W, H);
            x = e[0] + (e[2] - e[0]) * 0.1F; y = e[1] + (e[3] - e[1]) * 0.1F + H * 0.012F; grip = 1.0F;
        } else {                                                      // and back to your mouse, up its own line
            float k = smooth((t - T_LOWER1) / (T_END - T_LOWER1));
            float[] off = offAlong(mx, my, W * 0.92F, H + 30.0F);
            x = lerp(off[0], mx, k); y = lerp(off[1], my, k);
        }
        return new float[]{x, y, grip};
    }

    /** Your left hand ({x, y, grip}) or null when it's down: laying the sheet, then lighting the tip. */
    private static float[] leftHand(float W, float H) {
        float shX = W * 0.08F, shY = H + 30.0F;
        float sx = scrX(SHEET_X - SHEET_L * 0.3F, SHEET_Z + SHEET_W * 0.5F), sy = scrY(SHEET_X - SHEET_L * 0.3F, SHEET_Z + SHEET_W * 0.5F);
        if (t >= T_CRUSH1 - 0.1F && t < T_SHEET1 + 0.45F) {           // the sheet laid down
            float k = t < T_SHEET1 ? smooth((t - T_CRUSH1 + 0.1F) / (T_SHEET1 - T_CRUSH1)) : 1.0F - smooth((t - T_SHEET1) / 0.45F);
            float[] off = offAlong(sx, sy, shX, shY);
            return new float[]{lerp(off[0], sx, k), lerp(off[1], sy, k), t < T_SHEET1 ? 1.0F : 0.3F};
        }
        if (t >= T_LIGHT0 && t < T_LIGHT1 + 0.4F) {                   // up to the tip with the flint and steel
            float[] e = rollEnds(W, H);
            float tx = e[2] - W * 0.03F, ty = e[3] + H * 0.08F;
            float k = t < T_LIGHT1 ? smooth((t - T_LIGHT0) / (T_SPARK - T_LIGHT0)) : 1.0F - smooth((t - T_LIGHT1) / 0.4F);
            float[] off = offAlong(tx, ty, shX, shY);
            float flick = t > T_SPARK - 0.08F && t < T_SPARK + 0.1F ? (float) Math.sin((t - T_SPARK) * 60.0) * H * 0.01F : 0.0F;
            return new float[]{lerp(off[0], tx, k), lerp(off[1], ty, k) + flick, 1.0F};
        }
        return null;
    }

    // ---------------------------------------------------------------- drawing
    /** (HandCursor) the flakes, the sheet, the roll, the left hand: under your right arm. */
    static void drawUnder(GuiGraphics g, float handX, float handY, float H) {
        if (!on) return;
        float W = g.m_280182_();
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 330.0F);
        // the sheet, laid down; it rolls up across its width
        if (t >= T_SHEET1 - 0.1F && t < T_ROLL1) {
            float appear = smooth((t - T_SHEET1 + 0.1F) / 0.2F);
            float roll = t < T_SCOOP1 ? 0.0F : smooth((t - T_SCOOP1) / (T_ROLL1 - T_SCOOP1));
            float w = SHEET_W * (1.0F - roll);                              // the flat part left
            float edgeZ = SHEET_Z + SHEET_W / 2 - SHEET_W * roll;           // rolled up from the far side in
            if (w > 0.05F) slab(g, SHEET_X, SHEET_Z - SHEET_W / 2 + w / 2, SHEET_L, w, SHEET_W, appear);
            if (roll > 0.02F) {                                             // the roll, growing as it takes the sheet up
                float rr = pxPerPx * (0.12F + 0.23F * (float) Math.sqrt(roll));   // (a thin roll)
                float lift = rr * 0.6F;
                shadedRoll(g, scrX(SHEET_X - SHEET_L / 2, edgeZ), scrY(SHEET_X - SHEET_L / 2, edgeZ) - lift,
                        scrX(SHEET_X + SHEET_L / 2, edgeZ), scrY(SHEET_X + SHEET_L / 2, edgeZ) - lift, rr);
            }
        }
        // the flakes: a pile from your grinding, scooped onto the sheet, rolled in
        if (t >= T_IN && t < T_SCOOP1 + 0.6F) {
            float grown = smooth((t - T_IN) / (T_CRUSH1 - T_IN));
            float scoop = t < T_SHEET1 ? 0.0F : smooth((t - T_SHEET1) / (T_SCOOP1 - T_SHEET1));
            int n = Math.round(N * grown);
            for (int i = 0; i < n; i++) {
                float k = Math.max(0.0F, Math.min(1.0F, scoop * 1.4F - (i / (float) N) * 0.4F));
                float bx = lerp(pX[i], fillX[i], k), bz = lerp(pZ[i], fillZ[i], k);
                square(g, scrX(bx, bz), scrY(bx, bz), Math.max(1, Math.round(pxPerPx * 0.32F)), 0xFF000000 | fCol[i]);
            }
        }
        // the flying flakes
        float dt = 0.016F;
        for (java.util.Iterator<float[]> it = bits.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            c[4] += dt;
            if (c[4] >= c[5]) { it.remove(); continue; }
            c[3] += 420.0F * dt; c[0] += c[2] * dt; c[1] += c[3] * dt;
            float a = 1.0F - c[4] / c[5];
            square(g, c[0], c[1], Math.round(c[6]), (Math.round(a * 255.0F) << 24) | (Float.floatToRawIntBits(c[7]) & 0xFFFFFF));
        }
        // the roll
        if (t >= T_ROLL1 - 0.25F) {
            float[] e = rollEnds(W, H);
            float len = (float) Math.hypot(e[2] - e[0], e[3] - e[1]);
            float th = Math.max(2.0F, len * 0.11F);
            float rad = pxPerPx * 0.35F * len / Math.max(1.0F, SHEET_L * pxPerPx);   // (its size on the board, scaled as it comes nearer)
            if (t >= T_ROLL1) shadedRoll(g, e[0], e[1], e[2], e[3], rad);   // round, with the kelp's own texture
            if (lit) {                                                // the lit end: glowing, brighter on each drag
                float glow = 0.6F;
                if (t >= T_IN1 && t < T_OUT1) glow = 0.6F + 0.4F * (float) Math.sin((t - T_IN1) / (T_OUT1 - T_IN1) * Math.PI);
                if (t >= T_IN2 && t < T_OUT2) glow = 0.6F + 0.4F * (float) Math.sin((t - T_IN2) / (T_OUT2 - T_IN2) * Math.PI);
                glow *= 0.85F + 0.15F * (float) Math.sin(t * 23.0);
                int r = 255, gg = Math.round(90 + 110 * glow), b = 30;
                float tipW = th * 1.1F;
                ps.m_85836_(); ps.m_252880_(0.0F, 0.0F, th + 8.0F);        // (in front of the roll's end)
                square(g, e[2], e[3], Math.max(2, Math.round(tipW)), 0xFF000000 | (r << 16) | (gg << 8) | b);
                square(g, e[2], e[3], Math.max(1, Math.round(tipW * 0.5F)), 0xFFFFF4C0);
                ps.m_85849_();
                if (R.nextFloat() < 0.35F) smoke.add(new float[]{e[2], e[3], (R.nextFloat() - 0.5F) * 12.0F, -25.0F - R.nextFloat() * 20.0F,
                        0.0F, 1.0F + R.nextFloat(), H * 0.008F, 190 + R.nextInt(40)});   // a wisp from the tip
            }
        }
        ps.m_85849_();
        // the little bit of kelp in your fist while you grind it (smaller and smaller)
        if (t < T_CRUSH1 && !kelp.m_41619_()) {
            float size = H * 0.12F * (1.0F - 0.75F * smooth((t - T_IN) / (T_CRUSH1 - T_IN)));
            item(g, kelp, handX - size * 0.12F, handY - size * 0.30F, size, 150.0F);
        }
        // your left arm: the sheet, then the flint and steel
        float[] lh = leftHand(W, H);
        if (lh != null) {
            if (t >= T_LIGHT0) item(g, FLINT, lh[0] + H * 0.03F, lh[1] - H * 0.04F, H * 0.11F, 150.0F);
            HandCursor.leftArm(g, Minecraft.m_91087_(), lh[0], lh[1], 0.0F, lh[2]);
            if (t >= T_SPARK && t < T_SPARK + 0.35F && R.nextFloat() < 0.8F) {   // sparks
                float[] e = rollEnds(W, H);
                ps.m_85836_(); ps.m_252880_(0.0F, 0.0F, 420.0F);
                for (int k = 0; k < 3; k++) square(g, e[2] + (R.nextFloat() - 0.5F) * 14.0F, e[3] + (R.nextFloat() - 0.5F) * 10.0F, 2, 0xFFFFD040);
                ps.m_85849_();
            }
        }
    }

    /** (HandCursor) over everything: the smoke, and the haze after. */
    static void drawOver(GuiGraphics g, float W, float H) {
        if (!on) return;
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 600.0F);
        float dt = 0.016F;
        for (java.util.Iterator<float[]> it = smoke.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            c[4] += dt;
            if (c[4] >= c[5]) { it.remove(); continue; }
            c[0] += c[2] * dt; c[1] += c[3] * dt; c[2] *= 0.985F; c[3] = c[3] * 0.985F - 6.0F * dt;
            float k = c[4] / c[5];
            float size = c[6] * (1.0F + 2.2F * k);
            int a = Math.round((1.0F - k) * (1.0F - k) * 0.55F * 255.0F);
            int grey = Math.round(c[7]);
            square(g, c[0], c[1], Math.round(size), (a << 24) | (grey << 16) | (grey << 8) | grey);
        }
        // the haze: after the first drag, a soft green wash that breathes, gone by the end
        if (t >= T_OUT1) {
            float k = t - T_OUT1;
            float amt = Math.min(1.0F, k / 0.8F) * (1.0F - smooth((t - T_LOWER0) / (T_END - T_LOWER0)));
            float pulse = 0.08F + 0.04F * (float) Math.sin(k * 3.0);
            int al = Math.round(amt * pulse * 255.0F);
            if (al > 0) g.m_280509_(0, 0, Math.round(W), Math.round(H), (al << 24) | 0x7FB060);
        }
        ps.m_85849_();
    }

    // ---------------------------------------------------------------- the kelp's own colours and texture
    private static int[] PAL = {0x26331A, 0x2F3C1D, 0x1E2915, 0x37441F, 0x2A3518};
    private static int BASE = 0x2A3518, DARK = 0x1E2915;
    private static int texW, texH;
    private static int[] tex;                 // the kelp's picture: a colour per pixel (-1 where it's see-through)
    /** Reads the kelp's picture: its pixels (the texture) and its colours, darkest to lightest. */
    private static void palette(ItemStack stack) {
        try {
            Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
            Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
            java.lang.reflect.Method mi = iv.getDeclaredMethod("icon", ItemStack.class); mi.setAccessible(true);
            java.lang.reflect.Method mw = ic.getDeclaredMethod("width"), mh = ic.getDeclaredMethod("height");
            java.lang.reflect.Method ms = ic.getDeclaredMethod("solid", int.class, int.class), mc = ic.getDeclaredMethod("color", int.class, int.class);
            mw.setAccessible(true); mh.setAccessible(true); ms.setAccessible(true); mc.setAccessible(true);
            Object icon = ((Optional<?>) mi.invoke(null, stack)).orElse(null);
            if (icon == null) return;
            int w = (Integer) mw.invoke(icon), h = (Integer) mh.invoke(icon);
            List<Integer> cols = new ArrayList<>();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                boolean so = (Boolean) ms.invoke(icon, x, y);
                int c = so ? ((Integer) mc.invoke(icon, x, y) & 0xFFFFFF) : -1;
                px[y * w + x] = c;
                if (so) cols.add(c);
            }
            if (cols.size() < 4) return;
            cols.sort((a, b) -> Integer.compare(lum(a), lum(b)));
            List<Integer> mid = cols.subList(cols.size() / 8, Math.max(cols.size() / 8 + 1, cols.size() - cols.size() / 10));
            PAL = new int[mid.size()];
            for (int i = 0; i < mid.size(); i++) PAL[i] = mid.get(i);
            DARK = mid.get(mid.size() / 6); BASE = mid.get(mid.size() / 2);
            // the texture: see-through spots filled with the nearest of its own pixels along the row (a solid sheet)
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (px[y * w + x] < 0) {
                int best = -1;
                for (int d = 1; d < w && best < 0; d++) {
                    if (x - d >= 0 && px[y * w + x - d] >= 0 && !filled(px, w, x - d, y)) best = px[y * w + x - d];
                    else if (x + d < w && px[y * w + x + d] >= 0 && !filled(px, w, x + d, y)) best = px[y * w + x + d];
                }
                px[y * w + x] = best >= 0 ? (best | 0x1000000) : (BASE | 0x1000000);
            }
            for (int i = 0; i < px.length; i++) px[i] &= 0xFFFFFF;
            tex = px; texW = w; texH = h;
        } catch (Throwable e) { com.handsonextras.HO.oops(e); com.handsonextras.HO.warn("[HOD-KELP] colours: " + e); }
    }
    private static boolean filled(int[] px, int w, int x, int y) { return (px[y * w + x] & 0x1000000) != 0; }
    /** The kelp's texture at (u, v), each 0..1 (wrapping). */
    private static int texAt(float u, float v) {
        if (tex == null) return BASE;
        int x = Math.floorMod((int) Math.floor(u * texW), texW), y = Math.floorMod((int) Math.floor(v * texH), texH);
        return tex[y * texW + x];
    }
    private static int lum(int c) { return ((c >> 16) & 0xFF) * 3 + ((c >> 8) & 0xFF) * 6 + (c & 0xFF); }
    private static int shade(int c, float k) {
        int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * k)), g = Math.min(255, Math.round(((c >> 8) & 0xFF) * k)), b = Math.min(255, Math.round((c & 0xFF) * k));
        return (r << 16) | (g << 8) | b;
    }

    /** The sheet as a thin slab on the board: its top the kelp's own texture, its near edge showing. */
    private static void slab(GuiGraphics g, float cx, float cz, float l, float w, float fullW, float alpha) {
        int a = Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F) << 24;
        float step = 0.3F;
        int sz = Math.max(1, Math.round(pxPerPx * step) + 1);
        float thick = Math.max(1.0F, pxPerPx * 0.35F);
        float nearSign = scrY(cx, cz + w / 2) > scrY(cx, cz - w / 2) ? 1.0F : -1.0F;   // the long edge lower on the screen
        for (float u = -l / 2; u <= l / 2 + 0.001F; u += step) {         // the edge first (under the top)
            float ex = scrX(cx + u, cz + nearSign * w / 2), ey = scrY(cx + u, cz + nearSign * w / 2);
            int c = texAt((u + l / 2) / l, 0.95F);
            for (float d = 0; d <= thick; d += 1.0F) square(g, ex, ey + d, sz, a | shade(c, 0.55F));
        }
        for (float u = -l / 2; u <= l / 2 + 0.001F; u += step)           // the top: the picture laid over the sheet
            for (float v = -w / 2; v <= w / 2 + 0.001F; v += step) {
                int c = texAt((u + l / 2) / l, (v + fullW / 2) / fullW);
                square(g, scrX(cx + u, cz + v), scrY(cx + u, cz + v), sz, a | c);
            }
    }

    /** A round roll from (x0, y0) to (x1, y1), radius r: the kelp's texture wrapped round it, light on top, dark at its sides. */
    private static void shadedRoll(GuiGraphics g, float x0, float y0, float x1, float y1, float r) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.hypot(dx, dy);
        if (len < 1.0F || r < 0.5F) return;
        float ax = dx / len, ay = dy / len, nx = -ay, ny = ax;
        if (ny > 0) { nx = -nx; ny = -ny; }                             // (across: toward the top of the screen)
        int steps = Math.max(2, Math.round(len));
        for (float o = r; o >= -r; o -= 0.7F) {                          // from the bottom edge up, light on top
            float f = o / r;
            float lightK = f > 0.33F ? 1.05F : f > -0.33F ? 0.82F : 0.6F;   // blocky: a light top, a middle, a dark bottom
            float around = (float) (Math.asin(Math.max(-1.0F, Math.min(1.0F, f))) / Math.PI + 0.5);   // where round it this is
            for (int i = 0; i <= steps; i += 2) {
                float k = i / (float) steps;
                int col = shade(texAt(k, around), lightK);
                float x = x0 + dx * k + nx * o, y = y0 + dy * k + ny * o;
                g.m_280509_(Math.round(x), Math.round(y), Math.round(x) + 2, Math.round(y) + 2, 0xFF000000 | col);
            }
        }
        for (float o = -r; o <= r; o += 0.7F)                            // the near end: a darker round end
            for (float q = -r * 0.5F; q <= r * 0.5F; q += 0.7F) {
                if ((o * o) / (r * r) + (q * q) / (r * r * 0.25F) > 1.0F) continue;
                float x = x0 + nx * o + ax * q, y = y0 + ny * o + ay * q;
                g.m_280509_(Math.round(x), Math.round(y), Math.round(x) + 1, Math.round(y) + 1, 0xFF000000 | shade(DARK, 0.8F));
            }
    }

    // ---------------------------------------------------------------- the roll in 3D
    private static Object kelpSprite;
    private static boolean spriteTried;
    private static java.lang.reflect.Method mU0, mU1, mV0, mV1;
    private static final org.joml.Vector3f[] V = {new org.joml.Vector3f(), new org.joml.Vector3f(), new org.joml.Vector3f(), new org.joml.Vector3f()};

    private static boolean said3D;

    private static void square(GuiGraphics g, float x, float y, int w, int col) {
        int x0 = Math.round(x - w / 2.0F), y0 = Math.round(y - w / 2.0F);
        g.m_280509_(x0, y0, x0 + w, y0 + w, col);
    }
    /** A thick line (the roll): squares along it, a lighter stripe down its middle. */
    private static void line(GuiGraphics g, float x0, float y0, float x1, float y1, float th, int col, int edge) {
        float len = (float) Math.hypot(x1 - x0, y1 - y0);
        int n = Math.max(2, Math.round(len / Math.max(1.0F, th * 0.4F)));
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            float x = lerp(x0, x1, k), y = lerp(y0, y1, k);
            square(g, x, y, Math.max(2, Math.round(th)), edge);
            square(g, x, y, Math.max(1, Math.round(th * 0.6F)), col);
        }
    }
    private static void item(GuiGraphics g, ItemStack s, float x, float y, float size, float z) {
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(x, y, z);
        ps.m_85841_(size / 16.0F, size / 16.0F, 1.0F);
        ps.m_252880_(-8.0F, -8.0F, 0.0F);
        g.m_280480_(s, 0, 0);
        ps.m_85849_();
    }

    private static void sfx(String id, float vol, float pitch) {
        if (st == null) return;
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.m_262824_(new ResourceLocation("minecraft", id));
            st.playSound(e, null, Math.max(0.03F, vol * 0.55F), pitch * (0.95F + R.nextFloat() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
}
