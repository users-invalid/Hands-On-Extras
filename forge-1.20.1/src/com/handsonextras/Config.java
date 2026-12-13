package com.handsonextras;

/**
 * Hands On Extras' settings: config/handsonextras.properties (made with its defaults the first time; a setting added
 * in a later version is added to an older file as it is by default). Edit it and restart the game.
 */
public final class Config {
    private Config() { }
    private static final java.io.File FILE = new java.io.File("config", "handsonextras.properties");
    private static java.util.Properties p;

    /** Each setting: its key, default and the comment above it in the file. */
    private static final String[][] SETTINGS = {
        {"useBag", "true", "Use the food bag at the stations (true), or Hands-On's own item strip along the bottom of the screen (false).",
                "Food bag", "Use the food bag at the stations. Off: Hands-On's own item strip along the bottom.", "Stations", "now"},
        {"showChopMastery", "true", "Show your chopping mastery (how close you are to the best chance of a clean split, the extra plank)\n# above your hotbar after each split at a chopping block, and a chat message at 25 / 50 / 75 / 100%.",
                "Chopping mastery messages", "Show your mastery above the hotbar after each split, and a chat message at 25 / 50 / 75 / 100%.", "Stations", "now"},
        {"threeDBuckets", "true", "Buckets in 3D in your hand, inventory and the world (true / false). At the stations they stay 3D.",
                "3D buckets", "Buckets in 3D in your hand, inventory, the world and at the stations. Off: normal flat buckets.", "Looks", "now"},
        {"handsOnPour", "true", "3D bottles at the stations: you uncork, tip and pour them yourself (true), or everything as Hands-On normally does it (false).",
                "3D bottles", "3D bottles at the stations that you uncork, tip and pour yourself. Off: everything as Hands-On normally does it.", "Looks", "now"},
        {"threeDBread", "true", "3D bread and sandwiches on the cutting board, finished with a click (true), or Hands-On's own flat look (false).",
                "3D bread", "Sandwiches on the cutting board in 3D, finished with a click on the board. Off: Hands-On's own look, made by itself.", "Looks", "now"},
        {"fullArms", "false", "Your arms at the stations: false = Hands-On style (a forearm reaching in), true = full arms (a long arm reaching in from the bottom corner, as far as your hand goes).",
                "Full arms", "Long arms reaching in from the bottom corners of the screen, all the way to your hand. Off: Hands-On style forearms.", "Looks", "now"},
    };

    /** The food bag at the stations; false: Hands-On's own item strip along the bottom instead. */
    public static boolean useBag() { return onDisk != null ? saved("useBag") : bool("useBag", true); }   // (instant: the stations' scenes are reloaded when it changes)
    /** Show your chopping mastery (in % of the best) after each split at a chopping block, and a message at 25 / 50 / 75 / 100%. */
    public static boolean showChopMastery() { return onDisk != null ? saved("showChopMastery") : bool("showChopMastery", true); }
    /** Buckets (vanilla and Extra Delight's) in 3D in your hand, inventory and the world. (At the stations they're always 3D.) */
    /** Bottles at the stations: you uncork and pour them yourself; false: Hands-On's own automatic pour. Changes right away. */
    public static boolean handsOnPour() { return onDisk != null ? saved("handsOnPour") : bool("handsOnPour", true); }
    public static boolean threeDBread() { return onDisk != null ? saved("threeDBread") : bool("threeDBread", true); }
    public static boolean threeDBuckets() { return onDisk != null ? saved("threeDBuckets") : bool("threeDBuckets", true); }
    /** Full arms (long, from the bottom corners, reaching all the way); false: Hands-On style. Changes right away (read from what's saved). */
    public static boolean fullArms() { return onDisk != null ? saved("fullArms") : bool("fullArms", false); }

