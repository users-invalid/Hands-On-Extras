package com.handsonextras.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** The Mastery panel (M by default): how far along you are with what gets better the more you do it. */
public final class Mastery {
    private Mastery() { }
    private static boolean open, was, setWas;
    private static long askedAt;

    /** (every client tick) the key opens and closes it; while open, the numbers are asked for again now and then. */
    static void tick(Minecraft mc) {
        boolean k = atBlock() && Keys.down(Keys.MASTERY);               // (only at a chopping block)
        if (k && !was) { open = !open; if (open) { askedAt = 0; } }
        was = k;
        boolean sk = mc.f_91080_ == null && Keys.down(Keys.SETTINGS);   // (the settings screen's key)
        if (sk && !setWas) try { Settings.open(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        setWas = sk;
        if (open && (mc.f_91074_ == null || !atBlock())) open = false;   // (walked away from the chopping block: closed)
        if (open && System.nanoTime() - askedAt > 1_000_000_000L) { askedAt = System.nanoTime(); com.handsonextras.forge.PackReach.askMastery(); }
    }

    /** At a chopping block's close-up right now. */
    private static boolean atBlock() { return ChopHide.at != null && System.nanoTime() - ChopHide.seenAt < 500_000_000L; }

    /** No screen, or a station's close-up (not a chest, chat, inventory...). */
    private static boolean okScreen(Object screen) { return screen == null || screen.getClass().getName().contains("diegesis"); }
    /** (over a screen) only a station's close-up. */
    static void drawOver(GuiGraphics g, Minecraft mc, Object screen) { if (screen != null && okScreen(screen)) draw0(g, mc); }
    /** (the HUD) with no screen open. */
    static void draw(GuiGraphics g, Minecraft mc) { }                  // (not out in the world: only at the chopping block)
    private static void draw0(GuiGraphics g, Minecraft mc) {
        if (!open || !atBlock()) return;
        try {
            Font font = mc.f_91062_;
            int W = g.m_280182_(), H = g.m_280206_();
            int pw = 200, ph = 74, x = W / 2 - pw / 2, y = 20;
            g.m_280509_(x, y, x + pw, y + ph, 0xE0201A14);
            g.m_280509_(x, y, x + pw, y + 1, 0xFFC8A060); g.m_280509_(x, y + ph - 1, x + pw, y + ph, 0xFFC8A060);
            g.m_280509_(x, y, x + 1, y + ph, 0xFFC8A060); g.m_280509_(x + pw - 1, y, x + pw, y + ph, 0xFFC8A060);
            String title = "Mastery";
            g.m_280056_(font, title, x + pw / 2 - font.m_92895_(title) / 2, y + 6, 0xFFFFE0A0, false);
            int n = com.handsonextras.forge.PackReach.chopMastery;
            g.m_280056_(font, "Chopping", x + 8, y + 22, 0xFFE0E0E0, false);
            if (n < 0) { g.m_280056_(font, "...", x + pw - 8 - font.m_92895_("..."), y + 22, 0xFFB0B0B0, false); return; }
            int pct = Math.min(100, n * 100 / 400);
            String ps = pct + "%";
            g.m_280056_(font, ps, x + pw - 8 - font.m_92895_(ps), y + 22, pct >= 100 ? 0xFF80FF80 : 0xFFFFE0A0, false);
            int bx = x + 8, by = y + 34, bw = pw - 16;
            g.m_280509_(bx, by, bx + bw, by + 6, 0xFF3A2E20);
            g.m_280509_(bx, by, bx + Math.round(bw * pct / 100.0F), by + 6, pct >= 100 ? 0xFF6FCF5A : 0xFFC8A060);
            float chance = Math.min(0.5F, n / 800.0F);
            String l1 = "Extra plank chance: " + Math.round(chance * 100) + "% per half";
            String l2 = "Halves split: " + n + (pct >= 100 ? "  (maxed)" : "  (" + Math.max(0, 400 - n) + " to max)");
            g.m_280056_(font, l1, x + 8, y + 46, 0xFFB0B0B0, false);
            g.m_280056_(font, l2, x + 8, y + 58, 0xFFB0B0B0, false);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
