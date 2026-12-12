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

    /** (1.21: ResourceLocation's constructor is private) "ns", "path" -> ns:path. */
    public static net.minecraft.resources.ResourceLocation rl(String ns, String path) { return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ns, path); }
    /** (1.21: items carry components, not NBT) this item's own data (a copy), or null when it has none. */
    public static net.minecraft.nbt.CompoundTag tag(net.minecraft.world.item.ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        net.minecraft.world.item.component.CustomData d = s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return d == null || d.isEmpty() ? null : d.copyTag();
    }
    /** Changes this item's own data (made if it has none; dropped again if it ends up empty). */
    public static void editTag(net.minecraft.world.item.ItemStack s, java.util.function.Consumer<net.minecraft.nbt.CompoundTag> f) {
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, s, f);
    }
    /** (1.21: vertices are built field by field) one vertex, the old all-in-one way. */
    /** (1.21.1) lights for our own hand-shaded 3D on the screen (axe, hammer, split log): both lights along the up normal
     *  we give their faces, so the game adds no shading of its own (its 1.21.1 screen lights left them near black at some
     *  angles; on 1.20.1 they came out right). Their faces' own shade values do all the shading. */
    public static void flatLights() {
        com.mojang.blaze3d.systems.RenderSystem.setShaderLights(new org.joml.Vector3f(0.0F, 1.0F, 0.0F), new org.joml.Vector3f(0.0F, 1.0F, 0.0F));
    }
    public static void vtx(com.mojang.blaze3d.vertex.VertexConsumer vc, float x, float y, float z, float r, float g, float b, float a,
                           float u, float v, int overlay, int light, float nx, float ny, float nz) {
        int c = ((int) (Math.max(0.0F, Math.min(1.0F, a)) * 255.0F) << 24) | ((int) (Math.max(0.0F, Math.min(1.0F, r)) * 255.0F) << 16)
                | ((int) (Math.max(0.0F, Math.min(1.0F, g)) * 255.0F) << 8) | (int) (Math.max(0.0F, Math.min(1.0F, b)) * 255.0F);
        vc.addVertex(x, y, z, c, u, v, overlay, light, nx, ny, nz);   // (all at once: Shade can see it)
    }
    /** (1.21: extra models are looked up as "standalone" model locations) one of our (or Hands-On Delight's) models. */
    public static net.minecraft.client.resources.model.BakedModel model(net.minecraft.resources.ResourceLocation rl) {
        net.minecraft.client.resources.model.ModelManager mm = net.minecraft.client.Minecraft.getInstance().getModelManager();
        return mm.getModel(net.minecraft.client.resources.model.ModelResourceLocation.standalone(rl));
    }
    private static final java.util.Map<Class<?>, java.lang.reflect.Method> FRAMES = new java.util.concurrent.ConcurrentHashMap<>();
    /** (1.21: Hands-On Delight's KitchenMotions.Motion is no longer public) motion.frame(station, dt). */
    public static boolean motionFrame(Object m, com.pockyl.diegesis.api.client.StationView st, float dt) {
        try {
            java.lang.reflect.Method f = FRAMES.computeIfAbsent(m.getClass(), c -> {
                for (Class<?> k = c; k != null; k = k.getSuperclass())
                    for (java.lang.reflect.Method x : k.getDeclaredMethods())
                        if (x.getName().equals("frame") && x.getParameterCount() == 2) { x.setAccessible(true); return x; }
                for (Class<?> i : c.getInterfaces())
                    for (java.lang.reflect.Method x : i.getDeclaredMethods())
                        if (x.getName().equals("frame") && x.getParameterCount() == 2) { x.setAccessible(true); return x; }
                return null;
            });
            return f != null && (Boolean) f.invoke(m, st, dt);
        } catch (Throwable t) { oops(t); return false; }
    }
    /** Food you can eat (1.21: a component on the item). */
    public static boolean edible(net.minecraft.world.item.ItemStack s) {
        return s != null && !s.isEmpty() && s.has(net.minecraft.core.component.DataComponents.FOOD);
    }
    /** "ns:path" (or "path": minecraft:path). */
    public static net.minecraft.resources.ResourceLocation rl(String id) { return net.minecraft.resources.ResourceLocation.parse(id); }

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