    /** Every setting: {key, default, file comment, name in the settings screen, its line there, its group there, now or restart}. A new one added here shows up in the screen by itself. */
    public static String[][] all() { return SETTINGS; }
    /** What the file says now (may differ from what this game is running with, until a restart). */
    public static boolean saved(String key) {
        String v = (onDisk != null ? onDisk : props()).getProperty(key);
        return v != null && v.trim().equalsIgnoreCase("true");
    }
    /** What this game is running with. */
    public static boolean live(String key) { return bool(key, false); }
    private static java.util.Properties onDisk;
    /** Writes these settings to the file (they take effect after a restart). */
    public static synchronized void save(java.util.Map<String, Boolean> values) {
        props();
        java.util.Properties d = new java.util.Properties();
        d.putAll(onDisk != null ? onDisk : p);
        for (java.util.Map.Entry<String, Boolean> e : values.entrySet()) d.setProperty(e.getKey(), String.valueOf(e.getValue()));
        StringBuilder b = new StringBuilder("# Hands On Extras settings (restart the game after changing them)\n");
        for (String[] s : SETTINGS) b.append("\n# ").append(s[2]).append("\n").append(s[0]).append("=").append(d.getProperty(s[0], s[1])).append("\n");
        String bagWas = (onDisk != null ? onDisk : p).getProperty("useBag", "true");
        try { FILE.getParentFile().mkdirs(); java.nio.file.Files.writeString(FILE.toPath(), b.toString()); onDisk = d; HO.warn("settings saved: " + values); }
        catch (Throwable t) { HO.oops(t); }
        if (!bagWas.trim().equalsIgnoreCase(d.getProperty("useBag", "true").trim())) reloadScenes();
    }
    /** The bag on or off: the stations' scenes (with or without Hands-On's item strip) are loaded again, as F3+T does. */
    private static void reloadScenes() {
        try {
            Class<?> mc = Class.forName("net.minecraft.client.Minecraft");
            Object game = null;
            for (String n : new String[]{"getInstance", "m_91087_"}) try { game = mc.getMethod(n).invoke(null); break; } catch (NoSuchMethodException ignored) { }
            if (game == null) return;
            java.lang.reflect.Method reload = null;
            for (String n : new String[]{"reloadResourcePacks", "m_91391_"}) try { reload = mc.getMethod(n); break; } catch (NoSuchMethodException ignored) { }
            if (reload == null) return;
            final Object g = game; final java.lang.reflect.Method r = reload;
            ((java.util.concurrent.Executor) g).execute(() -> { try { r.invoke(g); } catch (Throwable t) { HO.oops(t); } });
            HO.warn("the bag was turned " + (useBag() ? "on" : "off") + ": reloading the stations");
        } catch (Throwable t) { HO.oops(t); }
    }

    private static synchronized java.util.Properties props() {
        if (p != null) return p;
        p = new java.util.Properties();
        for (String[] s : SETTINGS) p.setProperty(s[0], s[1]);
        try {
            StringBuilder add = new StringBuilder();
            if (FILE.exists()) {
                java.util.Properties have = new java.util.Properties();
                try (java.io.Reader r = java.nio.file.Files.newBufferedReader(FILE.toPath())) { have.load(r); }
                p.putAll(have);
                for (String[] s : SETTINGS) if (!have.containsKey(s[0])) add.append("\n# ").append(s[2]).append("\n").append(s[0]).append("=").append(s[1]).append("\n");
                if (add.length() > 0) java.nio.file.Files.writeString(FILE.toPath(), add.toString(), java.nio.file.StandardOpenOption.APPEND);
            } else {
                FILE.getParentFile().mkdirs();
                add.append("# Hands On Extras settings (restart the game after changing them)\n");
                for (String[] s : SETTINGS) add.append("\n# ").append(s[2]).append("\n").append(s[0]).append("=").append(s[1]).append("\n");
                java.nio.file.Files.writeString(FILE.toPath(), add.toString());
            }
        } catch (Throwable t) { HO.oops(t); }
        return p;
    }
    private static boolean bool(String k, boolean d) {
        String v = props().getProperty(k);
        return v == null ? d : v.trim().equalsIgnoreCase("true");
    }
}
