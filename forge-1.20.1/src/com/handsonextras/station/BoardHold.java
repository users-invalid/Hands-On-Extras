package com.handsonextras.station;

import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Server side: a dish finished by a bucket (caramel into bottles, milk onto cereal, ...) isn't made the moment the
 * bucket lands. The board waits until you've poured it (the client then sends "assemble"). If you walk away before
 * that, everything on the board goes back to you, nothing used up.
 *
 * Hooked into BoardLogic: finishIfWanted()'s assemble() call, and onClose()'s publish() call.
 */
public final class BoardHold {
    private BoardHold() {}

    /** Who put the bucket on (the board waits for their pour). */
    private static final Map<Object, Object> holder = new WeakHashMap<>();

    /** How many of the board's sauce bottles have been poured (the client says so when each pour ends). */
    private static final Map<Object, Integer> poured = new WeakHashMap<>();
    private static final Map<Object, Long> holdSince = new WeakHashMap<>();

    /** The client's "assemble" after a pour: those bottles are poured now; the dish is made if it's complete. */
    public static void pourDone(Object logic, Object ctx) {
        try {
            int b = bottles(ctx);
            Object who;
            synchronized (holder) { poured.put(logic, b); who = holder.remove(logic); holdSince.remove(logic); pouring.remove(logic); }
            com.handsonextras.HO.debug("[HOD-BOARD] poured: " + b + " bottle(s) done" + (who != null ? ", the waiting dish is made" : ""));
            if (who != null) assembleUnlessPouring(logic, ctx, who);    // (only a dish that was waiting for this pour; a sandwich then waits for your click)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** After Hands-On's assemble(): if the board is empty the dish was made, so a new one starts with nothing poured. */
    public static void madeMaybe(Object logic, Object ctx) {
        try { if (layers(ctx).isEmpty()) synchronized (holder) { poured.remove(logic); holdSince.remove(logic); slammed.remove(logic); pouring.remove(logic); } } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static final Map<Object, Long> pendSince = new WeakHashMap<>();
    /** A sauce bottle on the board not poured yet (up to 20 s): nothing more goes on until it's poured and put away. */
    /** Players who have 3D bottles off (their client says so at the board): Hands-On's own pour, nothing waits for it. */
    private static final Map<Object, Boolean> plain = new WeakHashMap<>();
    /** (the client's "hox_3d") 3D bottles on or off for this player. */
    private static final Map<Object, Boolean> plainBuckets = new WeakHashMap<>();
    private static boolean isPlainBuckets(Object player) { if (player == null) return false; synchronized (holder) { return plainBuckets.containsKey(player); } }
    private static final Map<Object, Boolean> plainBread = new WeakHashMap<>();
    private static boolean isPlainBread(Object player) { if (player == null) return false; synchronized (holder) { return plainBread.containsKey(player); } }
    /** (an "assemble" sent by Hands-On itself) a whole sandwich waits for the click instead: true = held. */
    public static boolean slamGate(Object logic, Object ctx, Object player) {
        try {
            if (isPlainBread(player) || !waitsForSlam(logic, ctx)) return false;
            synchronized (holder) { holder.put(logic, player); }
            com.handsonextras.HO.warn("[HOD-BOARD] sandwich ready (after the pour): waits for your click");
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    public static void mode(Object logic, Object ctx, Object player, boolean on, boolean buckets, boolean bread) {
        Object who;
        synchronized (holder) { if (on) plain.remove(player); else plain.put(player, true); if (buckets) plainBuckets.remove(player); else plainBuckets.put(player, true); if (bread) plainBread.remove(player); else plainBread.put(player, true); pouring.remove(logic); who = holder.get(logic); }
        com.handsonextras.HO.warn("[HOD-BOARD] the board was told: 3D bottles " + (on ? "on" : "off") + ", 3D buckets " + (buckets ? "on" : "off") + ", 3D bread " + (bread ? "on" : "off"));
        if (!on && who == player) pourDone(logic, ctx);           // (a dish waiting for a pour that won't come now: made)
    }
    private static boolean isPlain(Object player) { if (player == null) return false; synchronized (holder) { return plain.containsKey(player); } }

    /** A bottle being poured right now (the client says when it starts and when it's done): the board takes no other clicks. */
    private static final Map<Object, Long> pouring = new WeakHashMap<>();
    public static void pouringNow(Object logic) { synchronized (holder) { pouring.put(logic, System.currentTimeMillis()); } }
    /** Only while a pour is actually going (at most 20 s); a bottle just sitting on the board can be taken back off. */
    public static boolean pourPending(Object logic, Object ctx, Object player) {
        if (isPlain(player)) return false;
        synchronized (holder) {
            Long since = pouring.get(logic);
            if (since == null) return false;
            if (System.currentTimeMillis() - since > 20_000L) { pouring.remove(logic); return false; }
            return true;
        }
    }

    private static final Map<Object, Long> slammed = new WeakHashMap<>();   // (when it was slammed: it counts for this sandwich only)
    /** A whole sandwich on the board, its last piece not a top slice of bread (that click already was the slam), not slammed yet. */
    private static boolean waitsForSlam(Object logic, Object ctx) throws Exception {
        List<?> ls = layers(ctx);
        java.util.List<net.minecraft.world.item.Item> items = new java.util.ArrayList<>();
        for (Object o : ls) if (o instanceof ItemStack s && !s.isEmpty()) items.add(s.getItem());
        // a new sandwich being started (one piece or none on the board): the last one's slam no longer counts. Before, it
        // was only forgotten when the board was emptied by making it, so a sandwich taken off by hand left it behind and
        // the next one was made at once, with no click and no animation.
        if (items.size() < 2) { synchronized (holder) { slammed.remove(logic); } return false; }
        synchronized (holder) {
            Long at = slammed.get(logic);
            if (at != null && System.currentTimeMillis() - at < 60_000L) return false;   // (just slammed: being made now, or waiting on its pour)
            slammed.remove(logic);
        }
        String last = String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(items.get(items.size() - 1)));
        if (last.contains("bread") || last.contains("bun") || last.contains("bagel") || last.contains("toast")) return false;
        return com.handsonextras.Recipes.sandwichComplete(items);
    }
    /** (the client's "hox_slam": you clicked the waiting sandwich) made now. */
    public static void slam(Object logic, Object ctx, Object player) {
        Object who;
        synchronized (holder) { slammed.put(logic, System.currentTimeMillis()); who = holder.get(logic); }
        com.handsonextras.HO.debug("[HOD-BOARD] slam: the sandwich is made");
        assembleUnlessPouring(logic, ctx, who != null ? who : player);
    }

    private static int bottles(Object ctx) throws Exception {
        int n = 0;
        for (Object o : layers(ctx)) if (o instanceof ItemStack s && com.handsonextras.Bottles.bottled(s)) n++;
        return n;
    }

    /** Replaces assemble(ctx, player) in finishIfWanted(). */
    public static void assembleUnlessPouring(Object logic, Object ctx, Object player) {
        try {
            int b = bottles(ctx);
            int ok; synchronized (holder) { ok = poured.getOrDefault(logic, 0); if (ok > b) poured.put(logic, ok = b); }
            if (isPlain(player)) ok = b;                            // (3D bottles off: Hands-On's own pour, nothing to wait for)
            if (!(hasBucket(ctx) && !isPlainBuckets(player)) && b > ok) {                        // a sauce waited on for over 20 s (you left, or the pour never came): made anyway, never stuck
                Long since; synchronized (holder) { since = holdSince.get(logic); }
                if (since != null && System.currentTimeMillis() - since > 20_000L) { synchronized (holder) { poured.put(logic, b); holdSince.remove(logic); } ok = b; }
            }
            boolean bucketWait = hasBucket(ctx) && !isPlainBuckets(player);   // (3D buckets off: Hands-On's own bucket pour, nothing to wait for)
            if (bucketWait || b > ok) {                             // a bucket, or a sauce bottle not poured yet: wait for the pour
                synchronized (holder) { holdSince.putIfAbsent(logic, System.currentTimeMillis()); }
                synchronized (holder) { holder.put(logic, player); }
                com.handsonextras.HO.warn("[HOD-BOARD] dish waits for the pour (bucket " + bucketWait + ", bottles " + b + ", poured " + ok + ")");
                return;
            }
            if (!isPlainBread(player) && waitsForSlam(logic, ctx)) {                         // a sandwich all on: made when you click the board (the slam), not by itself
                synchronized (holder) { holder.put(logic, player); }
                com.handsonextras.HO.debug("[HOD-BOARD] sandwich ready: waits for your click");
                return;
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BOARD] hold check failed: " + t);
        }
        call(logic, "assemble", ctx, player);
    }

    /** Replaces publish(ctx) in onClose(): the one who was to pour has gone, so their things go back to them. */
    public static void closed(Object logic, Object ctx) {
        try {                                                      // a skewer in the making: it all goes back to you
            Collection<?> users = (Collection<?>) find(ctx.getClass(), "users", 0).invoke(ctx);
            List<?> ls = layers(ctx);
            if ((users == null || users.isEmpty()) && !ls.isEmpty() && ls.get(0) instanceof ItemStack s0 && isStick(s0)) {
                Object who = nearestPlayer(ctx);
                if (who != null) {
                    int n = 0;
                    while (n++ < 16 && !layers(ctx).isEmpty()) call(logic, "take", ctx, who);
                    com.handsonextras.HO.debug("[HOD-BOARD] left with a skewer half made: given back (" + (n - 1) + ")");
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.debug("[HOD-BOARD] skewer give-back: " + t);
        }
        try {
            Object who;
            synchronized (holder) { who = holder.get(logic); }
            if (who != null) {
                Collection<?> users = (Collection<?>) find(ctx.getClass(), "users", 0).invoke(ctx);
                if (users == null || !users.contains(who)) {
                    synchronized (holder) { holder.remove(logic); }
                    if (!hasBucket(ctx)) { synchronized (holder) { holder.put(logic, who); } }   // (a sauce: keep waiting for its pour; see the time-out in assembleUnlessPouring)
                    else {
                        int n = 0;
                        while (n++ < 16 && !layers(ctx).isEmpty()) call(logic, "take", ctx, who);
                        com.handsonextras.HO.debug("[HOD-BOARD] left before pouring: board things given back (" + (n - 1) + ")");
                    }
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.debug("[HOD-BOARD] close: " + t);
        }
        call(logic, "publish", ctx);
    }

    /** The player nearest the board (the one who just walked away from it). */
    private static Object nearestPlayer(Object ctx) {
        try {
            Object level = find(ctx.getClass(), "level", 0).invoke(ctx), pos = find(ctx.getClass(), "pos", 0).invoke(ctx);
            double px = ((Number) pos.getClass().getMethod("m_123341_").invoke(pos)).doubleValue() + 0.5;
            double py = ((Number) pos.getClass().getMethod("m_123342_").invoke(pos)).doubleValue() + 0.5;
            double pz = ((Number) pos.getClass().getMethod("m_123343_").invoke(pos)).doubleValue() + 0.5;
            Object best = null; double bd = 12.0 * 12.0;
            for (Object p : (List<?>) level.getClass().getMethod("m_6907_").invoke(level)) {
                double x = (Double) p.getClass().getMethod("m_20185_").invoke(p), y = (Double) p.getClass().getMethod("m_20186_").invoke(p), z = (Double) p.getClass().getMethod("m_20189_").invoke(p);
                double d = (x - px) * (x - px) + (y - py) * (y - py) + (z - pz) * (z - pz);
                if (d < bd) { bd = d; best = p; }
            }
            return best;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-BOARD] who left: " + t); return null; }
    }

    static boolean isStick(ItemStack s) {
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem());
            String n = k == null ? "" : k.getPath();
            if (s.getItem().isEdible()) return false;          // a finished dish on a stick (barbecue_stick ...) is food, not a stick
            return n.equals("stick") || n.contains("skewer") || n.endsWith("_stick") && !n.contains("butter") && !n.contains("cinnamon");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static boolean hasBucket(Object ctx) throws Exception {
        for (Object o : layers(ctx)) {
            if (o instanceof ItemStack s && com.handsonextras.Bottles.bucketed(s)) return true;
        }
        return false;
    }

    private static List<?> layers(Object ctx) throws Exception {
        Object state = find(ctx.getClass(), "state", 0).invoke(ctx);
        Class<?> logicC = Class.forName("com.pockyl.handson_delight.station.BoardLogic");
        for (Method m : logicC.getMethods()) {
            if (m.getName().equals("layers") && m.getParameterCount() == 1) return (List<?>) m.invoke(null, state);
        }
        return List.of();
    }

    private static Method find(Class<?> c, String name, int params) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == params) { m.setAccessible(true); return m; }
        }
        for (Class<?> i : c.getInterfaces()) {
            for (Method m : i.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == params) return m;
        }
        throw new IllegalStateException("no " + name);
    }

    private static void call(Object logic, String name, Object... args) {
        try {
            find(logic.getClass(), name, args.length).invoke(logic, args);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BOARD] " + name + " failed: " + t);
        }
    }
}
