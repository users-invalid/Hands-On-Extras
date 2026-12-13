package com.handsonextras.client;

/** Our on-screen hints, in the game's language (assets/handsonextras/lang/<language>.json; English if a line's missing). */
public final class Tr {
    private Tr() {}
    public static String t(String key, Object... a) {
        String k = "handsonextras.msg." + key;
        try { String s = net.minecraft.client.resources.language.I18n.get(k, a); return s == null ? k : s; } catch (Throwable t) { return k; }
    }
    /** The translation, or this English when there's no line for it. */
    public static String or(String key, String english, Object... a) {
        String r = t(key, a);
        return r.equals("handsonextras.msg." + key) ? english : r;
    }
}
