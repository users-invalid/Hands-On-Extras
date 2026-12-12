package com.handsonextras;

import com.pockyl.diegesis.api.client.Floater;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Hands On Extras lives in its own package, so the parts of Hands-On Delight that are package-private (not meant for
 * other mods) are reached here, by reflection, once each.
 */
public final class HO {
    private HO() { }

    private static final String P = "com.pockyl.handson_delight.";
    private static Method mIsPoured, mLiquidColor, mPieces, mBroth, mFrame, mNetReg, mSceneBroth;
    private static Field fAge;

    private static Method m(String cls, String name, Class<?>... args) throws Exception {
        Method m = Class.forName(P + cls).getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
    }

    public static boolean isPoured(ItemStack s) {
        try {
            if (mIsPoured == null) mIsPoured = m("client.KitchenLooks", "isPoured", ItemStack.class);
            return (Boolean) mIsPoured.invoke(null, s);
        } catch (Throwable t) { oops(t); return false; }
    }

    public static int liquidColor(ItemStack s) {
        try {
            if (mLiquidColor == null) mLiquidColor = m("client.KitchenLooks", "liquidColor", ItemStack.class);
            return (Integer) mLiquidColor.invoke(null, s);
        } catch (Throwable t) { oops(t); return 0xFF3F76E4; }
    }

    @SuppressWarnings("unchecked")
    public static List<Floater> cookedPieces(Level level, ItemStack s, int color) {
        try {
            if (mPieces == null) mPieces = m("client.CookedPieces", "of", Level.class, ItemStack.class, int.class);
            return (List<Floater>) mPieces.invoke(null, level, s, color);
        } catch (Throwable t) { oops(t); return java.util.Collections.emptyList(); }
    }

    public static int broth(Level level, ItemStack s) {
        try {
            if (mBroth == null) mBroth = m("client.FoodColors", "broth", Level.class, ItemStack.class);
            return (Integer) mBroth.invoke(null, level, s);
        } catch (Throwable t) { oops(t); return 0xFFB0703A; }
    }

