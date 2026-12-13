package com.handsonextras.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The settings screen (Mods list > Hands On Extras > Config, or its key): every setting in Config, grouped, with switches.
 *  Saved to the file; most apply after a restart, the ones marked "now" right away. */
public final class Settings extends Screen {
    private final Screen parent;
    private final java.util.LinkedHashMap<String, Boolean> pick = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Float> knob = new java.util.HashMap<>();   // (each switch's knob, sliding)
    private final java.util.List<int[]> toggles = new java.util.ArrayList<>();       // {x0, y0, x1, y1, setting index} (the whole row)
    private int[] saveBox, doneBox;
    private boolean savedNow;
    private long lastNs, openedNs;
    private int scroll, maxScroll;

    private static final int GOLD = 0xFFE8C27A, GOLD_DIM = 0xFF8A6A40, INK = 0xFF15100B, PAPER = 0xF0221A12, ROW = 0x40FFFFFF;

    public Settings(Screen parent) {
        super(Component.literal(Tr.t("settings.screen")));
        this.parent = parent;
        for (String[] s : com.handsonextras.Config.all()) { boolean v = com.handsonextras.Config.saved(s[0]); pick.put(s[0], v); knob.put(s[0], v ? 1.0F : 0.0F); }
        openedNs = System.nanoTime();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        // the whole panel scaled down to fit when the screen's small (a big GUI scale): it looks the same at any size
        k = 1.0F;
        for (int it = 0; it < 6; it++) {
            float need = needed(this.width / k), room = this.height / k * 0.86F - 6.0F;   // (never more than 86% of the screen's height: the same look at any GUI scale, no scrolling)
            if (need > room) k = Math.max(0.4F, k * room / need); else break;
        }
        vw = Math.round(this.width / k); vh = Math.round(this.height / k);
        g.pose().pushPose();
        g.pose().scale(k, k, 1.0F);
        draw(g, Math.round(mx / k), Math.round(my / k));
        g.pose().popPose();
    }

