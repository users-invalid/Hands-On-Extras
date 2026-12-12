package com.handsonextras.client;

import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The pan: when a steak (any meat) on it is done, your left hand comes in on its own with a pinch of salt and
 * sprinkles it over: grains fall from your fingers and land on the meat as little white specks, with a sizzle. Then
 * your arm goes away and you take it as usual. Just a show (nothing in the world changes); your right hand stays yours.
 */
public final class PanSalt {
    private PanSalt() { }

    private static final Random R = new Random();
    private static boolean on, wasDone;
    private static float t;
    private static long lastNs;
    private static StationView st;
    private static ItemStack doneFor = ItemStack.f_41583_;
    private static java.lang.reflect.Method mDone;
    private static java.lang.reflect.Field fShown;

    private static final List<float[]> grains = new ArrayList<>();   // falling: x, y, vy, targetY, piece, offX, offY, colour
    private static final List<float[]> specks = new ArrayList<>();   // landed: piece, offX, offY, colour, size, age
    private static float[] pieceX = new float[8], pieceY = new float[8];
    private static final float[] axX = new float[8], axY = new float[8], azX = new float[8], azY = new float[8];
    private static final boolean[] affOk = new boolean[8];
    private static final float[] baseLen = new float[8];
    /** A point on piece p's flat (a along its x, b along its z) on screen; without its flat, a and b are just screen offsets. */
    private static float[] onPiece(int p, float a, float b) {
        if (!affOk[p]) return new float[]{pieceX[p] + a, pieceY[p] + b};
        return new float[]{pieceX[p] + a * axX[p] + b * azX[p], pieceY[p] + a * axY[p] + b * azY[p]};
    }
    /** ...and back: a screen point as (a, b) on piece p. */
    private static float[] toPiece(int p, float x, float y) {
        float dx = x - pieceX[p], dy = y - pieceY[p];
        if (!affOk[p]) return new float[]{dx, dy};
        float det = axX[p] * azY[p] - azX[p] * axY[p];
        return new float[]{(dx * azY[p] - azX[p] * dy) / det, (axX[p] * dy - dx * axY[p]) / det};
    }
    private static boolean[] pieceOn = new boolean[8];
    private static float nextTick, nextGrain;
    private static boolean sizzled;
    private static float speckFade = -1.0F;

    private static final float T_IN = 0.55F, T_SPRINKLE1 = 2.9F, T_OUT = 3.45F, T_END = 4.2F;