    /** A kitchen motion's own frame(st, dt) (KitchenMotions.Motion is package-private). */
    public static boolean frame(Object motion, StationView st, float dt) {
        try {
            if (mFrame == null) mFrame = m("client.KitchenMotions$Motion", "frame", StationView.class, float.class);
            return (Boolean) mFrame.invoke(motion, st, dt);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof RuntimeException r) throw r;
            if (c instanceof Error er) throw er;
            return true;
        } catch (Throwable t) { oops(t); return true; }
    }

    public static boolean isPour(Object motion) {
        return motion != null && motion.getClass().getName().equals(P + "client.KitchenMotions$Pour");
    }

    public static float motionAge(Object motion) {
        try {
            if (fAge == null) { fAge = Class.forName(P + "client.KitchenMotions$Motion").getDeclaredField("age"); fAge.setAccessible(true); }
            return fAge.getFloat(motion);
        } catch (Throwable t) { oops(t); return 0.0F; }
    }

    public static void setAge(Object motion, float v) {
        try { Field f = motionAgeField(); if (f != null) f.setFloat(motion, v); } catch (Throwable ignored) { oops(ignored); }
    }

    public static Field motionAgeField() {
        try {
            if (fAge == null) { fAge = Class.forName(P + "client.KitchenMotions$Motion").getDeclaredField("age"); fAge.setAccessible(true); }
            return fAge;
        } catch (Throwable t) { oops(t); return null; }
    }

    /** BowlServe.Scene.broth() */
    public static int sceneBroth(Object scene) {
        try {
            if (mSceneBroth == null) { mSceneBroth = Class.forName("com.handsonextras.serve.BowlServe$Scene").getDeclaredMethod("broth"); mSceneBroth.setAccessible(true); }
            return (Integer) mSceneBroth.invoke(scene);
        } catch (Throwable t) { oops(t); return 0; }
    }

    private static final boolean DEBUG = Boolean.getBoolean("handsonextras.debug");
    /** Only with -Dhandsonextras.debug=true: what the pan, board and pots are doing. */
    public static void debug(Object msg) { if (DEBUG && debugLines++ < 2000) System.out.println(msg); }
    private static int debugLines;
    public static boolean isDebug() { return DEBUG; }
    /** Something went wrong (each is said once or a few times at most): always in the log, for bug reports. */
    public static void warn(Object msg) { System.out.println("[HandsOnExtras] " + msg); }

    private static final java.util.Set<String> oopsSeen = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Something of ours failed quietly: logged once per place (so a log shows what's broken). */
    public static void oops(Throwable t) {
        // cheap: no fresh stack walk (that cost a lot when something failed every frame); where it is comes from the
        // failure's own trace, and after the first few hundred nothing more is even looked at
        if (oopsCalls >= 500 || t == null) return;
        oopsCalls++;
        try {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            StackTraceElement[] ct = c.getStackTrace();
            String where = "?";
            for (StackTraceElement e : ct) if (e.getClassName().startsWith("com.handsonextras.")) { where = e.getClassName().replace("com.handsonextras.", "") + "." + e.getMethodName() + ":" + e.getLineNumber(); break; }
            if (oopsSeen.size() < 400 && oopsSeen.add(where + c.getClass().getName())) {
                oopsCalls = Math.max(0, oopsCalls - 1);
                warn("quiet failure in " + where + ": " + c + (ct.length > 0 ? " at " + ct[0] : ""));
            }
        } catch (Throwable ignored) { }
    }
    private static int oopsCalls;

    private static final java.util.Set<String> liveSeen = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** A hook of ours really ran (logged the first time only). */
    public static void live(String what) { if (DEBUG && liveSeen.add(what)) warn("hook live: " + what); }

    private static java.lang.reflect.Method mFocusGet, mFocusStation;
    /** Is this the station you're using right now? Hands-On also runs every station nearby each frame (so they
     *  animate in the world); our hand, stick, bowl and bread code is only for the one on your screen. */
    public static boolean onScreen(Object st) {
        if (st == null) return false;
        try {
            if (mFocusGet == null) {
                Class<?> fc = Class.forName("com.pockyl.diegesis.impl.client.focus.FocusController");
                mFocusGet = fc.getMethod("get"); mFocusStation = fc.getMethod("station");
            }
            Object fc = mFocusGet.invoke(null);
            if (fc == null) return false;
            Object on = mFocusStation.invoke(fc);
            if (on == null) return false;
            if (on == st) return true;
            // (the station may be handed to a behaviour wrapped): the same block is the same station
            if (on instanceof com.pockyl.diegesis.api.client.StationView a && st instanceof com.pockyl.diegesis.api.client.StationView b)
                return a.pos() != null && a.pos().equals(b.pos());
            return false;
        } catch (Throwable t) { oops(t); return true; }
    }

    /** True while a motion of a station that isn't yours is playing (its pour must not move your bottle). */
    public static boolean foreign;

    private static Boolean ownScoop;
    /** Does the installed Hands-On Delight have a bowl scoop of its own (then ours stays out)? */
    public static boolean handsOnHasOwnScoop() {
        if (ownScoop == null) {
            boolean b;
            try { Class.forName(P + "client.BowlServe", false, HO.class.getClassLoader()); b = true; } catch (Throwable t) { b = false; }
            ownScoop = b;
        }
        return ownScoop;
    }

    private static boolean reported;
    /** Once, the first time you're at a station: which of our hooks into Hands-On (and Diegesis) are in place.
     *  Goes in latest.log as "[HandsOnExtras] hooks: ...", so a missing one shows up in any bug report. */
    public static void hookReport() {
        if (reported) return;
        reported = true;
        String[] targets = {"client.BoardBehavior", "client.PotBehavior", "client.KitchenMotions$Pour",
                "station.BoardLogic", "station.PotLogic", "client.KitchenLooks"};
        StringBuilder b = new StringBuilder("hooks:");
        ClassLoader cl = HO.class.getClassLoader();
        for (String t : targets) {
            int n = 0;
            try {
                for (Method m : Class.forName(P + t, false, cl).getDeclaredMethods())
                    if (m.getName().contains("hox$") || m.getName().contains("hod$")) n++;
            } catch (Throwable e) { n = -1; }
            b.append(' ').append(t.substring(t.indexOf('.') + 1)).append('=').append(n);
        }
        warn(b.toString());
    }

    public static Class<?> cls(String name) throws ClassNotFoundException { return Class.forName(P + name); }
}
