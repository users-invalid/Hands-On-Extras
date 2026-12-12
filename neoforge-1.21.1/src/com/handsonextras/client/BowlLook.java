package com.handsonextras.client;

import com.pockyl.diegesis.api.client.Floater;
import com.pockyl.diegesis.api.scene.Visual;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3f;
import java.util.IdentityHashMap;
import java.util.Map;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;

/**
 * Looks for the serving bowl: a 3D bowl, a 3D soup in the pot's broth colour, and the pot's own chunks.
 * Every step writes a "[HOD-BOWL]" line to the game log so a failure can be found.
 */
public final class BowlLook {
    private static final boolean FLIP = Boolean.getBoolean("handson_delight.bowl_flip");
    private static final int FALLBACK = 0xB0A070;
    private static volatile int rgb = FALLBACK;
    private static boolean filling;
    private static List<Floater> floaters = List.of();
    private static List<Floater> potPieces = List.of();
    private static int next;
    private static int count;
    private static final Set<String> said = new HashSet<>();

    private BowlLook() {}

    private static void log(String msg) {
        com.handsonextras.HO.debug("[HOD-BOWL] " + msg);
    }

    /** Logs a message only the first time it is seen (keeps per-frame calls from flooding the log). */
    private static void once(String msg) {
        if (said.size() < 400 && said.add(msg)) log(msg);
    }

    private static ResourceLocation model(String name) {
        return com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/" + name + (FLIP ? "_flip" : ""));
    }

    private static String modelState(String path) {
        try {
            ModelManager mm = Minecraft.getInstance().getModelManager();
            BakedModel m = com.handsonextras.HO.model(com.handsonextras.HO.rl("handson_delight", path));
            if (m == null) return "null";
            return m == mm.getMissingModel() ? "MISSING" : "loaded";
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return "check failed: " + t;
        }
    }

    /** Replaces CookedPieces.of(...) inside PotBehavior.pieces(): same call, but remembers the pot's chunks. */
    public static List<Floater> pieces(Level level, ItemStack stack, int color) {
        List<Floater> r = com.handsonextras.HO.cookedPieces(level, stack, color);
        potPieces = r == null ? List.of() : r;
        once("pot chunks for dish: " + potPieces.size());
        return r;
    }

    /** Replaces BowlServe.itemsOf(level, dish, n): the chunk slots follow the pot's own chunk list. */
    @SuppressWarnings("unchecked")
    public static List<Item> itemsOf(Level level, ItemStack dish, int n) {
        next = 0;
        List<Floater> src = potPieces;
        String from = "pot";
        if (src == null || src.isEmpty()) {
            from = "recomputed";
            try {
                src = com.handsonextras.HO.cookedPieces(level, dish, com.handsonextras.HO.broth(level, dish));
            } catch (Throwable t) { com.handsonextras.HO.oops(t);
                log("recompute chunks failed: " + t);
                src = List.of();
            }
        }
        floaters = src == null ? List.of() : src;
        int m = floaters.isEmpty() ? 0 : n;               // every slot gets a chunk, the pot's chunks taking turns
        count = m;
        log("bowl chunk slots=" + n + " chunks(" + from + ")=" + floaters.size() + " using=" + m);
        if (m > 0) {
            ArrayList<Item> out = new ArrayList<>();
            for (int i = 0; i < m; i++) out.add(dish.getItem());
            return out;
        }
        try {
            Method mm = Class.forName("com.handsonextras.serve.BowlServe").getDeclaredMethod("itemsOf", Level.class, ItemStack.class, int.class);
            mm.setAccessible(true);
            List<Item> r = (List<Item>) mm.invoke(null, level, dish, n);
            log("no pot chunks, fell back to ingredient sprites: " + (r == null ? 0 : r.size()));
            return r;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            log("fallback itemsOf failed: " + t);
            return List.of();
        }
    }