    /** Meat: a steak or any cut of meat (not fish, not eggs). */
    private static boolean meat(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try {
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null) return false;
            for (String no : new String[]{"foods/raw_fish", "foods/cooked_fish", "foods/fish"}) if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "c", no))) return false;
            for (String yes : new String[]{"foods/raw_meat", "foods/cooked_meat", "foods/meat", "foods/raw_meats", "foods/cooked_meats"}) if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "c", yes))) return true;   // (any mod's meat, by the common tags)
            String p = k.m_135815_();
            for (String no : new String[]{"egg", "fish", "salmon", "cod", "tuna", "shrimp", "crab", "squid", "sandwich", "burger", "soup", "stew", "pie"})
                if (p.contains(no)) return false;
            for (String yes : new String[]{"steak", "beef", "pork", "mutton", "lamb", "chicken", "venison", "ham", "bacon", "cutlet",
                    "chop", "rib", "patty", "sausage", "meat", "loin", "brisket", "tenderloin", "drumstick", "wing"})
                if (p.contains(yes)) return true;
            return false;
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    private static final boolean[] wasDoneSlot = new boolean[8];
    private static final ItemStack[] lastItem = new ItemStack[8];
    private static int saltSlot = -1;                     // which spot on the station is being salted
    private static final java.util.ArrayDeque<Integer> queued = new java.util.ArrayDeque<>();
    private static String kind = "";
    private static final java.util.Map<String, java.lang.reflect.Method> doneM = new java.util.HashMap<>();
    private static final java.util.Map<String, java.lang.reflect.Field> shownF = new java.util.HashMap<>();
    private static String saidStation = "";

    /** (HandCursor, at a station, each frame, before your right arm) watch the pan / stove / grill; salt meat as it's done. */
    static void frame(StationView s, Object behavior, GuiGraphics g, Minecraft mc) {
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        if (behavior == null) { away(); return; }
        if (now - beatNs > 3_000_000_000L) { beatNs = now; beat = true; }
        String name = behavior.getClass().getSimpleName();
        String k = name.startsWith("Skillet") ? "pan" : name.startsWith("Stove") ? "stove" : name.startsWith("Grill") ? "grill" : "";
        if (!name.equals(saidStation)) { saidStation = name; com.handsonextras.HO.debug("[HOD-PAN] at " + name + (k.isEmpty() ? " (no salt here)" : " (salt when meat's done: " + k + ")")); }
        if (k.isEmpty()) { away(); return; }
        boolean fresh = s != st || !k.equals(kind);
        if (fresh) { away(); st = s; kind = k; }
        int slots = k.equals("pan") ? 1 : k.equals("stove") ? 6 : 2;
        boolean[] done = new boolean[slots];
        ItemStack[] item = new ItemStack[slots];
        try {
            // straight from the station's own state (what it really holds), as the pan itself reads it
            if (mState == null) mState = s.getClass().getMethod("state");
            Object state = mState.invoke(s);
            if (mGetItem == null) for (java.lang.reflect.Method m : state.getClass().getMethods()) {
                if (m.getName().equals("getItem") && m.getParameterCount() == 1) mGetItem = m;
                if (m.getName().equals("data") && m.getParameterCount() == 0) mData = m;
            }
            java.lang.reflect.Method getItem = mGetItem, data = mData;
            net.minecraft.world.level.Level level = Minecraft.m_91087_().f_91073_;
            for (int i = 0; i < slots; i++) {
                Object ref = slotRef(k, i);
                Object it = ref == null || getItem == null ? null : getItem.invoke(state, ref);
                item[i] = it instanceof ItemStack is ? is : ItemStack.f_41583_;
                if (item[i].m_41619_()) { done[i] = false; continue; }
                if (k.equals("pan")) {
                    boolean ready = false;
                    try {
                        if (readyKey == null) readyKey = (String) Class.forName("com.pockyl.handson_delight.station.SkilletStation").getField("READY").get(null);
                        Object tag = data == null ? null : data.invoke(state);
                        if (tag != null) {
                            if (mBool == null) mBool = tag.getClass().getMethod("m_128471_", String.class);
                            ready = (Boolean) mBool.invoke(tag, readyKey);
                        }
                    } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                    done[i] = ready || isDone("SkilletCooking", level, item[i]) || cookedLooking(item[i]);
                } else if (k.equals("stove")) done[i] = isDone("StoveCooking", level, item[i]) || cookedLooking(item[i]);
                else done[i] = cookedLooking(item[i]);
            }
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!saidFail) { saidFail = true; com.handsonextras.HO.debug("[HOD-PAN] couldn't read the " + k + ": " + e); }
            return;
        }
        for (int i = 0; i < slots; i++) {                               // (what's on it, as it changes: for finding out why)
            String key = (item[i].m_41619_() ? "-" : String.valueOf(ForgeRegistries.ITEMS.getKey(item[i].m_41720_()))) + (done[i] ? " done" : "");
            if (!key.equals(seen[i])) { seen[i] = key; com.handsonextras.HO.debug("[HOD-PAN] " + k + " spot " + i + ": " + key + (meat(item[i]) ? " (meat)" : "")); }
        }
        if (beat) { beat = false; StringBuilder b = new StringBuilder("[HOD-PAN] still at the " + k + ":");
            for (int i = 0; i < slots; i++) b.append(" [").append(i).append("] ").append(seen[i]);
            b.append(on ? " (salting now)" : "").append(queued.isEmpty() ? "" : " queued " + queued);
            com.handsonextras.HO.debug(b); }
        float W = g.m_280182_(), H = g.m_280206_();
        // which spots just became done (with meat on): salt them, one after another
        for (int i = 0; i < slots; i++) {
            String sk = spotKey(s, i);
            if (!done[i]) salted.remove(sk);                            // raw / empty again: the next one gets salt
            boolean was = salted.containsKey(sk);                       // (done while you were away still gets salt, once)
            if (done[i] && !was && meat(item[i])) {
                salted.put(sk, Boolean.TRUE);
                if (!queued.contains(i) && !(on && saltSlot == i)) queued.add(i);
                com.handsonextras.HO.debug("[HOD-PAN] " + ForgeRegistries.ITEMS.getKey(item[i].m_41720_()) + " is done (" + k + " spot " + i + "): a pinch of salt");
            }
            wasDoneSlot[i] = done[i];
        }
        findPieces(s, k, slots);
        usedFallback = null;
        if (k.equals("pan") && !item[0].m_41619_() && !pieceOnSlot(0)) panFallback(s);
        if (!on && !queued.isEmpty()) {
            int q = queued.peek();
            if (item[q].m_41619_()) { queued.poll(); waitNs = 0L; }          // taken off before we got to it
            else if (pieceOnSlot(q)) {
                queued.poll(); waitNs = 0L; saltSlot = q;
                com.handsonextras.HO.debug("[HOD-PAN] salting spot " + q + ": aiming at " + (usedFallback != null ? "the " + usedFallback : "its pieces"));
                on = true; t = 0.0F; nextTick = 0.0F; nextGrain = T_IN + 0.25F; sizzled = false; speckFade = -1.0F;
                specks.removeIf(sp -> slotOf((int) sp[0]) == saltSlot);
                doneFor = item[q].m_41777_();
            } else {                                                    // not on screen yet (the view's still opening): wait for it
                if (waitNs == 0L) waitNs = now;
                if (now - waitNs > 5_000_000_000L) { queued.poll(); waitNs = 0L; com.handsonextras.HO.debug("[HOD-PAN] salting spot " + q + ": can't find it on screen, skipped"); }
            }
        }
        // meat taken off a spot: its specks go with it
        for (int i = 0; i < slots; i++) if (item[i].m_41619_() || !pieceOnSlot(i)) { final int ii = i; specks.removeIf(sp -> slotOf((int) sp[0]) == ii); }
        if (on) {
            if (!pieceOnSlot(saltSlot)) { on = false; grains.clear(); }
            else {
                t += dt;
                if (t >= T_IN && t < T_SPRINKLE1) {
                    while (t >= nextGrain) {                            // grains off your fingertips, down your forearm
                        nextGrain += 0.006F;
                        float[] tg = target(H);
                        if (tg == null) break;
                        // x, y, from x, from y, falling, -, -, -, piece, a, b (its spot on the meat), colour, size, -, time, how long
                        float[] f = fingers(W, H);              // straight down from your pinch onto the meat
                        float fx = f[0] + (R.nextFloat() - 0.5F) * H * 0.012F, fy = f[1] + (R.nextFloat() - 0.5F) * H * 0.006F;
                        grains.add(new float[]{fx, fy, fx, fy, 1.0F, 0, 0, 0, tg[0], tg[1], tg[2],
                                Float.intBitsToFloat(R.nextFloat() < 0.75F ? 0xFFFFFF : R.nextBoolean() ? 0xF2F0EA : 0xDCD8CF),
                                R.nextFloat() < 0.8F ? 0.5F : 1.0F, R.nextFloat(), 0.0F, 0.22F + R.nextFloat() * 0.12F});
                    }
                    if (t >= nextTick) { nextTick = t + 0.11F; sfx("block.sand.fall", 0.35F, 1.9F + R.nextFloat() * 0.2F); }
                    if (!sizzled && t >= T_IN + 0.35F) { sizzled = true; sfx("block.fire.extinguish", 0.18F, 2.0F); sfx("block.lava.pop", 0.3F, 1.6F); }
                }
                if (t >= T_END) { on = false; }                          // (the salt stays on the meat till you take it)
            }
        }
        if (speckFade >= 0.0F) {                                        // the specks melt in after a while
            speckFade += dt;
            if (speckFade > 6.0F) { specks.clear(); speckFade = -1.0F; }
        }
        draw(g, mc, W, H, dt);
    }
    private static boolean saidFail, beat;
    private static long waitNs;
    private static long beatNs;
    private static final java.util.Map<String, Boolean> salted = new java.util.HashMap<>();
    private static String spotKey(StationView s, int i) {
        Object p = null;
        try { p = s.pos(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return (p == null ? String.valueOf(System.identityHashCode(s)) : p.toString()) + "#" + i;
    }
    private static final java.util.Map<String, Object> refs = new java.util.HashMap<>();
    /** The station's slot for spot i: the pan's one, the stove's and grill's place(i). */
    private static Object slotRef(String k, int i) {
        return refs.computeIfAbsent(k + i, x -> {
            try {
                if (k.equals("pan")) return Class.forName("com.pockyl.handson_delight.station.SkilletStation").getField("PAN_SLOT").get(null);
                String c = k.equals("stove") ? "StoveStation" : "GrillStation";
                return Class.forName("com.pockyl.handson_delight.station." + c).getMethod("place", int.class).invoke(null, i);
            } catch (Throwable e) { com.handsonextras.HO.oops(e); com.handsonextras.HO.debug("[HOD-PAN] no slot for " + k + " " + i + ": " + e); return null; }
        });
    }
    private static final java.util.Map<String, java.lang.reflect.Method> doneOf = new java.util.HashMap<>();
    private static boolean isDone(String cls, net.minecraft.world.level.Level level, ItemStack item) {
        try {
            java.lang.reflect.Method m = doneOf.computeIfAbsent(cls, c -> {
                try { return Class.forName("com.pockyl.handson_delight.station." + c).getMethod("isDone", net.minecraft.world.level.Level.class, ItemStack.class, boolean.class); }
                catch (Throwable e) { com.handsonextras.HO.oops(e); return null; }
            });
            return m != null && (Boolean) m.invoke(null, level, item, false);
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }
    private static String readyKey;
    private static java.lang.reflect.Method mState, mGetItem, mData, mBool;
    private static final String[] seen = new String[8];
    private static float pieceSpread = 0.07F;

    /** Looks cooked: cooked_/grilled/roast/steak in its name. */
    private static boolean cookedLooking(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try {
            String p = ForgeRegistries.ITEMS.getKey(s.m_41720_()).m_135815_();
            return p.contains("cooked") || p.contains("grilled") || p.contains("roast") || p.contains("seared") || p.equals("steak") || p.endsWith("_steak");
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }

    static void away() {
        on = false; grains.clear(); specks.clear(); speckFade = -1.0F; queued.clear(); saltSlot = -1; waitNs = 0L;
    }

    private static int pieceCount = 4;
    /** Piece node i belongs to which spot: the pan's are all one spot; the stove's and grill's are one each. */
    private static int slotOf(int piece) { return kind.equals("pan") ? 0 : piece; }
    private static boolean pieceOnSlot(int slot) {
        for (int i = 0; i < pieceCount; i++) if (pieceOn[i] && slotOf(i) == slot) return true;
        return false;
    }
    private static final boolean[] baseLenSeen = new boolean[8];
    private static void findPieces(StationView s, String k, int slots) {
        pieceCount = k.equals("pan") ? 4 : slots;
        pieceSpread = k.equals("pan") ? 0.07F : 0.045F;
        for (int i = 0; i < 8; i++) pieceOn[i] = false;
        for (int i = 0; i < pieceCount; i++) {
            pieceOn[i] = false;
            final int pi = i;
            baseLenSeen[i] = false;
            s.node("piece_" + i).ifPresent(n -> {
                if (!n.isVisible()) return;
                baseLenSeen[pi] = true;
                try {
                    Vector3f p = n.sceneMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
                    float[] sp = HandCursor.screenOfSceneKey(s, "panPiece" + pi, p.x, p.y, p.z);
                    if (sp != null) { pieceX[pi] = sp[0]; pieceY[pi] = sp[1]; pieceOn[pi] = true; }
                    // the meat's own flat (its x and z, in the scene): the salt sits on that, so it moves, tilts and flips with it
                    affOk[pi] = false;
                    if (sp != null) {
                        Vector3f ex = n.sceneMatrix().transformPosition(new Vector3f(1.0F, 0.0F, 0.0F)), ez = n.sceneMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 1.0F));
                        ex.set(ex.x - p.x, ex.y - p.y, ex.z - p.z); ez.set(ez.x - p.x, ez.y - p.y, ez.z - p.z);
                        float lx = (float) Math.sqrt(ex.x * ex.x + ex.y * ex.y + ex.z * ex.z), lz = (float) Math.sqrt(ez.x * ez.x + ez.y * ez.y + ez.z * ez.z);
                        if (lx > 1e-5F && lz > 1e-5F) {
                            if (baseLen[pi] <= 0.0F) baseLen[pi] = Math.max(lx, lz);   // its size when first seen: the swell then grows the salt with it
                            float kk = 0.12F / baseLen[pi];
                            ex.set(ex.x * kk, ex.y * kk, ex.z * kk); ez.set(ez.x * kk, ez.y * kk, ez.z * kk);
                            float[] sx = HandCursor.screenOfSceneKey(s, "panPieceX" + pi, p.x + ex.x, p.y + ex.y, p.z + ex.z);
                            float[] sz = HandCursor.screenOfSceneKey(s, "panPieceZ" + pi, p.x + ez.x, p.y + ez.y, p.z + ez.z);
                            if (sx != null && sz != null) {
                                axX[pi] = sx[0] - sp[0]; axY[pi] = sx[1] - sp[1]; azX[pi] = sz[0] - sp[0]; azY[pi] = sz[1] - sp[1];
                                float det = axX[pi] * azY[pi] - azX[pi] * axY[pi];
                                affOk[pi] = Math.abs(det) > 0.5F && Math.abs(det) < 1e6F;
                            }
                        }
                    }
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            });
            if (!baseLenSeen[i]) baseLen[i] = 0.0F;                     // (gone: measure it again when it's back)
        }
    }
    /** No pieces found for the pan: aim at the pan's middle (its oil, or the pan itself). */
    private static void panFallback(StationView s) {
        for (String id : new String[]{"oil", "pan", "food"}) {
            java.util.Optional<NodeView> on = s.node(id);
            if (on.isEmpty()) continue;
            try {
                Vector3f p = on.get().sceneMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
                float[] sp = HandCursor.screenOfSceneKey(s, "panMid", p.x, p.y + 0.5F, p.z);
                if (sp != null) { pieceX[0] = sp[0]; pieceY[0] = sp[1]; pieceOn[0] = true; affOk[0] = false; usedFallback = id; return; }
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
    }
    private static String usedFallback;

    private static float[] middle() {
        float x = 0, y = 0; int n = 0;
        for (int i = 0; i < pieceCount; i++) if (pieceOn[i] && slotOf(i) == saltSlot) { x += pieceX[i]; y += pieceY[i]; n++; }
        return n == 0 ? new float[]{0, 0} : new float[]{x / n, y / n};
    }

    private static float smooth(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x * x * (3.0F - 2.0F * x); }

    /** Your left hand, Salt Bae: up high to the right of the meat, wrist cocked, forearm sloping down over it. */
    private static float[] hand(float W, float H) {
        float[] m = middle();
        float px = m[0] - H * 0.01F, py = m[1] - H * 0.19F;          // a hand's height over the meat
        boolean sprinkling = t >= T_IN && t < T_SPRINKLE1;
        float u = sprinkling ? (t - T_IN) / (T_SPRINKLE1 - T_IN) : 0.0F;
        float sweep = sprinkling ? (float) Math.sin(u * Math.PI * 3.0) * H * 0.045F : 0.0F;     // drifting across the meat
        float rub = sprinkling ? (float) Math.sin(t * 40.0) * H * 0.003F : 0.0F;               // fingers rubbing
        float x = px + sweep, y = py + rub - (sprinkling ? (float) Math.sin(u * Math.PI) * H * 0.03F : 0.0F);
        float shX = W * 0.08F, shY = H + 30.0F;
        float ox = shX + (x - shX) * 0.04F, oy = shY + (y - shY) * 0.04F;
        float k = t < T_IN ? smooth(t / T_IN) : t > T_SPRINKLE1 ? 1.0F - smooth((t - T_SPRINKLE1) / (T_OUT - T_SPRINKLE1)) : 1.0F;
        return new float[]{ox + (x - ox) * k, oy + (y - oy) * k};
    }
    /** The arm's lean (the same as HandCursor.arm works it out), plus the cocked wrist. */
    private static float twist(float W, float H) {
        float[] h = hand(W, H);
        float dx = W * 0.08F - h[0], dy = H + 30.0F - h[1];
        float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
        float base = (float) Math.atan2(-dx / d, dy / d);                 // the way the arm would point (to your shoulder)
        boolean sprinkling = t >= T_IN && t < T_SPRINKLE1;
        float flick = sprinkling ? (float) Math.sin(t * 9.0) * 0.04F : 0.0F;
        float want = base + flick * 0.5F;                               // just your arm, as it comes (a little wrist flick)
        float k = t < T_IN ? smooth(t / T_IN) : t > T_SPRINKLE1 ? 1.0F - smooth((t - T_SPRINKLE1) / (T_OUT - T_SPRINKLE1)) : 1.0F;
        return (want - base) * k;
    }
    /** Your pinch: the fingertips at the end of your arm. */
    private static float[] fingers(float W, float H) {
        float[] h = hand(W, H);
        return new float[]{h[0] + H * 0.006F, h[1] + H * 0.004F};
    }
    /** Down the forearm (from the hand toward the shoulder), and its top side. */
    private static float[] armDir(float W, float H) {
        float[] h = hand(W, H);
        float dx = W * 0.08F - h[0], dy = H + 30.0F - h[1];
        float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
        float th = (float) Math.atan2(-dx / d, dy / d) + twist(W, H);
        float ux = (float) -Math.sin(th), uy = (float) Math.cos(th);
        float nx = -uy, ny = ux;                                        // across the arm: the outside (right) edge
        if (nx < 0) { nx = -nx; ny = -ny; }
        return new float[]{h[0], h[1], ux, uy, nx, ny};
    }
    /** Where a grain lands: anywhere over the meat (an oval around all of it), as piece + offset. */
    private static float[] target(float H) {
        float minX = 1e9F, maxX = -1e9F, minY = 1e9F, maxY = -1e9F; int n = 0;
        for (int i = 0; i < pieceCount; i++) if (pieceOn[i] && slotOf(i) == saltSlot) {
            minX = Math.min(minX, pieceX[i]); maxX = Math.max(maxX, pieceX[i]); minY = Math.min(minY, pieceY[i]); maxY = Math.max(maxY, pieceY[i]); n++;
        }
        if (n == 0) return null;
        float cx = (minX + maxX) / 2, cy = (minY + maxY) / 2 - H * 0.012F;
        float rx = (maxX - minX) / 2 + H * (kind.equals("pan") ? 0.08F : 0.04F), ry = (maxY - minY) / 2 + H * (kind.equals("pan") ? 0.036F : 0.02F);
        double a = R.nextDouble() * Math.PI * 2, r = Math.pow(R.nextDouble(), 0.6);   // (a bit thicker in the middle, never past the edge)
        float x = cx + (float) (Math.cos(a) * r) * rx, y = cy + (float) (Math.sin(a) * r) * ry;
        int best = -1; float bd = 1e9F;                                  // stick it to the nearest piece (so it moves with it)
        for (int i = 0; i < pieceCount; i++) if (pieceOn[i] && slotOf(i) == saltSlot) {
            float d = (pieceX[i] - x) * (pieceX[i] - x) + (pieceY[i] - y) * (pieceY[i] - y);
            if (d < bd) { bd = d; best = i; }
        }
        float[] ab = toPiece(best, x, y);
        return new float[]{best, ab[0], ab[1]};
    }

    private static void draw(GuiGraphics g, Minecraft mc, float W, float H, float dt) {
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(0.0F, 0.0F, 330.0F);
        float[] ad = on && t < T_OUT ? armDir(W, H) : null;
        float halfW = Math.max(36.0F, H * 0.17F) * 0.5F;
        for (java.util.Iterator<float[]> it = grains.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            int p = (int) c[8];
            if (c[4] != 1.0F) {                                         // running down the outside of your forearm
                if (ad == null) c[4] = 1.0F;
                else {
                    c[5] += c[6] * dt;
                    c[6] += H * 0.7F * dt;                              // picking up speed
                    float edge = halfW * (0.92F + 0.1F * (float) Math.sin(c[5] * 0.2F + c[13] * 30.0F));
                    c[0] = ad[0] + ad[2] * c[5] + ad[4] * edge;
                    c[1] = ad[1] + ad[3] * c[5] + ad[5] * edge;
                    c[4] = 2.0F;
                    if (c[5] >= c[7]) { c[4] = 1.0F; c[2] = c[0]; c[3] = c[1]; c[14] = 0.0F; }   // off your arm: onto the meat
                    continue;
                }
                c[2] = c[0]; c[3] = c[1]; c[14] = 0.0F;
            }
            if (!pieceOn[p]) { it.remove(); continue; }
            c[14] += dt;                                                // falling from where it left (c[2], c[3]) to its spot
            float u = Math.min(1.0F, c[14] / c[15]);
            float[] tp = onPiece(p, c[9], c[10]);
            float tx = tp[0], ty = tp[1];
            c[0] = c[2] + (tx - c[2]) * (1.0F - (1.0F - u) * (1.0F - u));
            c[1] = c[3] + (ty - c[3]) * u * u - (float) Math.sin(u * Math.PI) * H * 0.015F;
            if (u >= 1.0F) {                                            // landed: a speck right on the meat
                if (specks.size() < 900) specks.add(new float[]{p, c[9], c[10], c[11], c[12], 0.0F});   // lands, then melts right in
                it.remove();
            }
        }
        for (float[] c : grains) if (c[4] != 0.0F)                    // the grains: under your arm (it's in front)
            dot(g, c[0], c[1], c[12], 0xFF000000 | (Float.floatToRawIntBits(c[11]) & 0xFFFFFF));
        // the specks on the meat (they follow it)
        float fade = speckFade < 0.0F ? 1.0F : 1.0F - smooth((speckFade - 3.5F) / 2.5F);
        for (java.util.Iterator<float[]> it = specks.iterator(); it.hasNext(); ) {
            float[] sp = it.next();
            sp[5] += dt;
            if (sp[5] > 0.5F) { it.remove(); continue; }               // gone in half a second
            int p = (int) sp[0];
            if (!pieceOn[p]) continue;
            int a = Math.round((1.0F - smooth(sp[5] / 0.5F)) * 230.0F);
            if (a <= 0) continue;
            float[] q = onPiece(p, sp[1], sp[2]);
            dot(g, q[0], q[1], sp[4], (a << 24) | (Float.floatToRawIntBits(sp[3]) & 0xFFFFFF));
        }
        ps.m_85849_();
        // your left arm, pinching
        if (on && t < T_OUT) {
            float[] h = hand(W, H);
            HandCursor.leftArm(g, mc, h[0], h[1], twist(W, H), 0.75F);
        }

    }

    /** A tiny square (down to half a GUI pixel). */
    private static void dot(GuiGraphics g, float x, float y, float size, int col) {
        com.mojang.blaze3d.vertex.PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_85841_(0.5F, 0.5F, 1.0F);
        int s2 = Math.max(1, Math.round(size * 2.0F)), x2 = Math.round(x * 2.0F), y2 = Math.round(y * 2.0F);
        g.m_280509_(x2, y2, x2 + s2, y2 + s2, col);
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