    /** (1.21: no blur behind it; our own backdrop, as on 1.20) */
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) { }

    private static int mix(int a, int b, float t) {
        t = Math.max(0.0F, Math.min(1.0F, t));
        int r = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int x = (a >>> sh) & 255, y = (b >>> sh) & 255;
            r |= (Math.round(x + (y - x) * t) & 255) << sh;
        }
        return r;
    }

    private static String[] field(String[] s) {
        String name = s.length > 3 ? s[3] : s[0], line = s.length > 4 ? s[4] : "", group = s.length > 5 ? s[5] : "Other";
        return new String[]{s[0], s[1], s.length > 2 ? s[2] : "", Tr.or("setting." + s[0], name), Tr.or("setting." + s[0] + ".line", line), Tr.or("setting.group." + group.toLowerCase(), group), s.length > 6 ? s[6] : "restart"};
    }

    private void draw(GuiGraphics g, int mx, int my) {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.0F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        float appear = Math.min(1.0F, (now - openedNs) / 1.8e8F);
        float ease = 1.0F - (1.0F - appear) * (1.0F - appear);

        // the backdrop: a warm dark gradient over whatever's behind
        int bands = 24;
        for (int i = 0; i < bands; i++) {
            int y0 = vh * i / bands, y1 = vh * (i + 1) / bands;
            g.fill(0, y0, vw, y1, mix(0xB0100C08, 0xE0060403, i / (float) (bands - 1)));
        }

        String[][] all = com.handsonextras.Config.all();
        int pw = Math.min(440, vw - 24), x0 = (vw - pw) / 2;
        // the rows' layout (groups, wrapped lines)
        java.util.List<String> groups = new java.util.ArrayList<>();
        for (String[] s0 : all) { String gr = field(s0)[5]; if (!groups.contains(gr)) groups.add(gr); }
        java.util.List<java.util.List<String>> descs = new java.util.ArrayList<>();
        int content = 0;
        content += groups.size() * 18;
        for (String[] s0 : all) { java.util.List<String> d = wrap(field(s0)[4], pw - 84); descs.add(d); content += 14 + d.size() * 10 + 10; }
        int header = 38, footer = 52;
        int avail = vh - 24 - header - footer;
        int viewH = Math.min(content, Math.max(60, avail));
        maxScroll = Math.max(0, content - viewH);
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        int ph = header + viewH + footer;
        int y0 = (vh - ph) / 2 + Math.round((1.0F - ease) * 12.0F);

        // the panel: a soft shadow, a gold frame, dark paper
        for (int i = 4; i >= 1; i--) g.fill(x0 - i + 3, y0 - i + 4, x0 + pw + i + 3, y0 + ph + i + 4, (int) (0x18 * ease) << 24);
        g.fill(x0 - 2, y0 - 2, x0 + pw + 2, y0 + ph + 2, GOLD_DIM);
        g.fill(x0 - 1, y0 - 1, x0 + pw + 1, y0 + ph + 1, INK);
        g.fill(x0, y0, x0 + pw, y0 + ph, PAPER);
        // the header: a band with the title, a gold rule under it
        for (int i = 0; i < header; i++) g.fill(x0, y0 + i, x0 + pw, y0 + i + 1, mix(0xFF3A2B1A, 0xFF221A12, i / (float) header));
        g.fill(x0 + 10, y0 + header - 2, x0 + pw - 10, y0 + header - 1, GOLD_DIM);
        g.fill(x0 + pw / 2 - 30, y0 + header - 2, x0 + pw / 2 + 30, y0 + header - 1, GOLD);
        String title = "Hands On Extras";
        g.drawString(this.font, Component.literal(title), x0 + pw / 2 - this.font.width(title) / 2, y0 + 9, GOLD, true);
        String sub = Tr.t("settings.title");
        g.drawString(this.font, Component.literal(sub), x0 + pw / 2 - this.font.width(sub) / 2, y0 + 21, 0xFFB8A488, false);
        // little gold corner marks
        corner(g, x0 + 4, y0 + 4, 1, 1); corner(g, x0 + pw - 5, y0 + 4, -1, 1);
        corner(g, x0 + 4, y0 + ph - 5, 1, -1); corner(g, x0 + pw - 5, y0 + ph - 5, -1, -1);

        // the rows, grouped (clipped to the view, scrolled)
        int vy0 = y0 + header + 4, vy1 = vy0 + viewH;
        if (k == 1.0F) clip(g, x0, vy0 - 2, x0 + pw, vy1 + 2);        // (scaled down, everything fits: no clipping needed)
        toggles.clear();
        int y = vy0 - scroll;
        for (String gr : groups) {
            if (y + 14 > vy0 && y < vy1 && (mClip != null || y >= vy0 - 2 && y + 14 <= vy1 + 2)) {                         // (in the view: clipped to it, scroll for the rest)
                text(g, gr.toUpperCase(java.util.Locale.ROOT), x0 + 12, y + 4, GOLD, false);
                int gw = this.font.width(gr.toUpperCase(java.util.Locale.ROOT));
                g.fill(x0 + 18 + gw, y + 8, x0 + pw - 12, y + 9, 0x60E8C27A);
            }
            y += 18;
            for (int i = 0; i < all.length; i++) {
                String[] s = field(all[i]);
                if (!s[5].equals(gr)) continue;
                java.util.List<String> d = descs.get(i);
                int rh = 14 + d.size() * 10 + 6;
                int ry0 = y - 2, ry1 = y + rh;
                if (ry1 <= vy0 || ry0 >= vy1 || mClip == null && (ry0 < vy0 - 2 || ry1 > vy1 + 2)) { y += rh + 4; continue; }   // (out of the view; a row partly in it is drawn, clipped)
                toggles.add(new int[]{x0 + 6, Math.max(ry0, vy0), x0 + pw - 6, Math.min(ry1, vy1), i});
                boolean on = Boolean.TRUE.equals(pick.get(s[0]));
                boolean over = mx >= x0 + 6 && mx < x0 + pw - 6 && my >= ry0 && my < ry1;
                if (over) g.fill(x0 + 6, y - 2, x0 + pw - 6, y + rh, ROW);
                text(g, s[3], x0 + 12, y + 2, 0xFFFFFFFF, true);
                boolean pending = "restart".equals(s[6]) && com.handsonextras.Config.live(s[0]) != on;
                if (pending) {
                    String tag = Tr.t("settings.tag_restart");
                    int tx = x0 + 12 + this.font.width(s[3]) + 6, tw = this.font.width(tag) + 6;
                    g.fill(tx, y + 1, tx + tw, y + 11, 0xFF6A4A18);
                    text(g, tag, tx + 3, y + 2, 0xFFFFD890, false);
                } else if ("now".equals(s[6])) {
                    String tag = Tr.t("settings.tag_instant");
                    int tx = x0 + 12 + this.font.width(s[3]) + 6, tw = this.font.width(tag) + 6;
                    g.fill(tx, y + 1, tx + tw, y + 11, 0xFF234A2A);
                    text(g, tag, tx + 3, y + 2, 0xFFA8E8B0, false);
                }
                // the switch: a pill with a knob that slides
                float k = knob.getOrDefault(s[0], on ? 1.0F : 0.0F);
                k += ((on ? 1.0F : 0.0F) - k) * Math.min(1.0F, dt * 14.0F);
                knob.put(s[0], k);
                int sx = x0 + pw - 46, sy = y + 1, sw = 30, sh = 14;
                int track = mix(0xFF4A4038, 0xFF3F9A4A, k);
                pill(g, sx - 1, sy - 1, sw + 2, sh + 2, over ? 0xFFE8C27A : 0xFF0A0806);
                pill(g, sx, sy, sw, sh, track);
                int kx = sx + 2 + Math.round(k * (sw - 14));
                pill(g, kx, sy + 2, 10, 10, 0xFFF4EEE4);
                g.fill(kx + 1, sy + 10, kx + 9, sy + 11, 0x40000000);
                y += 14;
                for (String line : d) { text(g, line, x0 + 12, y, 0xFFA89880, false); y += 10; }
                y += 6;
                y += 4;
            }
        }
        if (k == 1.0F) unclip(g);
        if (maxScroll > 0 && scroll < maxScroll) {                     // (more below: say so)
            String more = Tr.t("settings.more");
            text(g, more, x0 + pw / 2 - this.font.width(more) / 2, vy1 - 9, 0xFFE8C27A, true);
        }
        if (maxScroll > 0) {   // a thin scroll bar
            int bh = Math.max(16, viewH * viewH / (viewH + maxScroll)), by = vy0 + (viewH - bh) * scroll / maxScroll;
            g.fill(x0 + pw - 4, vy0, x0 + pw - 2, vy1, 0x30FFFFFF);
            g.fill(x0 + pw - 4, by, x0 + pw - 2, by + bh, GOLD_DIM);
        }

        // the footer: what saving does, and the buttons
        int fy = y0 + header + viewH + 8;
        g.fill(x0 + 10, fy, x0 + pw - 10, fy + 1, 0x40E8C27A);
        boolean changed = changed(all);
        boolean needRestart = false;
        for (String[] s0 : all) { String[] s = field(s0); if ("restart".equals(s[6]) && com.handsonextras.Config.saved(s[0]) != com.handsonextras.Config.live(s[0])) needRestart = true; }
        String note; int noteCol;
        if (changed) { note = Tr.t("settings.unsaved"); noteCol = 0xFFE0C890; }
        else if (needRestart) { note = Tr.t("settings.saved_restart"); noteCol = 0xFF90E098; }
        else if (savedNow) { note = Tr.t("settings.saved"); noteCol = 0xFF90E098; }
        else { note = Tr.t("settings.restart_note"); noteCol = 0xFF9A8A74; }
        text(g, note, x0 + pw / 2 - this.font.width(note) / 2, fy + 7, noteCol, false);
        int by = fy + 22;
        saveBox = button(g, x0 + pw / 2 - 106, by, 100, changed ? Tr.t("settings.save") : Tr.t("settings.saved_btn"), mx, my, changed, true);
        doneBox = button(g, x0 + pw / 2 + 6, by, 100, changed ? Tr.t("settings.cancel") : Tr.t("settings.done"), mx, my, true, false);
    }

    private static java.lang.reflect.Method mClip, mUnclip;
    private static boolean clipTried;
    /** Only draw inside this box (GuiGraphics' scissor), if it has one. */
    private static void clip(GuiGraphics g, int x0, int y0, int x1, int y1) {
        try {
            if (!clipTried) {
                clipTried = true;
                for (java.lang.reflect.Method m : GuiGraphics.class.getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if ((m.getName().equals("enableScissor") || m.getName().equals("m_280588_")) && p.length == 4 && p[0] == int.class) mClip = m;
                    if ((m.getName().equals("disableScissor") || m.getName().equals("m_280618_")) && p.length == 0) mUnclip = m;
                }
                if (mClip == null || mUnclip == null) { mClip = null; mUnclip = null; }
            }
            if (mClip != null) mClip.invoke(g, x0, y0, x1, y1);
        } catch (Throwable t) { mClip = null; }
    }
    private static void unclip(GuiGraphics g) { try { if (mUnclip != null) mUnclip.invoke(g); } catch (Throwable ignored) { } }

    private float k = 1.0F;
    private int vw, vh;
    /** How tall the panel is at this width (all of it, no scrolling). */
    private float needed(float w) {
        String[][] all = com.handsonextras.Config.all();
        int pw = (int) Math.min(440, w - 24);
        java.util.List<String> groups = new java.util.ArrayList<>();
        float h = 38 + 52;
        for (String[] s0 : all) { String[] s = field(s0); if (!groups.contains(s[5])) groups.add(s[5]); h += 14 + wrap(s[4], pw - 84).size() * 10 + 10; }
        return h + groups.size() * 18 + 8;
    }

    private boolean changed(String[][] all) {
        for (String[] s : all) if (com.handsonextras.Config.saved(s[0]) != Boolean.TRUE.equals(pick.get(s[0]))) return true;
        return false;
    }

    /** A rounded box (corners cut a pixel). */
    private static void pill(GuiGraphics g, int x, int y, int w, int h, int col) {
        g.fill(x + 1, y, x + w - 1, y + h, col);
        g.fill(x, y + 1, x + 1, y + h - 1, col);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, col);
    }

    private static void corner(GuiGraphics g, int x, int y, int dx, int dy) {
        g.fill(Math.min(x, x + 6 * dx), y, Math.max(x, x + 6 * dx) + 1, y + 1, 0xFFE8C27A);
        g.fill(x, Math.min(y, y + 6 * dy), x + 1, Math.max(y, y + 6 * dy) + 1, 0xFFE8C27A);
    }

    private int[] button(GuiGraphics g, int x, int y, int w, String lab, int mx, int my, boolean active, boolean main) {
        boolean over = active && mx >= x && mx < x + w && my >= y && my < y + 20;
        pill(g, x - 1, y - 1, w + 2, 22, over ? GOLD : (main && active ? GOLD_DIM : 0xFF0A0806));
        int top = active ? (main ? (over ? 0xFF7A5A30 : 0xFF5E4424) : (over ? 0xFF5A4A38 : 0xFF3A3026)) : 0xFF2A241E;
        int bot = active ? (main ? (over ? 0xFF5A4020 : 0xFF443018) : (over ? 0xFF40342A : 0xFF2A221C)) : 0xFF221C18;
        for (int i = 0; i < 20; i++) g.fill(x + (i == 0 || i == 19 ? 1 : 0), y + i, x + w - (i == 0 || i == 19 ? 1 : 0), y + i + 1, mix(top, bot, i / 19.0F));
        text(g, lab, x + w / 2 - this.font.width(lab) / 2, y + 6, active ? (over ? 0xFFFFF0D0 : 0xFFFFFFFF) : 0xFF807060, active);
        return new int[]{x, y, x + w, y + 20};
    }

    private void text(GuiGraphics g, String s, int x, int y, int col, boolean shadow) { g.drawString(this.font, Component.literal(s), x, y, col, shadow); }

    private java.util.List<String> wrap(String s, int w) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String t = line.length() == 0 ? word : line + " " + word;
            if (this.font.width(t) > w && line.length() > 0) { out.add(line.toString()); line = new StringBuilder(word); }
            else line = new StringBuilder(t);
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    private static boolean in(int[] b, double x, double y) { return b != null && x >= b[0] && x < b[2] && y >= b[1] && y < b[3]; }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        x /= k; y /= k;                                                  // (the panel may be scaled down to fit)
        if (button == 0) {
            String[][] all = com.handsonextras.Config.all();
            for (int[] t : toggles) if (in(t, x, y)) {
                String[] s = field(all[t[4]]);
                pick.put(s[0], !Boolean.TRUE.equals(pick.get(s[0])));
                if ("now".equals(s[6])) { java.util.Map<String, Boolean> one = new java.util.HashMap<>(); one.put(s[0], pick.get(s[0])); saveOnly(one); }   // (applies right away: saved as you flip it)
                click(); return true;
            }
            if (in(saveBox, x, y) && changed(all)) { com.handsonextras.Config.save(pick); savedNow = true; click(); return true; }
            if (in(doneBox, x, y)) { click(); onClose(); return true; }
        }
        return super.mouseClicked(x, y, button);
    }

    /** Saves just these (the rest as they are in the file). */
    private static void saveOnly(java.util.Map<String, Boolean> these) {
        java.util.LinkedHashMap<String, Boolean> m = new java.util.LinkedHashMap<>();
        for (String[] s : com.handsonextras.Config.all()) m.put(s[0], com.handsonextras.Config.saved(s[0]));
        m.putAll(these);
        com.handsonextras.Config.save(m);
    }

    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.round(dy * 16)));
        return true;
    }

    private void click() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player != null) mc.player.playSound((net.minecraft.sounds.SoundEvent) (Object) net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 0.4F, 1.0F);
        } catch (Throwable ignored) { }
    }

    @Override
    public void onClose() { if (this.minecraft != null) this.minecraft.setScreen(parent); }

    /** Opens it (from its key). */
    public static void open() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new Settings(mc.screen));
    }

    /** The Config button in the Mods list. */
    public static void register() {
        try {
            net.neoforged.neoforge.client.gui.IConfigScreenFactory f = (mc, parent) -> new Settings(parent);
            Object c = net.neoforged.fml.ModList.get().getModContainerById(com.handsonextras.HandsOnExtras.ID).orElse(null);
            if (c == null) return;
            for (java.lang.reflect.Method m : c.getClass().getMethods())
                if (m.getName().equals("registerExtensionPoint") && m.getParameterCount() == 2 && !java.util.function.Supplier.class.equals(m.getParameterTypes()[1])) { m.invoke(c, net.neoforged.neoforge.client.gui.IConfigScreenFactory.class, f); return; }
            for (java.lang.reflect.Method m : c.getClass().getMethods())
                if (m.getName().equals("registerExtensionPoint") && m.getParameterCount() == 2) { m.invoke(c, net.neoforged.neoforge.client.gui.IConfigScreenFactory.class, (java.util.function.Supplier<Object>) () -> f); return; }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("settings: no Config button in the Mods list: " + t); }
    }
}
