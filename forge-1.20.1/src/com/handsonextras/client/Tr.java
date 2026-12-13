package com.handsonextras.client;

/** Our on-screen hints, in the game's language (assets/handsonextras/lang/<language>.json; English if a line's missing). */
public final class Tr {
    private Tr() {}
    public static String t(String key, Object... a) {
        String k = "handsonextras.msg." + key;
        try { String s = net.minecraft.client.resources.language.I18n.m_118938_(k, a); return s == null ? k : s; } catch (Throwable t) { return k; }
    }
}
