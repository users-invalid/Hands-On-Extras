package com.handsonextras.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/**
 * A little shimmering hint at the cutting board: "Press [R] for knife tricks & random animations".
 * Shows for a few seconds when you come to the board, and again whenever you pick up a knife or a melon there.
 */
public final class BoardHint {
    private BoardHint() { }

    private static final float SHOW = 5.0F, FADE = 0.6F;
    private static long lastNs, startNs;
    private static boolean wasHolding;
    private static float t = 99.0F;

    /** (HandCursor) at the board, over everything else. */
    static void draw(GuiGraphics g, Minecraft mc, boolean busy) {
        long now = System.nanoTime();
        if (lastNs == 0L || now - lastNs > 500_000_000L) t = 0.0F;      // just came to the board
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        boolean holding = holdingTrickItem(mc);
        if (holding && !wasHolding) t = Math.min(t, FADE);            // picked one up: show it again
        wasHolding = holding;
        t += dt;
        { String fin = BoardSandwich.finishHint(); if (fin != null) { stepLine(g, mc, fin, now); return; } }   // (a sandwich ready: just how to finish it)
        if (busy || !holding) return;                                 // (only with a knife (or a melon) in hand)
        float a = t < FADE ? t / FADE : t < SHOW ? 1.0F : 1.0F - (t - SHOW) / FADE;
        if (holding) a = Math.max(a, 0.85F);                           // (stays while you hold one)
        if (a <= 0.01F) return;
        a = Math.min(1.0F, a);

        Font f = mc.font;
        String[] pp = Tr.t(holding ? "hint.tricks" : "hint.tricks_anim", "\u0001").split("\u0001", -1); String pre = pp[0], key = Keys.name(Keys.TRICK), post = pp.length > 1 ? pp[1] : "";
        int W = g.guiWidth(), H = g.guiHeight();
        int wPre = f.width(pre), wKey = f.width(key), wPost = f.width(post);
        int pad = 3, keyW = wKey + 6;
        int total = wPre + keyW + wPost;
        int x = (W - total) / 2, y = H - 62;                         // just above the hotbar area
        float bob = (float) Math.sin(now / 1.0e9 * 2.2) * 1.0F;
        y += Math.round(bob);

        com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 700.0F);
        int A = Math.round(a * 255.0F);
        // the panel: dark, with a thin gold edge
        g.fill(x - 8, y - 5, x + total + 8, y + 12, (Math.round(a * 150) << 24) | 0x140C06);
        int edge = (Math.round(a * 220) << 24) | 0xE8B84A;
        g.fill(x - 8, y - 5, x + total + 8, y - 4, edge);
        g.fill(x - 8, y + 11, x + total + 8, y + 12, edge);
        g.fill(x - 9, y - 4, x - 8, y + 11, edge);
        g.fill(x + total + 8, y - 4, x + total + 9, y + 11, edge);
        // little sparkles at the ends
        float tw = (float) (0.5 + 0.5 * Math.sin(now / 1.0e9 * 5.0));
        int sp = (Math.round(a * (120 + 135 * tw)) << 24) | 0xFFF2B0;
        g.fill(x - 14, y + 3, x - 12, y + 5, sp);
        g.fill(x + total + 12, y + 3, x + total + 14, y + 5, sp);

        int cx = x;
        shimmer(g, f, pre, cx, y, A, now, 0);
        cx += wPre;
        // the key: a little keycap
        int kx = cx, ky = y - 2;
        g.fill(kx, ky, kx + keyW, ky + 12, (A << 24) | 0xF4E6C4);
        g.fill(kx, ky + 10, kx + keyW, ky + 12, (A << 24) | 0xB89A62);
        g.drawString(f, key, kx + 3, y, (A << 24) | 0x3A2410, false);
        cx += keyW;
        shimmer(g, f, post, cx, y, A, now, pre.length() + 1);
        String[] steps = BoardSlice.steps();                           // a fish on the board: just the step you're on, under it
        if (steps != null) {
            int si = Math.max(0, Math.min(steps.length - 1, BoardSlice.stepIndex()));
            String line = steps[si];
            int lw = f.width(line), lx = (W - lw) / 2, ly = y + 16;
            g.fill(lx - 6, ly - 3, lx + lw + 6, ly + 10, (Math.round(a * 150) << 24) | 0x140C06);
            g.fill(lx - 6, ly + 9, lx + lw + 6, ly + 10, edge);
            g.drawString(f, line, lx, ly, (A << 24) | 0xF2D18A, true);
        }
        ps.popPose();
    }

    /** Text with a gold shimmer running along it, letter by letter. */
    private static void shimmer(GuiGraphics g, Font f, String s, int x, int y, int A, long now, int offset) {
        double tt = now / 1.0e9;
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            double w = Math.sin(tt * 3.0 - (i + offset) * 0.35);
            float k = (float) Math.max(0.0, w);
            int r = Math.round(232 + (255 - 232) * k), gg = Math.round(184 + (246 - 184) * k), b = Math.round(74 + (200 - 74) * k);
            g.drawString(f, ch, x, y, (A << 24) | (r << 16) | (gg << 8) | b, true);
            x += f.width(ch);
        }
    }

    private static boolean holdingTrickItem(Minecraft mc) {
        String p = carriedPath(mc);
        return p != null && carriedKnife(mc);
    }
    private static String carriedPath(Minecraft mc) {
        try {
            ItemStack c = mc.player.containerMenu.getCarried();
            if (c == null || c.isEmpty()) return null;
            net.minecraft.resources.ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.getItem());
            return k == null ? null : k.getPath();
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return null; }
    }
    private static boolean carriedKnife(Minecraft mc) {
        try {
            Object c = mc.player.containerMenu.getCarried();
            return c instanceof net.minecraft.world.item.ItemStack st && com.handsonextras.KnifeWear.isKnife(st);
        } catch (Throwable t) { return false; }
    }

    /** One step line above the hotbar (as the fish's steps), gently bobbing. */
    private static void stepLine(GuiGraphics g, Minecraft mc, String line, long now) {
        try {
            net.minecraft.client.gui.Font f = mc.font;
            int W = g.guiWidth(), H = g.guiHeight();
            int lw = f.width(line), lx = (W - lw) / 2, ly = H - 62 + Math.round((float) Math.sin(now / 1.0e9 * 2.2));
            g.pose().pushPose(); g.pose().translate(0.0F, 0.0F, 700.0F);
            g.fill(lx - 8, ly - 5, lx + lw + 8, ly + 12, 0x96140C06);
            g.fill(lx - 8, ly - 5, lx + lw + 8, ly - 4, 0xDCE8B84A);
            g.fill(lx - 8, ly + 11, lx + lw + 8, ly + 12, 0xDCE8B84A);
            g.drawString(f, line, lx, ly, 0xFFF2D18A, true);
            g.pose().popPose();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