    /** Replaces Visual.ofItem(bit) for the bowl's chunk nodes: the pot's own chunk (sprite, colour, size class). */
    public static Visual chunk(Item fallback) {
        try {
            if (floaters == null || floaters.isEmpty()) {
                once("chunk: no pot chunks, using item sprite");
                return Visual.ofItem(fallback);
            }
            int at = (next++) % floaters.size();
            Floater f = floaters.get(at);
            String path = f.sprite().getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            String size = f.size() >= 1.5f ? "l" : f.size() >= 1.0f ? "m" : "s";
            String mp = "diegesis/bowl/chunk_" + name + "_" + size;
            once("chunk: sprite=" + path + " size=" + f.size() + " model=" + mp + " state=" + modelState(mp));
            return Visual.ofModel(com.handsonextras.HO.rl("handson_delight", mp)).withTint(0xFF000000 | f.color());
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            log("chunk failed: " + t);
            return Visual.ofItem(fallback);
        }
    }

    // drawn over the world like the bag (never into a wall); not while it's down in the pot (it'd show through the pot)
    private static NodeView topFor;
    private static boolean topNow;
    private static void bowlOnTop(NodeView bowl, boolean top) {
        try {
            if (bowl == topFor && top == topNow) return;
            topFor = bowl; topNow = top;
            StationView st = HandCursor.currentStation();
            bowl.setOnTop(top);
            if (st == null) return;
            st.node("bowl_food").ifPresent(n -> n.setOnTop(top));
            for (int i = 0; i < 8; i++) st.node("bowl_bit_" + i).ifPresent(n -> n.setOnTop(top));
            for (int i = 0; i < 64; i++) { java.util.Optional<NodeView> w = st.node("bowl_wake_" + i); if (w.isEmpty()) break; w.get().setOnTop(top); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** Replaces Visual.ofItem(bowlItem) for the node "bowl". */
    public static Visual bowl(Item ignored) {
        once("bowl model state=" + modelState("diegesis/bowl/bowl" + (FLIP ? "_flip" : "")));
        return Visual.ofModel(model("bowl")).withAnchor(new org.joml.Vector3f(8.0F, 8.0F, 8.0F));
    }

    /** Replaces Visual.ofItem(foodItem) for the node "bowl_food": the soup, translucent so it fades in as the bowl fills. */
    public static Visual soup(Item ignored) {
        once("soup model state=" + modelState("diegesis/bowl/soup" + (FLIP ? "_flip" : "")));
        return Visual.ofModel(model("soup")).withAnchor(new org.joml.Vector3f(8.0F, 8.0F, 8.0F)).asTranslucent();
    }

    /** Wraps Scene.broth(): remembers the pot's soup colour on its way through. */
    public static int tap(Object scene) {
        int b = com.handsonextras.HO.sceneBroth(scene);
        int c = b & 0xFFFFFF;
        if (!filling) rgb = c == 0 ? FALLBACK : c;
        return b;
    }

    /** Wraps MathLite.clamp(fill, 0, 1) in show(): once the bowl has any soup in it, its colour is locked. */
    public static float fillTap(float v, float lo, float hi) {
        float r = Math.max(lo, Math.min(hi, v));
        if (r > 0.5f) once("bowl filled past half");
        filling = r > 0.001f;
        return r;
    }

    /** The soup tint (RGB, no alpha): the pot's broth colour. */
    public static int rgb() {
        return rgb;
    }

    // ---------------------------------------------------------------- chunks floating in the bowl
    // Everything here is in the 3D bowl model's own pixels (the bowl is drawn centred on its node with the soup
    // facing +z), and turned into the scene through the bowl node's own matrix: so the walls are the real bowl's
    // walls, whatever size, place or tilt the bowl has.
    private static NodeView bowlNode;
    private static float bowlScale = 0.3F;
    private static final Vector3f O = new Vector3f(), EX = new Vector3f(), EY = new Vector3f(), EZ = new Vector3f();
    private static float lastOX = Float.NaN, lastOY, lastOZ, velX, velY, velZ, accLX, accLY;
    private static long lastFrame;
    private static float frameDt = 0.016F;
    private static final Map<NodeView, Integer> bitIndex = new IdentityHashMap<>();
    private static final int N = 8;
    private static final float[][] chunk = new float[N][4];   // per chunk: x, y on the soup (model px), vx, vy
    private static final boolean[] placed = new boolean[N];
    private static final long T0 = System.nanoTime();
    private static final float WALL = 3.1F;      // soup is ~4.8 px across from the middle, chunks ~1.6 px half-size
    private static final float SURFACE = 2.9F;   // clearly above the soup (soup top is model z 10.2)
    private static final float GAP = 1.75F;      // chunks never get closer than this (centre to centre, bowl pixels)   // just above the soup's top (model z 10.4, centre 8)

    private static final float GRIP_PX = 5.0F;
    private static float gripPerPx, gripUX, gripUZ;   // the rim is ~5.5 px from the middle of the bowl model

    /** Replaces StationView.cursorOn(...) in BowlServe.carry(): the hand holds the bowl by its rim (its middle-right
     *  side), so the bowl's middle sits one rim-radius away from the hand, away from the arm. */
    public static java.util.Optional<Vector3f> gripCursor(StationView st, float y) {
        java.util.Optional<Vector3f> r = st.cursorOn(y);
        try {
            float gw = HandCursor.guiW, gh = HandCursor.guiH;
            if (r.isEmpty() || gw <= 0 || gh <= 0) return r;
            float mx = HandCursor.mouseGX, my = HandCursor.mouseGY;
            float dx = 1.0F, dy = 0.0F;                               // the hand holds the bowl's right side, halfway up
            java.util.Optional<Vector3f> p0 = st.screenOn(mx / gw, my / gh, y);
            java.util.Optional<Vector3f> p1 = st.screenOn((mx + dx * 20.0F) / gw, (my + dy * 20.0F) / gh, y);
            if (p0.isEmpty() || p1.isEmpty()) return r;
            float sx = p1.get().x - p0.get().x, sz = p1.get().z - p0.get().z;
            float l = (float) Math.sqrt(sx * sx + sz * sz);
            if (l < 1.0e-5F) return r;
            float perPx = bowlNode != null ? (float) Math.sqrt(EX.x * EX.x + EX.y * EX.y + EX.z * EX.z) : bowlScale;
            if (!(perPx > 0) || perPx > 4.0F) perPx = bowlScale;
            if (gripPerPx <= 0) gripPerPx = perPx;
            gripPerPx += (perPx - gripPerPx) * 0.03F;                   // follows size changes slowly, ignores the pulse
            float ux = sx / l, uz = sz / l;
            if (gripUX == 0 && gripUZ == 0) { gripUX = ux; gripUZ = uz; }
            gripUX += (ux - gripUX) * 0.2F; gripUZ += (uz - gripUZ) * 0.2F;
            float ul = (float) Math.hypot(gripUX, gripUZ);
            float R = GRIP_PX * gripPerPx;
            Vector3f c = r.get();
            return java.util.Optional.of(new Vector3f(c.x - gripUX / ul * R, c.y, c.z - gripUZ / ul * R));
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return r;
        }
    }

    /** Replaces the bowl node's moveTo in BowlServe.show(): remembers the bowl node. */
    private static int orbitCount;

    public static void bowlAt(NodeView n, float x, float y, float z, float t) {
        n.moveTo(x, y, z, t);
        bowlOnTop(n, !(x > 1.0F && x < 15.0F && z > 1.0F && z < 15.0F));
        orbitCount = 0;                                   // the chunks are placed right after this, in order
        bowlNode = n;
        long now = System.nanoTime();
        if (lastFrame != 0 && now - lastFrame < 4_000_000L) return;   // called twice in one frame: keep this frame's numbers
        frameDt = lastFrame == 0 ? 0.016F : Math.max(0.004F, Math.min(0.05F, (now - lastFrame) / 1.0e9F));
        lastFrame = now;
        try {
            org.joml.Matrix4fc m = n.sceneMatrix();
            Vector3f o = m.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
            Vector3f ex = m.transformPosition(new Vector3f(1.0F, 0.0F, 0.0F));
            Vector3f ey = m.transformPosition(new Vector3f(0.0F, 1.0F, 0.0F));
            Vector3f ez = m.transformPosition(new Vector3f(0.0F, 0.0F, 1.0F));
            set(O, o.x, o.y, o.z);
            set(EX, ex.x - o.x, ex.y - o.y, ex.z - o.z);
            set(EY, ey.x - o.x, ey.y - o.y, ey.z - o.z);
            set(EZ, ez.x - o.x, ez.y - o.y, ez.z - o.z);
            if (Float.isNaN(lastOX)) { lastOX = o.x; lastOY = o.y; lastOZ = o.z; }
            // velocity and acceleration, smoothed (frame-time jitter otherwise turns into big random kicks)
            float sv = Math.min(1.0F, frameDt * 20.0F);
            float vx = velX + ((o.x - lastOX) / frameDt - velX) * sv;
            float vy = velY + ((o.y - lastOY) / frameDt - velY) * sv;
            float vz = velZ + ((o.z - lastOZ) / frameDt - velZ) * sv;
            float ax = (vx - velX) / frameDt, ay = (vy - velY) / frameDt, az = (vz - velZ) / frameDt;
            velX = vx; velY = vy; velZ = vz; lastOX = o.x; lastOY = o.y; lastOZ = o.z;
            // the bowl's acceleration, in the bowl's own pixels
            float lx = EX.x * EX.x + EX.y * EX.y + EX.z * EX.z, ly = EY.x * EY.x + EY.y * EY.y + EY.z * EY.z;
            float nax = lx > 0 ? (ax * EX.x + ay * EX.y + az * EX.z) / lx : 0;
            float nay = ly > 0 ? (ax * EY.x + ay * EY.y + az * EY.z) / ly : 0;
            float am = (float) Math.hypot(nax, nay), cap = 60.0F;
            if (am > cap) { nax *= cap / am; nay *= cap / am; }
            float sa = Math.min(1.0F, frameDt * 12.0F);
            accLX += (nax - accLX) * sa;
            accLY += (nay - accLY) * sa;
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            bowlNode = null;
        }
    }

    private static void set(Vector3f v, float x, float y, float z) { v.x = x; v.y = y; v.z = z; }

    /** Replaces the bowl node's scaleTo in BowlServe.show(). */
    public static void bowlScale(NodeView n, float s, float t) {
        bowlScale = s;
        n.scaleTo(s, t);
    }

    /** Replaces the bowl's setTint in BowlServe.show(): no blinking while you carry a full bowl (it flashed
     *  between warm yellow and white): always its own colours. */
    public static void bowlTint(NodeView n, int argb) {
        n.setTint(-1);
    }

    /** Replaces the soup node's rotateTo in BowlServe.show(). The soup is shaped to the square bowl, so it doesn't
     *  turn (turning swept its corners round into a circle, past the walls); its own picture swirls instead. */
    public static void soupRot(NodeView n, float x, float y, float z, float t) {
        n.rotateTo(x, y, z, t);
    }

    /** Replaces the bowl node's rotateTo in BowlServe.show(). */
    public static void bowlRot(NodeView n, float x, float y, float z, float t) {
        bowlPitch = x; bowlRoll = z;
        n.rotateTo(x, y, z, t);
    }

    /** Replaces each chunk's moveTo in BowlServe.bits(): the chunks float on the soup, slide when you move the bowl,
     *  push each other apart and stop at the bowl's wall. */
    public static void orbit(NodeView n, float x, float y, float z, float t) {
        if (bowlNode == null) { n.moveTo(x, y, z, t); return; }
        try {
            int idx = orbitCount++ % N;                  // chunks come in the same order every frame
            float dt = frameDt;
            float[] c = chunk[idx];
            if (!placed[idx]) {
                float a0 = idx * 2.39996F + 0.4F, rr = WALL * (float) Math.sqrt((idx + 0.5F) / N) * 0.9F;   // a sunflower spread
                c[0] = (float) Math.cos(a0) * rr; c[1] = (float) Math.sin(a0) * rr; c[2] = 0; c[3] = 0;
                placed[idx] = true;
            }
            float fa = -accLX * 0.25F, fb = -accLY * 0.25F;            // thrown the other way when the bowl moves
            for (int j = 0; j < N; j++) {                               // don't stack up
                if (j == idx || !placed[j]) continue;
                float da = c[0] - chunk[j][0], db = c[1] - chunk[j][1];
                float d = (float) Math.hypot(da, db);
                if (d < GAP + 0.4F && d > 1e-4F) {
                    float push = (GAP + 0.4F - d) * 14.0F;
                    fa += da / d * push; fb += db / d * push;
                }
            }
            float clock = (System.nanoTime() - T0) / 1.0e9F;             // a lazy drift
            fa += (float) Math.sin(clock * 0.7F + idx * 1.9F) * 0.6F;
            fb += (float) Math.cos(clock * 0.6F + idx * 2.3F) * 0.6F;
            fa -= c[2] * 2.4F; fb -= c[3] * 2.4F;                        // thick soup
            c[2] += fa * dt; c[3] += fb * dt;
            float sp = (float) Math.hypot(c[2], c[3]);
            if (sp > 9.0F) { c[2] *= 9.0F / sp; c[3] *= 9.0F / sp; }   // never fling
            c[0] += c[2] * dt; c[1] += c[3] * dt;
            // hard rule: chunks don't overlap. Push this one fully clear of every other, and stop the closing speed.
            for (int pass = 0; pass < 2; pass++) {
                for (int j = 0; j < N; j++) {
                    if (j == idx || !placed[j]) continue;
                    float da = c[0] - chunk[j][0], db = c[1] - chunk[j][1];
                    float d = (float) Math.hypot(da, db);
                    if (d >= GAP) continue;
                    if (d < 1e-4F) { da = (float) Math.cos(idx); db = (float) Math.sin(idx); d = 1.0F; }
                    float nx = da / d, ny = db / d, need = GAP - d;
                    c[0] += nx * need; c[1] += ny * need;
                    float vn = c[2] * nx + c[3] * ny;
                    if (vn < 0) { c[2] -= vn * nx; c[3] -= vn * ny; }
                }
                float rr0 = (float) Math.hypot(c[0], c[1]);
                if (rr0 > WALL) { c[0] *= WALL / rr0; c[1] *= WALL / rr0; }
            }
            float r = (float) Math.hypot(c[0], c[1]);
            if (r > WALL) {                                              // the bowl's wall
                float nx = c[0] / r, ny = c[1] / r;
                c[0] = nx * WALL; c[1] = ny * WALL;
                float vn = c[2] * nx + c[3] * ny;
                if (vn > 0) { c[2] -= 1.5F * vn * nx; c[3] -= 1.5F * vn * ny; }
            }
            // into the scene through the bowl's own matrix; chunk nodes are moved relative to their spot (8,8,8)
            float px = O.x + EX.x * c[0] + EY.x * c[1] + EZ.x * SURFACE;
            float py = O.y + EX.y * c[0] + EY.y * c[1] + EZ.y * SURFACE;
            float pz = O.z + EX.z * c[0] + EY.z * c[1] + EZ.z * SURFACE;
            n.moveTo(px - 8.0F, py - 8.0F, pz - 8.0F, t);
            wake(idx, c);
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            n.moveTo(x, y, z, t);
        }
    }

    // ---------------------------------------------------------------- more chunks (8 instead of 4)

    /** Replaces the BITS array in BowlServe's static init: eight chunk nodes. */
    public static String[] bitNames() {
        String[] r = new String[N];
        for (int i = 0; i < N; i++) r[i] = "bowl_bit_" + i;
        return r;
    }

    /** Replaces BIT_SPOTS in BowlServe's static init: where each chunk lands when it leaps in. */
    public static float[][] bitSpots() {
        float[][] r = new float[N][];
        for (int i = 0; i < N; i++) {
            float a = i * 2.39996F, rr = 3.4F * (float) Math.sqrt((i + 0.5F) / N);
            r[i] = new float[]{(float) Math.cos(a) * rr, 1.6F + (float) Math.sin(a) * rr * 0.5F};
        }
        return r;
    }

    // ---------------------------------------------------------------- wakes: a little V of foam behind moving chunks

    private static final int WAKE = 4;                       // dots per chunk: two pairs, the V of a boat's wake
    private static float bowlPitch, bowlRoll;
    private static long lastWake;
    private static boolean wakesShown;
    private static StationView wakeStation;
    private static final NodeView[] wakeNodes = new NodeView[N * WAKE];
    private static final float[] wakeDir = new float[N * 2];
    private static final float[] wakeStrength = new float[N];

    private static NodeView wakeNode(StationView st, int i) {
        if (st != wakeStation) { java.util.Arrays.fill(wakeNodes, null); java.util.Arrays.fill(dressed, false); shownNow.clear(); wakeStation = st; }
        NodeView n = wakeNodes[i];
        if (n == null) { n = st.node("bowl_wake_" + i).orElse(null); wakeNodes[i] = n; }
        return n;
    }

    private static final float[] lagX = new float[N], lagY = new float[N], ripT = new float[N];
    private static final boolean[] dressed = new boolean[N * WAKE];
    // how a roll command turns the wake quad inside the soup: seen angle = sigma * command + kappa (found by measuring)
    private static int calib;            // 0..5: measuring; 6: done
    private static float sigma = 1.0F, kappa = 90.0F, calA, calB;




    private static void dress(NodeView n, int i, String model) {
        if (dressed[i]) return;
        n.setVisual(Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/" + model))
                .withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)).asTranslucent());
        dressed[i] = true;
    }

    /** setVisible only when it changes (each call can make the scene do work). */
    private static final java.util.Map<NodeView, Boolean> shownNow = new java.util.IdentityHashMap<>();
    private static void show(NodeView n, boolean on) {
        Boolean was = shownNow.get(n);
        if (was != null && was == on) return;
        shownNow.put(n, on);
        n.setVisible(on);
        if (on) n.setEnabled(false);
    }

    private static void place(NodeView n, float bx, float by, float lift) {
        float z = SURFACE + lift;
        float px = O.x + EX.x * bx + EY.x * by + EZ.x * z;
        float py = O.y + EX.y * bx + EY.y * by + EZ.y * z;
        float pz = O.z + EX.z * bx + EY.z * by + EZ.z * z;
        n.moveTo(px - 8.0F, py - 8.0F, pz - 8.0F, 0.0F);
    }

    private static void wake(int idx, float[] c) {
        StationView st = HandCursor.currentStation();
        if (st == null) return;
        NodeView bowlNode = st.node("bowl").orElse(null);
        if (bowlNode == null || !bowlNode.isVisible()) filling = false;   // no bowl on screen: no foam anywhere (it was showing up on the ladle)
        if (!filling) {                                   // an empty bowl (or one being dipped): no foam at all
            for (int w = 0; w < WAKE; w++) { NodeView n = wakeNode(st, idx * WAKE + w); if (n != null) show(n, false); }
            wakeStrength[idx] = 0.0F;
            return;
        }
        lastWake = System.nanoTime();
        float dt = frameDt;
        float speed = (float) Math.hypot(c[2], c[3]);
        float k = Math.min(1.0F, dt * 8.0F);
        if (speed > 0.05F) {
            wakeDir[idx * 2] += (c[2] / speed - wakeDir[idx * 2]) * k;
            wakeDir[idx * 2 + 1] += (c[3] / speed - wakeDir[idx * 2 + 1]) * k;
        }
        float target = Math.max(0.0F, Math.min(1.0F, (speed - 0.3F) / 2.2F));
        wakeStrength[idx] += (target - wakeStrength[idx]) * Math.min(1.0F, dt * (target > wakeStrength[idx] ? 10.0F : 2.5F));
        float str = wakeStrength[idx];
        float hx = wakeDir[idx * 2], hy = wakeDir[idx * 2 + 1];
        float hl = (float) Math.hypot(hx, hy);
        if (hl > 1e-4F) { hx /= hl; hy /= hl; } else { hx = 1; hy = 0; }
        float heading = (float) Math.toDegrees(Math.atan2(hy, hx));
        // the lingering wake trails the chunk a little, so it bends through turns
        lagX[idx] += (c[0] - lagX[idx]) * Math.min(1.0F, dt * 3.0F);
        lagY[idx] += (c[1] - lagY[idx]) * Math.min(1.0F, dt * 3.0F);
        float lx = c[0] - lagX[idx], ly = c[1] - lagY[idx];
        float lagHeading = Math.hypot(lx, ly) > 0.05F ? (float) Math.toDegrees(Math.atan2(ly, lx)) : heading;
        int foam = foam();

        NodeView ring = wakeNode(st, idx * WAKE + 2);
        NodeView[] smear = {wakeNode(st, idx * WAKE), wakeNode(st, idx * WAKE + 1), wakeNode(st, idx * WAKE + 3)};

        for (NodeView n : smear) if (n != null) show(n, false);     // just the ripples

        // --- a ripple ring that keeps spreading out from the chunk while it moves
        if (ring != null) {
            dress(ring, idx * WAKE + 2, "ripple");
            ripT[idx] = (ripT[idx] + dt * (0.35F + 0.4F * str)) % 1.0F;       // slow
            float alive = str;                                           // only while the chunk is really moving
            float rr = 0.8F + 1.8F * ripT[idx];                                // small
            int alpha = (int) (110 * alive * (1.0F - ripT[idx]));
            if (alpha < 10 || str < 0.08F) show(ring, false);
            else {
                show(ring, true);
                place(ring, c[0], c[1], -0.62F);
                ring.rotateTo(bowlPitch, 0.0F, bowlRoll, 0.0F);
                ring.scaleTo(rr * 2.0F * bowlScale / 16.0F, 0.0F);
                ring.setTint((alpha << 24) | foam);
            }
        }
        wakesShown = true;
    }


    /** The foam: the broth's colour, much lighter. */
    private static int foam() {
        int c = rgb;
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        r += (255 - r) * 5 / 10; g += (255 - g) * 5 / 10; b += (255 - b) * 5 / 10;
        return (r << 16) | (g << 8) | b;
    }

    /** Called every frame from the overlay: once the chunks stop being drawn (bowl put away), hide the wakes. */
    static void wakeIdle(StationView st) {
        if (!wakesShown || System.nanoTime() - lastWake < 150_000_000L) return;
        for (int i = 0; i < N * WAKE; i++) {
            NodeView n = wakeNode(st, i);
            if (n != null) show(n, false);
        }
        java.util.Arrays.fill(wakeStrength, 0.0F);
        wakesShown = false;
    }

    private static String lastWhy; private static int whys;
    /** (diagnostic) the pot bowl's reasons to show or not, logged each time they change, for the pot on screen */
    public static void why(com.pockyl.diegesis.api.client.StationView st, com.handsonextras.serve.BowlServe s, boolean onScreen, boolean stroking, boolean dipping) {
        if (whys > 60 || !onScreen && lastWhy != null && lastWhy.startsWith("onScreen=false")) return;
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            String meal = "?", bowl = "?", carried = "?";
            try { ItemStack m = st.state().getItem(com.pockyl.handson_delight.station.CookingPotStation.MEAL_SLOT); meal = m.isEmpty() ? "-" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(m.getItem())); } catch (Throwable t) { meal = "err " + t; }
            try {
                Object be = st.level().getBlockEntity(st.pos());
                if (be instanceof com.pockyl.handson_delight.station.KitchenPot kp && mc.player != null) {
                    int slot = com.pockyl.handson_delight.station.PotLogic.containerSlot(kp, mc.player.getInventory());
                    bowl = slot < 0 ? "none in inventory" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(mc.player.getInventory().getItem(slot).getItem()));
                } else bowl = "not a KitchenPot: " + (be == null ? "null" : be.getClass().getSimpleName());
            } catch (Throwable t) { bowl = "err " + t; }
            try { carried = mc.player == null ? "?" : mc.player.inventoryMenu.getCarried().isEmpty() ? "-" : "something"; } catch (Throwable t) { }
            boolean foc = false; try { foc = st.isFocused(); } catch (Throwable t) { }
            String w = "onScreen=" + onScreen + " focused=" + foc + " takesOver=" + s.takesOver() + " meal=" + meal + " bowl=" + bowl
                    + " carried=" + carried + " stirring=" + stroking + " dipping=" + dipping + " busy=" + s.busy();
            if (!w.equals(lastWhy)) { lastWhy = w; whys++; com.handsonextras.HO.warn("pot bowl: " + w); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
