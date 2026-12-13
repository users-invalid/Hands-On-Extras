package com.handsonextras.client;

import com.pockyl.diegesis.api.client.MeshShape;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Loaves and fish on the cutting board, in real 3D. The board still decides the cuts; this draws the thing being
 * cut as a solid, rounded piece built from its own picture (a domed loaf; a plump fish), split into pieces where
 * the knife went. Each new cut animates: a loaf's slice slides off the end and tips over flat, fanned against the
 * one before (crumbs flying); a fish's fillet slides off with a hop and flips to show its flesh (scales flying).
 * The last cut plays out too before the board shows what came of it.
 */
public final class BoardSlice {
    private BoardSlice() { }

    private static final int N = 16, FL = 16;
    /** Each piece's inside (its cut faces) is its own piece, in the slice's picture: REST 6, HEAD 7, TOP 8, BOT 9. */
    private static int comp(int k) { return k == REST ? 6 : k == HEAD ? 7 : k == TOP ? 8 : k == BOT ? 9 : -1; }
    private static int parentOf(int c) { return c == 6 ? REST : c == 7 ? HEAD : c == 8 ? TOP : c == 9 ? BOT : -1; }
    private static final int HEAD = 0, TOP = 1, BOT = 2, GUTS = 3, LINE = 12, SLIT = 13, BONES = 14, REST = 15;
    private static final Random R = new Random();
    private static StationView st;
    private static boolean on;
    private static ItemStack item = ItemStack.EMPTY;
    private static long lastNs;
    private static float finale = -1.0F, finaleLen = 0.4F;
    private static final float AX = 6.5F, AY = 1.01F, AZ = 8.0F; // where the board lays things (its "item" spot)
    private static final boolean fish = true;

    // the picture, solid
    private static int w, h;
    private static float px;
    private static boolean[] solid;
    private static float[] hgt;
    private static int[] crumbSrc, scrapeSrc;
    private static float[] scrapeRoll;
    private static float scraped;
    private static ResourceLocation sprite;
    private static int flakeSrc, darkSrc, fleshA, fleshB;
    private static float ux = 1, uz = 0, cmx, cmz, pLo, pHi, wid;
    private static int startSign = 1;                           // the head's end (+1 = the pHi end)

    // the pieces
    private static final boolean[][] pix = new boolean[N][];
    private static final float[] lo = new float[N], hi = new float[N];
    private static final boolean[] topSkin = new boolean[N], botSkin = new boolean[N];
    private static final List<float[]>[] quads = newLists();
    private static final float[] mx = new float[N], mz = new float[N], ext = new float[N], nX = new float[N], nZ = new float[N];
    private static final float[] age = new float[N], delay = new float[N], slide = new float[N], hop = new float[N], flip = new float[N], twist = new float[N];
    private static final int[] kind = new int[N], order = new int[N];
    private static final int STILL = 0, TIP = 1, FLY = 2;
    private static final boolean[] used = new boolean[N], dirty = new boolean[N];
    private static final int[] tint = new int[N];
    private static final ResourceLocation[] spr = new ResourceLocation[N];
    private static final boolean[] sliceTex = new boolean[N];
    private static float[] slUV;
    private static int[] slCol, fishCol, fleshMap;              // the slice's colour at each fish pixel; the fish pixel closest to it                                          // per fish pixel: where it falls on the slice's picture
    private static ResourceLocation slSprite;   // (a piece with its own picture: the fillets)
    private static final float[] dragX = new float[N], dragZ = new float[N], ly = new float[N];

    // the steps, one at a time
    private static final int SCALE = 0, BELLY = 1, GUT = 2, BEHEAD = 3, SPLIT = 4, FILLET = 5, TAKE = 7, DONE = 6;
    private static int step;
    private static long stepNs;
    private static int misses;

    // flakes: scales
    private static final float[][] fl = new float[FL][];
    private static final boolean[] flShaped = new boolean[FL];

    @SuppressWarnings("unchecked")
    private static List<float[]>[] newLists() { List<float[]>[] l = new List[N]; for (int i = 0; i < N; i++) l[i] = new ArrayList<>(); return l; }

    static boolean active() { return on; }
    static boolean isFish(ItemStack s) { return com.handsonextras.station.OneOnBoard.isFish(s); }
    private static String path(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        try { ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem()); return k == null ? null : k.getPath(); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    // ---------------------------------------------------------------- each frame (BoardBowl.frame)
    private static java.lang.reflect.Field fShown, fKX, fKZ, fChopAge, fOver;
    private static java.lang.reflect.Method mChop, mNext;

    static void frame(Object board, StationView s) throws Exception {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        if (s != st) { st = s; bonesOn = false; reset(s); }
        if (fShown == null) {
            Class<?> c = board.getClass();
            fShown = c.getDeclaredField("shownItem"); fShown.setAccessible(true);
        }
        ItemStack shown = (ItemStack) fShown.get(board);
        boolean ours = shown != null && !shown.isEmpty() && isFish(shown);

        if (on && (!ours || shown.getItem() != item.getItem())) {          // it's done (or taken off)
            if (finale < 0.0F && step == DONE) {
                finale = 0.0F;
                if (ours || (shown != null && !shown.isEmpty())) { try { s.sendAction("take", new net.minecraft.nbt.CompoundTag()); } catch (Throwable t) { com.handsonextras.HO.oops(t); } }   // the fillets: into your bag
            }
            if (finale >= 0.0F) {
                finale += dt;
                grabStep(dt);
                animate(s, dt);
                flakes(s, dt);
                if (finale > finaleLen) { finale = -1.0F; reset(s); leaveBones(); }
                return;
            }
            reset(s);
        }
        bonesFrame(board, s, ours, dt);
        if (!ours) { if (anyFlakes()) flakes(s, dt); return; }
        if (!on) {
            item = shown.copy();
            if (!build(shown)) { item = ItemStack.EMPTY; return; }
            java.util.Arrays.fill(manual, false); autoTries = 0; manualFinish = false; autoCut = false; java.util.Arrays.fill(sliceTex, false); tossed = false; flipped = false; carrying = false; grabT = -1.0F; half = 0; halves = false; sliceAcc = 0.0F; on = true; scraped = 0.0F; rebuiltAt = 0.0F; stepPress = presses; step = SCALE; misses = 0; gutPull = 0.0F; filletPull = 0.0F;
            for (int k = 0; k < N; k++) used[k] = false;
            whole();
            KnifeTricks.say("Hold the mouse and drag the knife back and forth to scale it", 0xFFE0C080);
            com.handsonextras.HO.debug("[HOD-FISH] " + path(shown) + " on the board");
        }
        knife(board);
        drag(dt);
        grabStep(dt);
        if (step == DONE) finishOnBoard(board, s, now);
        guideTint(now);
        hideBoards(s);
        animate(s, dt);
        flakes(s, dt);
    }

    private static void hideBoards(StationView s) {
        for (String id : manualFinish ? new String[]{"item", "item_block"} : new String[]{"item", "item_block", "marks"}) s.node(id).ifPresent(nd -> nd.setVisible(false));   // (our own lines instead of the board's)
    }
    private static void reset(StationView s) {
        on = false; item = ItemStack.EMPTY; finale = -1.0F;
        for (int i = 0; i < N; i++) if (i != BONES) used[i] = false;
        if (s == null) return;
        for (int i = 0; i < N; i++) { if (i == BONES && bonesOn) continue; final int k = i; s.node("hox_sl_" + k).ifPresent(nd -> nd.setVisible(false)); }
    }
    private static float curX = Float.NaN, curZ;
    private static void cursor() {
        curX = Float.NaN;
        try {
            if (st == null) return;
            Optional<Vector3f> c = st.cursorOn(AY + 1.0F);
            if (c.isPresent()) { curX = c.get().x - AX; curZ = c.get().z - AZ; }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void knife(Object board) {
        cursor();
        if (!Float.isNaN(curX)) { knX = curX; knZ = curZ; return; }
        try {
            if (fKX == null) {
                fKX = board.getClass().getDeclaredField("knifeX"); fKX.setAccessible(true);
                fKZ = board.getClass().getDeclaredField("knifeZ"); fKZ.setAccessible(true);
            }
            knX = fKX.getFloat(board) - AX; knZ = fKZ.getFloat(board) - AZ;
        } catch (Throwable t) { knX = Float.NaN; }
    }
    /** After the fillet's off: the board's own cuts, one after another, so it gives you the fillets. */
    private static long autoNs;
    private static int autoTries;
    private static boolean manualFinish, autoCut;
    private static java.lang.reflect.Field fPending, fPendingSince, fClock, fMidZ, fKnifeZ;
    private static java.lang.reflect.Method mRefresh;
    /** (KnifeTricks) the board's own cuts being made for you right now: no chop swing, no combo. */
    public static boolean autoCutting() { boolean a = autoCut; autoCut = false; return a; }
    private static void finishOnBoard(Object board, StationView s, long now) {
        try {
            Class<?> c = board.getClass();
            if (fChopAge == null) {
                fChopAge = c.getDeclaredField("chopAge"); fChopAge.setAccessible(true);
                fOver = c.getDeclaredField("overMark"); fOver.setAccessible(true);
                mChop = c.getDeclaredMethod("chop", StationView.class); mChop.setAccessible(true);
                mNext = c.getDeclaredMethod("nextMark", StationView.class); mNext.setAccessible(true);
            }
            if (manualFinish || !Float.isNaN(fChopAge.getFloat(board)) || now - autoNs < 420_000_000L) return;
            int m = (Integer) mNext.invoke(board, s);
            if (m < 0) return;
            if (++autoTries > 6) {                                           // (the board won't take them: you finish it)
                manualFinish = true;
                KnifeTricks.say("Chop the board's lines to finish", 0xFFE0C080);
                return;
            }
            autoNs = now;
            autoCut = true;
            // the board's cut, sent the way the board sends it (a whole stack too: the server cuts them all at once),
            // without the board's own checks that need the mouse over the fish and a knife stroke under way
            if (fPending == null) {
                fPending = c.getDeclaredField("pendingChops"); fPending.setAccessible(true);
                fPendingSince = c.getDeclaredField("pendingSince"); fPendingSince.setAccessible(true);
                fClock = c.getDeclaredField("clock"); fClock.setAccessible(true);
                fMidZ = c.getDeclaredField("middleZ"); fMidZ.setAccessible(true);
                fKnifeZ = c.getDeclaredField("knifeZ"); fKnifeZ.setAccessible(true);
                mRefresh = c.getDeclaredMethod("refresh", StationView.class); mRefresh.setAccessible(true);
            }
            fChopAge.setFloat(board, 0.0F);
            fPending.setInt(board, fPending.getInt(board) + 1);
            fPendingSince.setFloat(board, fClock.getFloat(board));
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.putInt("mark", m);
            tag.putFloat("at", fMidZ.getFloat(board) + fKnifeZ.getFloat(board));
            s.sendAction("chop", tag);
            mRefresh.invoke(board, s);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    // ---------------------------------------------------------------- where things are on the fish
    private static float qOf(float x, float z) { return (x - cmx) * -uz + (z - cmz) * ux; }
    private static float pOf(float x, float z) { return (x - cmx) * ux + (z - cmz) * uz; }
    private static float q(int x, int y) { return qOf(lx(x), lz(y)); }
    private static int[][] cuts;             // (hand-set spots for this fish, FishCuts, or null)
    private static float eyeP = Float.NaN;   // (along the fish: where its eye is, if it has a clear one)
    private static float headCut() {
        float fixed = startSign > 0 ? pHi - (pHi - pLo) * 0.24F : pLo + (pHi - pLo) * 0.24F;
        if (Float.isNaN(eyeP)) return fixed;
        float behind = eyeP - startSign * px * 1.5F;                     // (just behind the eye, toward the tail)
        float lo = pLo + (pHi - pLo) * 0.15F, hi = pHi - (pHi - pLo) * 0.15F;
        return Math.max(lo, Math.min(hi, behind));
    }
    private static boolean isHead(int x, int y) { float p = along(x, y); return startSign > 0 ? p > headCut() : p < headCut(); }
    private static float tailFrac(int x, int y) { float p = along(x, y); float f = (p - pLo) / Math.max(0.1F, pHi - pLo); return startSign > 0 ? f : 1.0F - f; }  // 0 tail .. 1 head
    private static float qBelly() { return -wid * 0.2F; }
    /** The head from the eye: the darkest pixel inside the fish is its eye. */
    private static void headEnd(int[] col) {
        // the eye: the pixel that stands out darkest against the pixels around it (a dark fish (Enderscale) is dark all
        // over, so the darkest pixel alone can land on its tail). If nothing stands out, the darkest pixel as before.
        int best = -1, bl = 1 << 30, bestC = 0, bestCI = -1;
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int i = y * w + x;
            if (!solid[i] || !solid[i - 1] || !solid[i + 1] || !solid[i - w] || !solid[i + w]) continue;
            int l = lum(col[i]);
            if (l < bl) { bl = l; best = i; }
            int around = (lum(col[i - 1]) + lum(col[i + 1]) + lum(col[i - w]) + lum(col[i + w])) / 4;
            int c = around - l;
            if (c > bestC) { bestC = c; bestCI = i; }
        }
        // only a clear eye (a dark pixel standing right out, like vanilla's) is trusted; otherwise the head goes where
        // Minecraft-style fish pictures draw it (vanilla's, and most mods' like Starcatcher's): toward the top right
        // the eye: a dark spot standing out from what's around it, and near one end of the fish (never in its middle).
        // Found: the head is that end, and comes off just behind the eye. Not found: the head goes where fish pictures
        // draw it, toward the top right
        float eA = bestCI >= 0 ? along(bestCI % w, bestCI / w) : 0.0F;
        boolean eye = bestCI >= 0 && bestC >= 350 && Math.abs(eA) >= (pHi - pLo) * 0.2F;
        if (eye) { startSign = eA >= 0 ? 1 : -1; eyeP = eA; }
        else { startSign = along(w - 1, 0) >= along(0, h - 1) ? 1 : -1; eyeP = Float.NaN; }
        if (cuts != null) {                                                // hand-set (FishCuts): its head, and where it comes off
            startSign = along(cuts[0][0], cuts[0][1]) >= 0 ? 1 : -1;
            eyeP = cuts[2] != null ? along(cuts[2][0], cuts[2][1]) + startSign * px * 1.5F : Float.NaN;
        }
        if (best < 0) best = bestCI;
        int dk = 0, dl = 1 << 30;
        for (int i = 0; i < w * h; i++) if (solid[i] && lum(col[i]) < dl) { dl = lum(col[i]); dk = i; }
        darkSrc = dk;
    }

    // ---------------------------------------------------------------- the steps
    private static void whole() {
        boolean[] all = new boolean[w * h];
        for (int i = 0; i < w * h; i++) all[i] = solid[i];
        setPiece(REST, all, 0.0F, 1.0F, true, true, 1, 0);
        kind[REST] = STILL; age[REST] = -1.0F;
        guide();
    }

    /** The line to cut on next: a thin straight white mark over the fish, like the board's own. */
    private static void guide() {
        used[LINE] = false;
        int want = step == BELLY ? 1 : step == BEHEAD ? 2 : step == SPLIT ? 3 : 0;
        if (want == 0) { if (st != null) st.node("hox_sl_" + LINE).ifPresent(n -> n.setVisible(false)); return; }
        float lo2 = 1e9F, hi2 = -1e9F, hc = headCut();
        // how far the line runs: over the fish's own pixels near it
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (!solid[y * w + x]) continue;
            float a = along(x, y), qq = q(x, y), tf = tailFrac(x, y), t;
            if (want == 1) { if (Math.abs(qq - qBelly()) > px || tf < 0.25F || tf > 0.72F) continue; t = a; }
            else if (want == 2) { if (Math.abs(a - hc) > px) continue; t = qq; }
            else { if (Math.abs(qq) > px || isHead(x, y) || tf < 0.12F) continue; t = a; }
            lo2 = Math.min(lo2, t - px * 0.5F); hi2 = Math.max(hi2, t + px * 0.5F);
        }
        if (lo2 > hi2) return;
        float x0, z0, x1, z1;
        if (want == 2) { x0 = cmx + ux * hc - uz * lo2; z0 = cmz + uz * hc + ux * lo2; x1 = cmx + ux * hc - uz * hi2; z1 = cmz + uz * hc + ux * hi2; }
        else { float qq = want == 1 ? qBelly() : 0.0F; x0 = cmx + ux * lo2 - uz * qq; z0 = cmz + uz * lo2 + ux * qq; x1 = cmx + ux * hi2 - uz * qq; z1 = cmz + uz * hi2 + ux * qq; }
        float top = 0.0F;
        for (float v : hgt) top = Math.max(top, v);
        segment(LINE, x0, z0, x1, z1, 0.32F, top + 0.03F);   // (Hands-On Delight's own cut mark: as wide, just as high above the food)
        tint[LINE] = 0xFFFFFFFF;
    }
    /** A cut in the fish itself (the opened belly): dark, on its own pixels. */
    private static void flatLine(int k, boolean[] p, float above) {
        List<float[]> out = quads[k];
        out.clear();
        float hp = px * 0.5F;
        int si = flakeSrc;
        float u = ((si % w) + 0.5F) / w, v = ((si / w) + 0.5F) / h;
        int n = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!p[i]) continue;
            n++;
            float cx = lx(x), cz = lz(y), top = hgt[i] + above, hw = hp * 0.7F;
            out.add(new float[]{cx - hw, top, cz - hw, cx + hw, top, cz - hw, cx + hw, top, cz + hw, cx - hw, top, cz + hw, u, v, 0, 1, 0});
        }
        if (n == 0) { used[k] = false; return; }
        mx[k] = 0.0F; mz[k] = 0.0F; kind[k] = STILL; age[k] = -1.0F; ly[k] = 0.0F; dragX[k] = 0.0F; dragZ[k] = 0.0F;
        used[k] = true; dirty[k] = true;
    }
    private static void segment(int k, float x0, float z0, float x1, float z1, float width, float y) {
        List<float[]> out = quads[k];
        out.clear();
        float dx = x1 - x0, dz = z1 - z0, l = (float) Math.max(1e-3, Math.hypot(dx, dz));
        float nx = -dz / l * width * 0.5F, nz = dx / l * width * 0.5F;
        int si = flakeSrc;
        float u = ((si % w) + 0.5F) / w, v = ((si / w) + 0.5F) / h;
        out.add(new float[]{x0 - nx, y, z0 - nz, x1 - nx, y, z1 - nz, x1 + nx, y, z1 + nz, x0 + nx, y, z0 + nz, u, v, 0, 1, 0});
        mx[k] = 0.0F; mz[k] = 0.0F; kind[k] = STILL; age[k] = -1.0F; ly[k] = 0.0F; dragX[k] = 0.0F; dragZ[k] = 0.0F;
        used[k] = true; dirty[k] = true;
    }
    private static void guideTint(long now) {
        if (true) return;
        float pulse = 0.5F + 0.5F * (float) Math.sin(now / 1.0e9 * 6.0);
        int g = 150 + Math.round(105 * pulse);
        tint[LINE] = 0xFF000000 | (g << 16) | (Math.round(g * 0.85F) << 8) | Math.round(g * 0.55F);
        dirty[LINE] = true;
    }

    /** Was the knife on the line for this step? (Misses twice in a row and it lets you anyway.) */
    private static boolean onLine() {
        if (Float.isNaN(knX)) return true;
        float p = pOf(knX, knZ), qq = qOf(knX, knZ);
        boolean ok;
        if (step == BELLY) ok = Math.abs(qq - qBelly()) < 1.8F && p > pLo - 1 && p < pHi + 1;
        else if (step == BEHEAD) ok = Math.abs(p - headCut()) < 1.8F && Math.abs(qq) < wid;
        else ok = Math.abs(qq) < 1.8F && p > pLo - 1 && p < pHi + 1;
        if (ok) { misses = 0; return true; }
        return ++misses >= 3;
    }

    /**
     * (KnifeTricks, a chop at the board) 0 = the board's own cut goes ahead; 2 = our step instead (the knife comes
     * down); 1 scale first, 3 gut first, 4 drag the fillet off, 5 chop on the line (no cut).
     */
    public static int fishChop(boolean onMark) {
        if (!on || finale >= 0.0F) return 0;
        pollPress();
        long now = System.nanoTime();
        if (step == DONE) return 0;
        if (now - stepNs < 450_000_000L) return 6;                         // (one step a chop)
        switch (step) {
            case SCALE: return 1;
            case GUT: return 3;
            case FILLET: return 4;
            case TAKE: return 7;
            default: break;
        }
        if (presses <= stepPress) return 6;                                // (still the same hold: let go and chop again)
        if (!onLine()) return 5;
        stepNs = now; stepPress = presses;
        if (step == BELLY) {                                               // the belly slit open: the guts show
            boolean[] cut = new boolean[w * h], g = new boolean[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!solid[i]) continue;
                float qq = q(x, y), tf = tailFrac(x, y);
                if (Math.abs(qq - qBelly()) < px * 0.55F && tf > 0.25F && tf < 0.72F) cut[i] = true;
                if (qq - qBelly() > -wid * 0.3F && qq - qBelly() < px * 0.5F && tf > 0.3F && tf < 0.68F) g[i] = true;
            }
            setPiece(GUTS, g, 0.0F, 0.55F, false, false, uz, -ux);           // spilling out from under the belly side
            mx[GUTS] += uz * 1.1F; mz[GUTS] += -ux * 1.1F; ly[GUTS] = 0.0F;
            tint[GUTS] = 0xFF8E3A30; kind[GUTS] = STILL; age[GUTS] = -1.0F;
            cutFx(true); sfx("block.slime_block.break", 0.35F, 1.4F);
            step = GUT; guide();
            KnifeTricks.say("Belly open - hold the mouse and drag to pull the guts out", 0xFFB8E0A0);
        } else if (step == BEHEAD) {                                       // the head off
            boolean[] hd = new boolean[w * h], body = new boolean[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x; if (!solid[i]) continue; if (isHead(x, y)) hd[i] = true; else body[i] = true; }
            float ex = startSign > 0 ? ux : -ux, ez = startSign > 0 ? uz : -uz;
            setPiece(HEAD, hd, 0.0F, 1.0F, true, true, ex, ez);
            kind[HEAD] = FLY; slide[HEAD] = 1.5F; hop[HEAD] = 1.1F; flip[HEAD] = 0.0F; twist[HEAD] = 0.45F; age[HEAD] = 0.0F; delay[HEAD] = 0.0F;
            setPiece(REST, body, 0.0F, 1.0F, true, true, ex, ez); kind[REST] = STILL; age[REST] = -1.0F;
            trimSlit(body);
            cutFx(true); sfx("entity.player.attack.strong", 0.35F, 1.3F);
            step = SPLIT; guide();
            KnifeTricks.say("Now chop along the backbone to open it flat", 0xFFB8E0A0);
        } else if (step == SPLIT) {                                        // opened flat: two thin layers, flesh between
            // split flat through the middle: two thin layers, the top one lifted a touch off the bottom
            boolean[] body = pix[REST];
            float sx = -uz, sz = ux;
            setPiece(TOP, body, 0.5F, 1.0F, true, false, sx, sz); kind[TOP] = STILL; age[TOP] = -1.0F; ly[TOP] = 0.18F;
            setPiece(BOT, body, 0.0F, 0.5F, false, true, -sx, -sz); kind[BOT] = STILL; age[BOT] = -1.0F;
            peel[0] = 0.0F;
            used[REST] = false; used[SLIT] = false;
            cutFx(true); sfx("block.slime_block.place", 0.35F, 1.5F);
            // the top layer turns itself over beside it, flesh up: the fillet, ready to take
            kind[TOP] = FLY; slide[TOP] = Math.min(wid * 0.95F, 5.0F) * 0.5F;   /* (a very wide fish (some modded ones): never flung off the board) */ hop[TOP] = 1.6F; flip[TOP] = (float) Math.PI; twist[TOP] = 0.12F; age[TOP] = 0.0F; delay[TOP] = 0.0F;
            ly[TOP] = 0.0F; flipped = true;
            half = 0; halves = false;
            step = FILLET; stepPress = presses; guide();
            KnifeTricks.say("Two halves! Hold the mouse and slide the knife to cut the meat off", 0xFFB8E0A0);
        }
        return 2;
    }
    private static void trimSlit(boolean[] body) {
        if (true) return;
        boolean[] cut = new boolean[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (body[i] && Math.abs(q(x, y) - qBelly()) < px * 0.55F && tailFrac(x, y) > 0.25F && tailFrac(x, y) < 0.72F) cut[i] = true;
        }
        flatLine(SLIT, cut, 0.03F); tint[SLIT] = 0xFF2A0E0A;
    }

    private static void pollPress() {
        try {
            Minecraft mc = Minecraft.getInstance();
            boolean down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), 0) == 1;
            boolean k = down && KnifeTricks.isKnifeHeld();
            if (k && !held) { presses++; held = true; }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** (KnifeTricks) the mouse is being held for a drag step already (no nagging). */
    static boolean scraping() { return held && (step == SCALE ? scraped > 0.0F : true); }
    private static final String[] STEPS = {
        "1. Hold the mouse and drag back and forth to scale it",
        "2. Chop the line along the belly",
        "3. Hold and drag to pull the guts out",
        "4. Chop the line behind the head",
        "5. Chop the line down the backbone",
        "6. Hold and slide the knife to cut the meat off",
        "7. Click to grab the fillet into your bag",
        "8. Do the other half (slide, then grab)",
        "9. Chop the board's lines to finish"
    };
    /** (BoardHint) the fish's steps, or null when there's no fish. */
    static String[] steps() { return on ? STEPS : null; }
    /** (BoardHint) which step you're on. */
    static int stepIndex() {
        switch (step) {
            case SCALE: return 0;
            case BELLY: return 1;
            case GUT: return 2;
            case BEHEAD: return 3;
            case SPLIT: return 4;
            case FILLET: return half == 0 ? 5 : 7;
            case TAKE: return half == 0 ? 6 : 7;
            default: return 8;
        }
    }

    public static boolean needsScaling() { return on && step == SCALE; }

    // ---------------------------------------------------------------- the drag steps: scaling, gutting, the fillet
    private static float knX = Float.NaN, knZ, scrapeSnd, rebuiltAt, gutPull, filletPull;
    private static double lastMX = Double.NaN, lastMY;
    private static boolean held, carrying;
    private static float sliceAcc, lastCX = Float.NaN, lastCZ;
    private static int presses, stepPress = -1;
    private static void drag(float dt) {
        try {
            Minecraft mc = Minecraft.getInstance();
            long win = mc.getWindow().getWindow();
            boolean down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == 1;
            double[] x = new double[1], y = new double[1];
            org.lwjgl.glfw.GLFW.glfwGetCursorPos(win, x, y);
            float winH = Math.max(1, mc.getWindow().getScreenHeight());
            float moved = Double.isNaN(lastMX) ? 0.0F : (float) (Math.hypot(x[0] - lastMX, y[0] - lastMY) / winH);
            lastMX = x[0]; lastMY = y[0];
            boolean knife = KnifeTricks.isKnifeHeld();
            boolean was = held;
            held = down && knife;
            if (held && !was) presses++;
            boolean fresh = presses > stepPress;                              // (a new hold since this step began)
            if (!fresh) return;
            if (moved < 0.0015F) moved = 0.0F;                                // (a shaky hand isn't a drag)
            if (moved > 0.3F) moved = 0.0F;
            if (step == GUT) guts(held, was, moved);
            else if (step == FILLET) fillet(held, was, moved);
            else if (step == TAKE) take(held, was);
            else if (step == SCALE && held && moved > 0.0005F) scale(moved, dt);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void scale(float moved, float dt) {
        scraped = Math.min(1.0F, scraped + moved / 1.6F);
        scrapeSnd -= dt;
        if (scrapeSnd <= 0.0F) { scrapeSnd = 0.11F; sfx("block.sand.hit", 0.45F, 1.7F); }
        if (R.nextFloat() < Math.min(1.0F, moved * 40.0F)) {
            float a2 = pLo + (pHi - pLo) * R.nextFloat(), q = (R.nextFloat() - 0.5F) * wid * 0.6F;
            burst(cmx + ux * a2 - uz * q, cmz + uz * a2 + ux * q, 1, true);
        }
        if (scraped - rebuiltAt > 0.08F || scraped >= 1.0F) {
            rebuiltAt = scraped;
            quads[REST].clear(); meshOf(REST); dirty[REST] = true;
        }
        if (scraped >= 1.0F) {
            sfx("entity.cod.flop", 0.4F, 1.25F);
            step = BELLY; stepNs = System.nanoTime(); stepPress = presses; guide();
            KnifeTricks.say("Scaled! Now chop along the line to open the belly", 0xFFB8E0A0);
        }
    }
    private static void guts(boolean down, boolean was, float moved) {
        if (!used[GUTS]) return;
        if (!down) { if (was) { gutPull = 0.0F; dragX[GUTS] = 0.0F; dragZ[GUTS] = 0.0F; dirty[GUTS] = true; } return; }
        if (!was) sfx("entity.slime.squish_small", 0.45F, 0.8F);
        gutPull += moved;
        float k = Math.min(1.0F, gutPull / 0.22F);
        dragX[GUTS] = nX[GUTS] * 4.0F * k; dragZ[GUTS] = nZ[GUTS] * 4.0F * k;
        dirty[GUTS] = true;
        if (k >= 1.0F) {
            mx[GUTS] += dragX[GUTS]; mz[GUTS] += dragZ[GUTS]; dragX[GUTS] = 0.0F; dragZ[GUTS] = 0.0F;
            kind[GUTS] = FLY; slide[GUTS] = 9.0F; hop[GUTS] = 2.5F; flip[GUTS] = 0.0F; twist[GUTS] = 1.2F; age[GUTS] = 0.0F; delay[GUTS] = 0.0F;
            sfx("entity.slime.squish", 0.6F, 0.9F);
            step = BEHEAD; stepNs = System.nanoTime(); stepPress = presses; guide();
            KnifeTricks.say("Gutted! Now chop the head off on the line", 0xFFB8E0A0);
        }
    }
    private static final int FIL_A = 4, FIL_B = 5;
    private static final float[] peel = new float[2];
    private static final boolean[] manual = new boolean[N];
    private static int half;
    private static boolean halves;
    private static int cur() { return half == 0 ? FIL_A : FIL_B; }
    /** When the flipped half has landed: both halves lie flesh up, skin under; each gets its meat as its own piece. */
    private static boolean makeHalves() {
        if (halves) return true;
        if (flipped && !(kind[TOP] == FLY && age[TOP] > FLY_T)) return false;   // (still turning over)
        float ox = nX[TOP] * slide[TOP], oz = nZ[TOP] * slide[TOP];
        float sx = -uz, sz = ux;
        boolean[] body = pix[TOP];
        boolean sl = false;
        sliceTex[TOP] = false; sliceTex[BOT] = false;                       // (the same inside colours as from the first cut)
        setPiece(TOP, body, 0.0F, 0.14F, false, true, sx, sz);              // half A: its skin, beside
        mx[TOP] += ox; mz[TOP] += oz; kind[TOP] = STILL; age[TOP] = -1.0F;
        setPiece(FIL_A, body, 0.14F, 0.5F, false, false, sx, sz);           // ... and its meat
        mx[FIL_A] += ox; mz[FIL_A] += oz; kind[FIL_A] = STILL; age[FIL_A] = -1.0F;
        setPiece(BOT, body, 0.0F, 0.14F, false, true, -sx, -sz);            // half B: where it was
        kind[BOT] = STILL; age[BOT] = -1.0F;
        setPiece(FIL_B, body, 0.14F, 0.5F, false, false, -sx, -sz);
        kind[FIL_B] = STILL; age[FIL_B] = -1.0F;
        {   // a wide fish whose half A moved less (so it stays on the board): half B moves the rest the other way, so they never overlap
            float rest = Math.max(0.0F, Math.min(wid * 0.95F, 5.0F) - slide[TOP]);   // (the two halves part by at most 5 between them, half each way: both stay on the board)
            float bx = -nX[TOP] * rest, bz = -nZ[TOP] * rest;
            mx[BOT] += bx; mz[BOT] += bz; mx[FIL_B] += bx; mz[FIL_B] += bz;
        }
        filletModel(FIL_A); filletModel(FIL_B);                             // the fillets: the slice item itself, in 3D
        flipped = false; halves = true; peel[0] = 0.0F; peel[1] = 0.0F;
        return true;
    }
    /** The fish's own fillet item (Farmer's Delight's raw salmon / cod slice, or a mod's fish_slice), if there is one. */
    private static ItemStack sliceItem() {
        try {
            ResourceLocation key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(item.getItem());
            if (key == null) return null;
            String p = key.getPath();
            net.minecraft.world.item.Item cut = com.handsonextras.Recipes.cutOf(item);       // (whatever a knife on the board cuts this fish into: its own fillet, any mod)
            if (cut != null && cut != item.getItem()) return new ItemStack(cut);
            String[][] tries = {
                {"farmersdelight", p.contains("salmon") ? "salmon_slice" : p.contains("cod") ? "cod_slice" : p + "_slice"},
                {key.getNamespace(), p + "_slice"}, {key.getNamespace(), p + "_fillet"}, {key.getNamespace(), "raw_" + p + "_fillet"}
            };   // (no salmon for other fish any more: with no fillet of its own a fish is cut in its own colours)
            for (String[] t : tries) {
                String ns = t[0], name = t[1];
                net.minecraft.world.item.Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation(ns, name));
                if (it != null && !new ItemStack(it).isEmpty()) return new ItemStack(it);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return null;
    }
    /**
     * Lays the slice item's picture (raw salmon / cod slice) over the opened fish: every pixel of the body gets the
     * colour of the slice's pixel at the same spot along it, so the meat and its cut faces look like the slice itself.
     */
    private static boolean slicePicture(boolean[] body) {
        slUV = null; slSprite = null;
        try {
            ItemStack sl = sliceItem();
            if (sl == null) return false;
            Optional<?> oi = (Optional<?>) vIcon.invoke(null, sl);
            if (oi.isEmpty()) return false;
            Object icon = oi.get();
            int iw = (Integer) vW.invoke(icon), ih = (Integer) vH.invoke(icon);
            boolean[] so = new boolean[iw * ih];
            double sx = 0, sy = 0; int n = 0;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if ((Boolean) vSolid.invoke(icon, x, y)) { so[y * iw + x] = true; sx += x + 0.5; sy += y + 0.5; n++; }
            if (n < 4) return false;
            double cx = sx / n, cy = sy / n, cxx = 0, cyy = 0, cxy = 0;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if (so[y * iw + x]) { double dx = x + 0.5 - cx, dy = y + 0.5 - cy; cxx += dx * dx; cyy += dy * dy; cxy += dx * dy; }
            double ia = 0.5 * Math.atan2(2 * cxy, cxx - cyy), ca = Math.cos(ia), sa = Math.sin(ia);
            double ilo = 1e9, ihi = -1e9, jlo = 1e9, jhi = -1e9;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if (so[y * iw + x]) {
                double dx = x + 0.5 - cx, dy = y + 0.5 - cy, a = dx * ca + dy * sa, b = -dx * sa + dy * ca;
                ilo = Math.min(ilo, a); ihi = Math.max(ihi, a); jlo = Math.min(jlo, b); jhi = Math.max(jhi, b);
            }
            // the body: its own spread along and across the fish
            double bx = 0, bz = 0; int bn = 0;
            for (int i = 0; i < w * h; i++) if (body[i]) { bx += lx(i % w); bz += lz(i / w); bn++; }
            if (bn == 0) return false;
            bx /= bn; bz /= bn;
            double plo = 1e9, phi = -1e9, qlo = 1e9, qhi = -1e9;
            for (int i = 0; i < w * h; i++) if (body[i]) {
                double dx = lx(i % w) - bx, dz = lz(i / w) - bz, a = dx * ux + dz * uz, b = -dx * uz + dz * ux;
                plo = Math.min(plo, a); phi = Math.max(phi, a); qlo = Math.min(qlo, b); qhi = Math.max(qhi, b);
            }
            // nearest solid slice pixel to every spot (so the edges of the fish still get slice colours)
            int[] near = new int[iw * ih];
            for (int i = 0; i < iw * ih; i++) {
                if (so[i]) { near[i] = i; continue; }
                int best = -1; double bd = 1e9;
                for (int j = 0; j < iw * ih; j++) if (so[j]) { double dd = Math.hypot(i % iw - j % iw, i / iw - j / iw); if (dd < bd) { bd = dd; best = j; } }
                near[i] = best;
            }
            slUV = new float[w * h * 2]; slCol = new int[w * h];
            for (int i = 0; i < w * h; i++) {
                if (!body[i]) continue;
                double dx = lx(i % w) - bx, dz = lz(i / w) - bz, a = dx * ux + dz * uz, b = -dx * uz + dz * ux;
                double fa = (a - plo) / Math.max(1e-3, phi - plo), fb = (b - qlo) / Math.max(1e-3, qhi - qlo);   // 0..1 along / across
                double ia2 = ilo + fa * (ihi - ilo), ib2 = jlo + fb * (jhi - jlo);
                double ix = cx + ia2 * ca - ib2 * sa, iy = cy + ia2 * sa + ib2 * ca;
                int px2 = Math.max(0, Math.min(iw - 1, (int) Math.floor(ix))), py2 = Math.max(0, Math.min(ih - 1, (int) Math.floor(iy)));
                int j = near[py2 * iw + px2];
                if (j < 0) j = 0;
                slUV[i * 2] = ((j % iw) + 0.5F) / iw; slUV[i * 2 + 1] = ((j / iw) + 0.5F) / ih;
                slCol[i] = (Integer) vColor.invoke(icon, j % iw, j / iw);
            }
            slSprite = (ResourceLocation) vSprite.invoke(icon);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    /** The inside of the fish, from the start: each pixel takes the fish's own colour nearest the slice's there. */
    private static void buildFleshMap() {
        if (slCol == null || fishCol == null) return;
        int[] map = new int[w * h];
        java.util.List<Integer> pal = new java.util.ArrayList<>();
        for (int i = 0; i < w * h; i++) if (solid[i]) pal.add(i);
        for (int i = 0; i < w * h; i++) {
            if (!solid[i]) continue;
            int c = slCol[i], best = pal.get(0); long bd = Long.MAX_VALUE;
            for (int j : pal) {
                int d = fishCol[j];
                long dr = ((c >> 16) & 255) - ((d >> 16) & 255), dg = ((c >> 8) & 255) - ((d >> 8) & 255), db = (c & 255) - (d & 255);
                long dd = dr * dr * 3 + dg * dg * 4 + db * db * 2;
                if (dd < bd) { bd = dd; best = j; }
            }
            map[i] = best;
        }
        fleshMap = map;
    }
    /** A fillet piece drawn as the slice item itself, made solid: as long as the half, along the fish, on its skin. */
    private static void filletModel(int k) {
        try {
            ItemStack sl = sliceItem();
            if (sl == null || !used[k]) return;
            Optional<?> oi = (Optional<?>) vIcon.invoke(null, sl);
            if (oi.isEmpty()) return;
            Object icon = oi.get();
            int iw = (Integer) vW.invoke(icon), ih = (Integer) vH.invoke(icon);
            boolean[] so = new boolean[iw * ih];
            double sx = 0, sy = 0; int n = 0;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if ((Boolean) vSolid.invoke(icon, x, y)) { so[y * iw + x] = true; sx += x + 0.5; sy += y + 0.5; n++; }
            if (n < 4) return;
            double cx = sx / n, cy = sy / n, cxx = 0, cyy = 0, cxy = 0;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if (so[y * iw + x]) { double dx = x + 0.5 - cx, dy = y + 0.5 - cy; cxx += dx * dx; cyy += dy * dy; cxy += dx * dy; }
            double ia = 0.5 * Math.atan2(2 * cxy, cxx - cyy), ca = Math.cos(ia), sa = Math.sin(ia);
            double lo2 = 1e9, hi2 = -1e9;
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if (so[y * iw + x]) { double q = (x + 0.5 - cx) * ca + (y + 0.5 - cy) * sa; lo2 = Math.min(lo2, q); hi2 = Math.max(hi2, q); }
            float len = (float) (hi2 - lo2 + 1);
            float sc = (pHi - pLo) * 0.7F / len;                                 // as long as the body
            sc = Math.min(sc, wid * 0.9F / Math.max(1.0F, len * 0.45F));
            // the icon's long axis turned onto the fish's: rotate by (fish angle - icon angle)
            double fa = Math.atan2(uz, ux), rot = fa - ia, cr = Math.cos(rot), sr = Math.sin(rot);
            float base = 0.0F;
            for (int i = 0; i < w * h; i++) if (pix[k][i]) base = Math.max(base, hgt[i] * lo[k]);
            float th = 0.42F, y0 = base, y1 = base + th;
            List<float[]> out = quads[k];
            out.clear();
            for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) {
                if (!so[y * iw + x]) continue;
                float u = (x + 0.5F) / iw, vv = (y + 0.5F) / ih;
                float[][] c = new float[4][];
                float[][] q = {{x, y}, {x + 1, y}, {x + 1, y + 1}, {x, y + 1}};
                for (int j = 0; j < 4; j++) {
                    double dx = (q[j][0] - cx) * sc, dz = (q[j][1] - cy) * sc;
                    c[j] = new float[]{(float) (dx * cr - dz * sr), (float) (dx * sr + dz * cr)};
                }
                out.add(new float[]{c[0][0], y1, c[0][1], c[1][0], y1, c[1][1], c[2][0], y1, c[2][1], c[3][0], y1, c[3][1], u, vv, 0, 1, 0});
                out.add(new float[]{c[3][0], y0, c[3][1], c[2][0], y0, c[2][1], c[1][0], y0, c[1][1], c[0][0], y0, c[0][1], u, vv, 0, -1, 0});
                int[][] nb = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
                for (int j = 0; j < 4; j++) {
                    int xx = x + nb[j][0], yy = y + nb[j][1];
                    if (xx >= 0 && yy >= 0 && xx < iw && yy < ih && so[yy * iw + xx]) continue;
                    float[] a0 = c[j], a1 = c[(j + 1) % 4];
                    out.add(new float[]{a0[0], y1, a0[1], a1[0], y1, a1[1], a1[0], y0, a1[1], a0[0], y0, a0[1], u, vv, 0, 0, 1});
                }
            }
            spr[k] = (ResourceLocation) vSprite.invoke(icon);
            dirty[k] = true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** Cutting the meat off a half: hold and slide the knife; the meat comes away from the skin bit by bit. */
    private static void fillet(boolean down, boolean was, float moved) {
        if (!makeHalves()) return;
        int m = cur();
        if (!used[m] || !down) return;
        if (!was) sfx("item.armor.equip_leather", 0.35F, 1.4F);
        if (moved <= 0.0F) return;
        float k = Math.min(1.0F, peel[half] + moved / 0.9F);                // slow: a long, steady slice
        peel[half] = k;
        dragX[m] = nX[m] * 1.4F * k * k; dragZ[m] = nZ[m] * 1.4F * k * k;   // sliding off the skin, outward
        ly[m] = 0.35F * (float) Math.sin(k * Math.PI) + 0.15F * k;           // lifting as the knife goes under
        dirty[m] = true;
        if (R.nextFloat() < moved * 25.0F) sfx("block.slime_block.step", 0.22F, 1.5F + R.nextFloat() * 0.2F);
        if (k >= 1.0F) {
            sfx("entity.cod.flop", 0.4F, 1.2F);
            step = TAKE; stepNs = System.nanoTime(); stepPress = presses; guide();
            KnifeTricks.say("Fillet cut! Click to grab it and put it in your bag", 0xFFB8E0A0);
        }
    }

    /**
     * Taking it: click (anywhere but the bag) and your LEFT hand reaches in, closes on the fillet, carries it up and
     * over to the bag and drops it in, then goes back down. Your right hand keeps the knife.
     */
    private static float grabT = -1.0F, fSX, fSY;
    private static void take(boolean down, boolean was) {
        if (!used[cur()] && grabT < 0.0F) return;
        if (flipped || grabT >= 0.0F) return;
        if (down && !HandCursor.overBag(st)) {                               // (a new click -- not on the bag, that's for the bag)
            float[] sp = filletScreen();
            if (sp == null) sp = new float[]{HandCursor.guiW * 0.45F, HandCursor.guiH * 0.55F};
            fSX = sp[0]; fSY = sp[1];
            grabT = 0.0F;
            sfx("item.armor.equip_leather", 0.3F, 1.5F);
        }
    }
    private static float[] filletScreen() {
        try {
            Optional<NodeView> on = st.node("hox_sl_" + cur());
            if (on.isEmpty()) return null;
            Vector3f p = on.get().sceneMatrix().transformPosition(new Vector3f(mx[cur()] + dragX[cur()], 0.5F + ly[cur()], mz[cur()] + dragZ[cur()]));
            return HandCursor.screenOf(st, p.x, p.y, p.z);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    private static final float G_REACH = 0.45F, G_CARRY = 1.15F, G_BACK = 1.6F;
    /** The left hand's spot now (GUI px) and how closed it is. */
    private static float[] leftHand() {
        float W = HandCursor.guiW, H = HandCursor.guiH;
        float sx = W * 0.1F, sy = H * 1.15F;                                  // (down off the bottom-left)
        int[] bag = HandCursor.bagTarget();
        float bx = bag != null ? bag[0] : W * 0.85F, by = bag != null ? bag[1] : H * 0.2F;
        float t = grabT;
        if (t < G_REACH) { float u = smooth(t / G_REACH); return new float[]{sx + (fSX - sx) * u, sy + (fSY - sy) * u, u > 0.85F ? (u - 0.85F) / 0.15F : 0.0F}; }
        if (t < G_CARRY) {
            float u = smooth((t - G_REACH) / (G_CARRY - G_REACH));
            float arc = (float) Math.sin(u * Math.PI) * H * 0.12F;
            return new float[]{fSX + (bx - fSX) * u, fSY + (by - fSY) * u - arc, 1.0F};
        }
        float u = smooth(Math.min(1.0F, (t - G_CARRY) / (G_BACK - G_CARRY)));
        return new float[]{bx + (sx - bx) * u, by + (sy - by) * u, 0.0F};
    }
    /** Every frame while it plays: the fillet in the hand, the drop. */
    private static long grabNs;
    private static void grabStep(float dt) {
        if (grabT < 0.0F) return;
        grabNs = System.nanoTime();
        float was = grabT;
        grabT += dt;
        if (grabT >= G_REACH && grabT < G_CARRY && used[cur()]) {              // in the hand: it goes where the hand goes
            float[] hp = leftHand();
            try {
                Optional<Vector3f> at = st.screenOn(hp[0] / Math.max(1.0F, HandCursor.guiW), hp[1] / Math.max(1.0F, HandCursor.guiH), AY + 3.0F);
                if (at.isPresent()) { dragX[cur()] = at.get().x - AX - mx[cur()]; dragZ[cur()] = at.get().z - AZ - mz[cur()]; }
            } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            ly[cur()] += (3.0F - ly[cur()]) * 0.35F;
            dirty[cur()] = true;
            if (was < G_REACH) HandCursor.playPickup(st);
        }
        if (was < G_CARRY && grabT >= G_CARRY) {                              // in the bag
            used[cur()] = false;
            if (st != null) st.node("hox_sl_" + cur()).ifPresent(n -> n.setVisible(false));
            HandCursor.playPickup(st);
            sfx("entity.item.pickup", 0.5F, 1.1F);
            stepNs = System.nanoTime(); stepPress = presses;
            if (half == 0) { half = 1; step = FILLET; KnifeTricks.say("In the bag! Now cut the meat off the other half", 0xFFB8E0A0); }
            else { step = DONE; KnifeTricks.say("Both fillets in the bag!", 0xFFB8E0A0); }
        }
        if (grabT >= G_BACK) grabT = -1.0F;
    }
    /** (HandCursor, over the screen) your left arm while it takes the fillet. */
    public static void drawGui(net.minecraft.client.gui.GuiGraphics g, Minecraft mc) {
        if (grabT < 0.0F) return;
        if (System.nanoTime() - grabNs > 300_000_000L) { grabT = -1.0F; return; }   // (the fish is gone / you left: no arm left hanging)
        float[] hp = leftHand();
        HandCursor.leftArm(g, mc, hp[0], hp[1], 0.0F, hp[2]);
    }
    private static boolean tossed, flipped;

    // ---------------------------------------------------------------- the bones: blocky, left after; click for bone meal
    private static boolean bonesOn, mouseWas;
    private static float boneAge;
    private static void leaveBones() {
        boolean[] b = new boolean[w * h];
        float[] bh = new float[w * h];
        boolean[] dark = new boolean[w * h];
        int n = 0;
        int eye = -1; float eyeBest = 1e9F;                                  // the eye socket: a hole in the skull
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!solid[i]) continue;
            float tf = tailFrac(x, y), qq = q(x, y);
            if (tf > 0.88F && tf < 0.95F && qq > wid * 0.05F && qq < wid * 0.25F) { float d = Math.abs(tf - 0.915F) + Math.abs(qq - wid * 0.15F) * 0.1F; if (d < eyeBest) { eyeBest = d; eye = i; } }
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!solid[i] || isHead(x, y)) continue;                         // (the head's off: no skull)
            float qq = q(x, y), tf = tailFrac(x, y), aq = Math.abs(qq);
            int band = Math.round(along(x, y) / px);
            int slant = Math.round(aq / px * 0.7F);                          // the ribs sweep back toward the tail
            float hgh = 0.0F;
            boolean dk = false;
            if (aq < px * 0.6F && tf > 0.08F) {   // (right up to where the head was cut)                    // the backbone: knobbly vertebrae
                boolean knob = (band & 1) == 0;
                hgh = knob ? 0.6F : 0.46F; dk = !knob;
            } else if (((band + slant) & 1) == 0 && tf > 0.26F
                    && aq < wid * 0.47F * (0.4F + 0.6F * (tf - 0.26F) / 0.6F)) {
                hgh = aq > wid * 0.32F ? 0.2F : 0.3F;                         // the ribs, thinning to the tips
                dk = aq > wid * 0.36F;
            } else if (tf <= 0.1F && aq < wid * 0.55F * (1.0F - tf * 3.0F) + px && ((band + Math.round(aq / px)) & 1) == 0) {
                hgh = 0.24F;                                                 // the tail fan's rays
            } else if (tf > 0.1F && tf <= 0.14F && aq < px * 1.6F) {
                hgh = 0.4F;                                                  // where the tail joins
            }
            if (hgh > 0.0F) { b[i] = true; bh[i] = hgh; dark[i] = dk; n++; }
        }
        if (n == 0) return;
        // the bone's own picture: its lightest and a shadow tone
        float uL = 0.5F, vL = 0.5F, uD = 0.5F, vD = 0.5F;
        ResourceLocation boneSpr = null;
        try {
            Optional<?> oi = (Optional<?>) vIcon.invoke(null, new ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "bone"))));
            if (oi.isPresent()) {
                Object icon = oi.get();
                int iw = (Integer) vW.invoke(icon), ih = (Integer) vH.invoke(icon);
                List<int[]> tones = new ArrayList<>();
                for (int y = 0; y < ih; y++) for (int x = 0; x < iw; x++) if ((Boolean) vSolid.invoke(icon, x, y)) tones.add(new int[]{x, y, lum((Integer) vColor.invoke(icon, x, y))});
                if (tones.size() > 3) {
                    tones.sort((a1, a2) -> a2[2] - a1[2]);
                    int[] li = tones.get(0), sh = tones.get(Math.min(tones.size() - 1, tones.size() / 2));
                    uL = (li[0] + 0.5F) / iw; vL = (li[1] + 0.5F) / ih; uD = (sh[0] + 0.5F) / iw; vD = (sh[1] + 0.5F) / ih;
                    boneSpr = (ResourceLocation) vSprite.invoke(icon);
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (boneSpr == null) { int si = flakeSrc; uL = ((si % w) + 0.5F) / w; vL = ((si / w) + 0.5F) / h; uD = uL; vD = vL; }
        List<float[]> out = quads[BONES];
        out.clear();
        float hp = px * 0.5F;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!b[i]) continue;
            float top = bh[i];
            float u = dark[i] ? uD : uL, v = dark[i] ? vD : vL;
            float cx = lx(x), cz = lz(y), x0 = cx - hp, x1 = cx + hp, z0 = cz - hp, z1 = cz + hp;
            out.add(new float[]{x0, top, z0, x1, top, z0, x1, top, z1, x0, top, z1, u, v, 0, 1, 0});
            float nU = y == 0 || !b[i - w] ? 0 : bh[i - w], nD = y == h - 1 || !b[i + w] ? 0 : bh[i + w];
            float nL = x == 0 || !b[i - 1] ? 0 : bh[i - 1], nR = x == w - 1 || !b[i + 1] ? 0 : bh[i + 1];
            if (nU < top) out.add(new float[]{x0, top, z1, x1, top, z1, x1, nU, z1, x0, nU, z1, uD, vD, 0, 0, 1});
            if (nD < top) out.add(new float[]{x1, top, z0, x0, top, z0, x0, nD, z0, x1, nD, z0, uD, vD, 0, 0, -1});
            if (nL < top) out.add(new float[]{x1, top, z1, x1, top, z0, x1, nL, z0, x1, nL, z1, uD, vD, 1, 0, 0});
            if (nR < top) out.add(new float[]{x0, top, z0, x0, top, z1, x0, nR, z1, x0, nR, z0, uD, vD, -1, 0, 0});
        }
        spr[BONES] = boneSpr;
        boneSet = b;
        mx[BONES] = 0.0F; mz[BONES] = 0.0F; kind[BONES] = STILL; age[BONES] = -1.0F; ly[BONES] = 0.0F;
        tint[BONES] = 0xFFFFFFFF; dragX[BONES] = 0.0F; dragZ[BONES] = 0.0F;
        used[BONES] = true; dirty[BONES] = true;
        bonesOn = true; boneAge = 0.0F;
    }
    private static boolean[] boneSet;
    private static void bonesFrame(Object board, StationView s, boolean somethingOn, float dt) {
        if (!bonesOn) return;
        Optional<NodeView> on = s.node("hox_sl_" + BONES);
        if (on.isEmpty() || somethingOn) { bonesOn = false; used[BONES] = false; on.ifPresent(n -> n.setVisible(false)); return; }
        NodeView n = on.get();
        boneAge += dt;
        if (boneAge > 5.0F) { bonesOn = false; used[BONES] = false; n.setVisible(false); return; }
        if (dirty[BONES]) { n.setShape(shape(BONES), spr[BONES] != null ? spr[BONES] : sprite); n.setTint(tint[BONES]); dirty[BONES] = false; }
        n.moveTo(AX, AY, AZ, 0.0F);
        n.setVisible(true);
        try {
            Minecraft mc = Minecraft.getInstance();
            boolean down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), 0) == 1;
            boolean press = down && !mouseWas;
            mouseWas = down;
            if (!press || boneAge < 0.4F) return;
            knife(board);
            boolean over = n.isHovered();
            if (!over && !Float.isNaN(knX) && boneSet != null) {
                for (int y = 0; y < h && !over; y++) for (int x = 0; x < w && !over; x++)
                    if (boneSet[y * w + x] && Math.hypot(knX - lx(x), knZ - lz(y)) < 1.3F) over = true;
            }
            if (!over) return;
            bonesOn = false; used[BONES] = false; n.setVisible(false);
            com.handsonextras.forge.PackReach.useHeld(3);
            sfx("entity.skeleton.step", 0.5F, 1.3F); sfx("entity.item.pickup", 0.4F, 1.0F);
            KnifeTricks.say("+2 bone meal", 0xFFF0E8D0);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static void setPiece(int k, boolean[] p, float l, float hgh, boolean skinTop, boolean skinBot, float dx, float dz) {
        float sx = 0, sz = 0; int sn = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (p[y * w + x]) { sx += lx(x); sz += lz(y); sn++; }
        if (sn == 0) { used[k] = false; return; }
        spr[k] = null;
        pix[k] = p; lo[k] = l; hi[k] = hgh; tint[k] = 0; dragX[k] = 0.0F; dragZ[k] = 0.0F; ly[k] = 0.0F; topSkin[k] = skinTop; botSkin[k] = skinBot;
        mx[k] = sx / sn; mz[k] = sz / sn; nX[k] = dx; nZ[k] = dz;
        quads[k].clear();
        meshOf(k);
        used[k] = true; dirty[k] = true;
    }

    // ---------------------------------------------------------------- the solid picture
    private static java.lang.reflect.Method vIcon, vW, vH, vSolid, vColor, vSprite;

    private static boolean build(ItemStack stack) {
        try {
            if (vIcon == null) {
                Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
                Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
                vIcon = iv.getDeclaredMethod("icon", ItemStack.class); vIcon.setAccessible(true);
                vW = ic.getDeclaredMethod("width"); vW.setAccessible(true);
                vH = ic.getDeclaredMethod("height"); vH.setAccessible(true);
                vSolid = ic.getDeclaredMethod("solid", int.class, int.class); vSolid.setAccessible(true);
                vColor = ic.getDeclaredMethod("color", int.class, int.class); vColor.setAccessible(true);
                vSprite = ic.getDeclaredMethod("sprite"); vSprite.setAccessible(true);
            }
            Optional<?> oi = (Optional<?>) vIcon.invoke(null, stack);
            if (oi.isEmpty()) return false;
            Object icon = oi.get();
            w = (Integer) vW.invoke(icon); h = (Integer) vH.invoke(icon);
            solid = new boolean[w * h];
            int[] col = new int[w * h];
            int count = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                solid[y * w + x] = (Boolean) vSolid.invoke(icon, x, y);
                col[y * w + x] = (Integer) vColor.invoke(icon, x, y);
                if (solid[y * w + x]) count++;
            }
            if (count < 6) return false;
            sprite = (ResourceLocation) vSprite.invoke(icon);
            px = 10.0F / Math.max(w, h);                                    // as big as the board shows it
            float[] dist = new float[w * h];
            for (int i = 0; i < w * h; i++) dist[i] = solid[i] ? 999.0F : 0.0F;
            for (int pass = 0; pass < 2; pass++) {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) relax(dist, x, y);
                for (int y = h - 1; y >= 0; y--) for (int x = w - 1; x >= 0; x--) relax(dist, x, y);
            }
            float maxD = 1.0F;
            for (float d : dist) if (d < 900 && d > maxD) maxD = d;
            hgt = new float[w * h];
            for (int i = 0; i < w * h; i++) {
                if (!solid[i]) continue;
                float e = Math.min(1.0F, dist[i] / Math.min(2.5F, maxD));
                float m = (float) Math.pow(Math.min(1.0F, dist[i] / maxD), 0.6);
                hgt[i] = fish ? 0.3F + 1.35F * (float) Math.sqrt(e) * (0.55F + 0.45F * m)       // a fish, thin at the fins
                              : 0.55F + 0.7F * (float) Math.sqrt(e) + 0.5F * m;                 // a loaf, as tall as a sandwich
            }
            // the inside (cut faces, and a fish's flesh underneath): the picture's lightest tones
            List<int[]> light = new ArrayList<>();
            for (int i = 0; i < w * h; i++) if (solid[i]) light.add(new int[]{i, lum(col[i])});
            light.sort((a, b) -> b[1] - a[1]);
            int nl = Math.max(1, light.size() / (fish ? 6 : 4));
            Random rnd = new Random(stack.getItem().hashCode());
            crumbSrc = new int[w * h];
            int l0 = light.get(0)[0], l1 = light.get(Math.min(light.size() - 1, Math.max(1, nl / 2)))[0];
            for (int i = 0; i < w * h; i++) crumbSrc[i] = l0;
            fleshA = l0; fleshB = l1;
            scrapeSrc = new int[w * h];
            int nm = Math.max(1, light.size() / 3);
            for (int i = 0; i < w * h; i++) scrapeSrc[i] = light.get(nl / 2 + rnd.nextInt(Math.max(1, nm - nl / 2)))[0];
            scrapeRoll = new float[w * h];
            for (int i = 0; i < w * h; i++) scrapeRoll[i] = rnd.nextFloat();
            cuts = null;
            try { ResourceLocation key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()); if (key != null && fish) cuts = FishCuts.of(key.toString()); } catch (Throwable t) { cuts = null; }
            axis();
            headEnd(col);
            fishCol = col;
            fleshMap = null;
            try { boolean[] all = solid.clone(); if (slicePicture(all)) buildFleshMap(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            flakeSrc = fish ? light.get(0)[0] : light.get(light.size() - 1)[0];   // silver scale / brown crust
            java.util.Arrays.fill(flShaped, false);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-SLICE] 3D " + path(stack) + " failed: " + t);
            return false;
        }
    }
    private static void relax(float[] d, int x, int y) {
        int i = y * w + x;
        if (!solid[i]) return;
        float best = d[i];
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            if (dx == 0 && dy == 0) continue;
            int xx = x + dx, yy = y + dy;
            float nd = (xx < 0 || yy < 0 || xx >= w || yy >= h) ? 0.0F : d[yy * w + xx];
            best = Math.min(best, nd + (dx != 0 && dy != 0 ? 1.414F : 1.0F));
        }
        d[i] = best;
    }
    private static int lum(int c) { return ((c >> 16) & 0xFF) * 3 + ((c >> 8) & 0xFF) * 6 + (c & 0xFF); }
    /** A pixel's middle on the board, the way the board lays the picture out (mirrored, round the middle). */
    private static float lx(int x) { return (w / 2.0F - x - 0.5F) * px; }
    private static float lz(int y) { return (h / 2.0F - y - 0.5F) * px; }

    /** Its long way (from the picture's own spread), how far it reaches, and how wide it is. */
    private static void axis() {
        double sx = 0, sz = 0; int n = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) { sx += lx(x); sz += lz(y); n++; }
        cmx = (float) (sx / n); cmz = (float) (sz / n);
        double cxx = 0, czz = 0, cxz = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) {
            double dx = lx(x) - cmx, dz = lz(y) - cmz; cxx += dx * dx; czz += dz * dz; cxz += dx * dz;
        }
        double a = 0.5 * Math.atan2(2 * cxz, cxx - czz);
        ux = (float) Math.cos(a); uz = (float) Math.sin(a);
        // a deep-bodied fish with big fins (Agave Bream...) is about as tall as it's long, so its spread can't tell its long
        // way and the cuts went across the fins and tail. Then the way fish pictures are drawn is used: corner to corner,
        // from the tail (bottom left) to the head (top right)
        double mid = (cxx + czz) / 2.0, dev = Math.sqrt((cxx - czz) * (cxx - czz) / 4.0 + cxz * cxz);
        double big = mid + dev, small = Math.max(1e-6, mid - dev);
        if (big / small < 1.8) {
            float dx = lx(w - 1) - lx(0), dz = lz(0) - lz(h - 1);
            float dl = (float) Math.sqrt(dx * dx + dz * dz);
            if (dl > 1e-4F) { ux = dx / dl; uz = dz / dl; }
        }
        // the belly is the side toward the bottom of the picture (fish are drawn belly down): the gut cut runs along the
        // negative side of the line (qBelly), so the line is turned round if the bottom came out on the other side
        if ((lx(w / 2) - cmx) * -uz + (lz(h - 1) - cmz) * ux > 0.0F) { ux = -ux; uz = -uz; }
        if (cuts != null) {                                                // hand-set (FishCuts): tail to head, and its belly side
            float dx = lx(cuts[0][0]) - lx(cuts[1][0]), dz = lz(cuts[0][1]) - lz(cuts[1][1]);
            float dl = (float) Math.sqrt(dx * dx + dz * dz);
            if (dl > 1e-4F) { ux = dx / dl; uz = dz / dl; }
            int[] b = cuts[3];
            boolean flip = b != null ? qOf(lx(b[0]), lz(b[1])) > 0.0F
                                     : (lx(w / 2) - cmx) * -uz + (lz(h - 1) - cmz) * ux > 0.0F;
            if (flip) { ux = -ux; uz = -uz; }
        }
        pLo = 1e9F; pHi = -1e9F; float qLo = 1e9F, qHi = -1e9F;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) {
            float p = along(x, y), q = (lx(x) - cmx) * -uz + (lz(y) - cmz) * ux;
            pLo = Math.min(pLo, p - px * 0.5F); pHi = Math.max(pHi, p + px * 0.5F);
            qLo = Math.min(qLo, q); qHi = Math.max(qHi, q);
        }
        wid = qHi - qLo + px;
    }
    private static float along(int x, int y) { return (lx(x) - cmx) * ux + (lz(y) - cmz) * uz; }
    /** How far a pixel is from the end the cutting starts at. */
    private static void meshOf(int k) {
        boolean[] p = pix[k];
        List<float[]> out = quads[k];
        int c = comp(k);
        List<float[]> fout = c >= 0 && slUV != null && slSprite != null ? quads[c] : null;
        if (fout != null) fout.clear();
        float hp = px * 0.5F, ox = mx[k], oz = mz[k];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!p[i]) continue;
            float cx = lx(x) - ox, cz = lz(y) - oz, top = hgt[i] * hi[k], bot = hgt[i] * lo[k];
            float x0 = cx - hp, x1 = cx + hp, z0 = cz - hp, z1 = cz + hp;
            float u = ((i % w) + 0.5F) / w, v = ((i / w) + 0.5F) / h;
            int ci = fleshMap != null ? fleshMap[i] : (Math.floorMod(Math.round(along(x, y) / px), 3) == 0) ? fleshB : fleshA;   // the inside: the slice's colours, from the first cut
            float cu = ((ci % w) + 0.5F) / w, cv = ((ci / w) + 0.5F) / h;
            if (sliceTex[k] && slUV != null) {                                // the slice's own picture, laid along the fish
                u = slUV[i * 2]; v = slUV[i * 2 + 1]; cu = u; cv = v;
            }
            float su = slUV != null ? slUV[i * 2] : cu, sv = slUV != null ? slUV[i * 2 + 1] : cv;
            float tu = u, tv = v;                                        // the skin on top: scaled patches lighter
            if (false && scrapeRoll[i] < scraped) { int si = scrapeSrc[i]; tu = ((si % w) + 0.5F) / w; tv = ((si / w) + 0.5F) / h; }
            if (topSkin[k]) out.add(new float[]{x0, top, z0, x1, top, z0, x1, top, z1, x0, top, z1, tu, tv, 0, 1, 0});
            else (fout != null ? fout : out).add(new float[]{x0, top, z0, x1, top, z0, x1, top, z1, x0, top, z1, fout != null ? su : cu, fout != null ? sv : cv, 0, 1, 0});
            if (botSkin[k]) out.add(new float[]{x0, bot, z1, x1, bot, z1, x1, bot, z0, x0, bot, z0, u, v, 0, -1, 0});
            else (fout != null ? fout : out).add(new float[]{x0, bot, z1, x1, bot, z1, x1, bot, z0, x0, bot, z0, fout != null ? su : cu, fout != null ? sv : cv, 0, -1, 0});
            float fu2 = fout != null ? su : cu, fv2 = fout != null ? sv : cv;
            List<float[]> fo = fout != null ? fout : out;
            side(out, fo, k, x, y - 1, x0, z1, x1, z1, top, bot, u, v, fu2, fv2, 0, 1);
            side(out, fo, k, x, y + 1, x1, z0, x0, z0, top, bot, u, v, fu2, fv2, 0, -1);
            side(out, fo, k, x - 1, y, x1, z1, x1, z0, top, bot, u, v, fu2, fv2, 1, 0);
            side(out, fo, k, x + 1, y, x0, z0, x0, z1, top, bot, u, v, fu2, fv2, -1, 0);
        }
        if (c >= 0) { spr[c] = slSprite; dirty[c] = true; }
    }
    private static void side(List<float[]> out, List<float[]> fo, int k, int x, int y, float ax, float az, float bx, float bz,
                             float top, float bot, float u, float v, float cu, float cv, float nx, float nz) {
        boolean in = x >= 0 && y >= 0 && x < w && y < h && solid[y * w + x];
        boolean mine = in && pix[k][y * w + x];
        if (!mine) {                                                       // its edge: crust / skin, or a cut face
            boolean cut = in;
            float fu = cut ? cu : u, fv = cut ? cv : v;
            (cut ? fo : out).add(new float[]{ax, top, az, bx, top, bz, bx, bot, bz, ax, bot, az, fu, fv, nx, 0, nz});
            return;
        }
        int j = y * w + x;
        float nt = hgt[j] * hi[k], nb = hgt[j] * lo[k];
        if (nt < top - 1.0e-3F) out.add(new float[]{ax, top, az, bx, top, bz, bx, Math.max(nt, bot), bz, ax, Math.max(nt, bot), az, u, v, nx, 0, nz});
        if (nb > bot + 1.0e-3F) fo.add(new float[]{ax, Math.min(nb, top), az, bx, Math.min(nb, top), bz, bx, bot, bz, ax, bot, az, cu, cv, nx, 0, nz});
    }

    // ---------------------------------------------------------------- the moving
    private static final float TIP_T = 0.55F, FLY_T = 0.7F;

    private static void animate(StationView s, float dt) {
        for (int c = 6; c <= 9; c++) {                                       // the insides go with their pieces
            int p = parentOf(c);
            boolean has = used[p] && !quads[c].isEmpty() && slSprite != null;
            if (!has) { used[c] = false; continue; }
            boolean pm = age[p] >= 0.0F && age[p] < 2.5F;
            used[c] = true; kind[c] = kind[p]; age[c] = age[p]; delay[c] = delay[p]; slide[c] = slide[p]; hop[c] = hop[p];
            flip[c] = flip[p]; twist[c] = twist[p]; nX[c] = nX[p]; nZ[c] = nZ[p]; ext[c] = ext[p]; mx[c] = mx[p]; mz[c] = mz[p];
            dragX[c] = dragX[p]; dragZ[c] = dragZ[p]; ly[c] = ly[p]; manual[c] = true; tint[c] = 0; spr[c] = slSprite;
            if (pm || dirty[p]) dirty[c] = true;
        }
        for (int k = 0; k < N; k++) {
            if (k == BONES) continue;
            final int kk = k;
            if (!used[k]) { s.node("hox_sl_" + kk).ifPresent(nd -> nd.setVisible(false)); continue; }
            Optional<NodeView> on = s.node("hox_sl_" + k);
            if (on.isEmpty()) continue;
            NodeView n = on.get();
            boolean moving = age[k] >= 0.0F && age[k] < 2.5F;
            if (age[k] >= 0.0F && !manual[k]) age[k] += dt;
            if (((k == GUTS && kind[k] == FLY) || (k == TOP && tossed)) && age[k] > FLY_T + 0.1F) { used[k] = false; n.setVisible(false); continue; }   // (thrown away: gone)
            if (k == LINE) {                                               // the cut mark: drawn the way Hands-On Delight draws its own
                if (dirty[k]) { MeshShape ls = markShape(); if (ls != null) n.setShape(ls, MARK_TEX, true); n.setTint(MARK_TINT); dirty[k] = false; }
                n.moveTo(AX, AY, AZ, 0.0F); n.setVisible(true); continue;
            }
            if (moving || dirty[k]) {
                n.setShape(shape(k), spr[k] != null ? spr[k] : sprite);
                n.setTint(tint[k] == 0 ? 0xFFFFFFFF : tint[k]);
                dirty[k] = false;
            }
            n.moveTo(AX, AY, AZ, 0.0F);
            n.setVisible(true);
        }
    }

    // Hands-On Delight's cut mark (BoardBehavior.drawMarks): a flat, see-through white strip on white concrete
    private static final ResourceLocation MARK_TEX = new ResourceLocation("minecraft", "block/white_concrete");
    private static final int MARK_TINT = 0xA0FFFFFF;
    private static MeshShape markShape() {
        if (quads[LINE].isEmpty()) return null;
        float[] q = quads[LINE].get(0);   // (start -n, end -n, end +n, start +n)
        float sx = (q[0] + q[9]) * 0.5F, sz = (q[2] + q[11]) * 0.5F, ex = (q[3] + q[6]) * 0.5F, ez = (q[5] + q[8]) * 0.5F, y = q[1];
        float nx = (q[9] - q[0]) * 0.5F, nz = (q[11] - q[2]) * 0.5F;
        float dx = ex - sx, dz = ez - sz, len = (float) Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-3F) return null;
        dx /= len; dz /= len;
        MeshShape.Builder mb = MeshShape.builder();
        for (float a = 0.0F; a < len; a += 1.05F) {                    // dashes 0.6 long, 0.45 apart, as Hands-On Delight's
            float b = Math.min(len, a + 0.6F);
            float x0 = sx + dx * a, z0 = sz + dz * a, x1 = sx + dx * b, z1 = sz + dz * b;
            mb.corner(x0 - nx, y, z0 - nz, 0.0F, 1.0F, 0.0F, 1.0F, 0.0F)
              .corner(x0 + nx, y, z0 + nz, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F)
              .corner(x1 + nx, y, z1 + nz, 1.0F, 0.0F, 0.0F, 1.0F, 0.0F)
              .corner(x1 - nx, y, z1 - nz, 1.0F, 1.0F, 0.0F, 1.0F, 0.0F);
        }
        return mb.build();
    }
    /** The piece's quads where they are now. */
    private static MeshShape shape(int k) {
        float t = age[k] < 0.0F ? -1.0F : age[k] - delay[k];
        float ox = 0, oy = 0, oz = 0, ang = 0, yaw = 0, pivot = 0;
        if (t >= 0.0F && kind[k] == TIP) {                         // a slice: slides off the end and tips over flat
            float u = Math.min(1.0F, t / TIP_T);
            float d = slide[k] * smooth(Math.min(1.0F, u / 0.35F));
            float g = u < 0.2F ? 0.0F : (u - 0.2F) / 0.8F;
            float target = order[k] == 0 ? 1.52F : 1.40F;                 // (the next ones rest on the one before)
            ang = target * Math.min(1.0F, g * g);
            if (t > TIP_T) { float b = Math.min(1.0F, (t - TIP_T) / 0.22F); ang = target - 0.10F * (float) Math.sin(b * Math.PI) * (1.0F - b); }
            ox = nX[k] * d; oz = nZ[k] * d; oy = 0.015F * order[k];
            pivot = ext[k];
        } else if (t >= 0.0F && kind[k] == FLY) {                  // lifted off with a hop, turned (over)
            float u = Math.min(1.0F, t / FLY_T), e = smooth(u);
            float d = slide[k] * e;
            ox = nX[k] * d; oz = nZ[k] * d;
            oy = hop[k] * 4.0F * u * (1.0F - u);
            ang = flip[k] * smooth(Math.min(1.0F, Math.max(0.0F, (u - 0.1F) / 0.8F)));
            yaw = twist[k] * e;
            if (t > FLY_T) { float b = Math.min(1.0F, (t - FLY_T) / 0.3F); oy = 0.2F * hop[k] * (float) Math.sin(b * Math.PI) * (1.0F - b); }
        } else if (t < 0.0F && age[k] >= 0.0F) {                    // (waiting its turn)
            ang = 0.0F;
        }
        float ax = nZ[k], az = -nX[k];                                // the turn: round the line across its way off
        float c = (float) Math.cos(ang), sn = (float) Math.sin(ang);
        float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float base = 0.0F, put = 0.0F;                                  // turned round its own middle height, then set down
        if (kind[k] == FLY && flip[k] != 0.0F) {
            float top = 0.0F, bot = 1e9F;
            int pk = parentOf(k) >= 0 ? parentOf(k) : k, ck = comp(pk);
            for (float[] f : quads[pk]) for (int v = 0; v < 4; v++) { top = Math.max(top, f[v * 3 + 1]); bot = Math.min(bot, f[v * 3 + 1]); }
            if (ck >= 0) for (float[] f : quads[ck]) for (int v = 0; v < 4; v++) { top = Math.max(top, f[v * 3 + 1]); bot = Math.min(bot, f[v * 3 + 1]); }
            base = (top + bot) * 0.5F;
            float done = Math.min(1.0F, Math.abs(ang / flip[k]));
            put = base * (1.0F - done) + (top - bot) * 0.5F * done;     // from where it was to lying on the board
        }
        MeshShape.Builder mb = MeshShape.builder();
        float[] p = new float[3], q = new float[3];
        for (float[] f : quads[k]) {
            float[] o = new float[12];
            for (int v = 0; v < 4; v++) {
                p[0] = f[v * 3] - nX[k] * pivot; p[1] = f[v * 3 + 1] - base; p[2] = f[v * 3 + 2] - nZ[k] * pivot;
                rot(p, ax, az, c, sn, q);
                float rx = q[0] + nX[k] * pivot, rz = q[2] + nZ[k] * pivot;
                float yx = rx * cy - rz * sy, yz = rx * sy + rz * cy;
                o[v * 3] = yx + mx[k] + ox + dragX[k]; o[v * 3 + 1] = q[1] + oy + ly[k] + (base != 0.0F ? put : 0.0F); o[v * 3 + 2] = yz + mz[k] + oz + dragZ[k];
            }
            p[0] = f[14]; p[1] = f[15]; p[2] = f[16];
            rot(p, ax, az, c, sn, q);
            float nx = q[0] * cy - q[2] * sy, nz = q[0] * sy + q[2] * cy, ny = q[1];
            float u = f[12], vv = f[13];
            mb.corner(o[0], o[1], o[2], u, vv, nx, ny, nz).corner(o[3], o[4], o[5], u, vv, nx, ny, nz)
              .corner(o[6], o[7], o[8], u, vv, nx, ny, nz).corner(o[9], o[10], o[11], u, vv, nx, ny, nz);
            mb.corner(o[9], o[10], o[11], u, vv, -nx, -ny, -nz).corner(o[6], o[7], o[8], u, vv, -nx, -ny, -nz)
              .corner(o[3], o[4], o[5], u, vv, -nx, -ny, -nz).corner(o[0], o[1], o[2], u, vv, -nx, -ny, -nz);
        }
        return mb.build();
    }
    /** Rodrigues: p turned by (c, s) round the axis (ax, 0, az) (unit). */
    private static void rot(float[] p, float ax, float az, float c, float s, float[] out) {
        float kx = ax, ky = 0.0F, kz = az;
        float dot = kx * p[0] + kz * p[2];
        float crx = ky * p[2] - kz * p[1], cry = kz * p[0] - kx * p[2], crz = kx * p[1] - ky * p[0];
        out[0] = p[0] * c + crx * s + kx * dot * (1 - c);
        out[1] = p[1] * c + cry * s + ky * dot * (1 - c);
        out[2] = p[2] * c + crz * s + kz * dot * (1 - c);
    }
    private static float smooth(float x) { x = Math.max(0.0F, Math.min(1.0F, x)); return x * x * (3.0F - 2.0F * x); }

    // ---------------------------------------------------------------- fx
    private static void cutFx(boolean f) {
        float x = Float.isNaN(knX) ? cmx : knX, z = Float.isNaN(knX) ? cmz : knZ;
        burst(x, z, 4, false);
        sfx("entity.cod.flop", 0.5F, 1.15F); sfx("block.slime_block.step", 0.25F, 1.4F);
    }
    private static void burst(float x, float z, int count, boolean scale) {
        for (int i = 0; i < count; i++) {
            int slot = -1; float oldest = -1;
            for (int k = 0; k < FL; k++) { if (fl[k] == null) { slot = k; break; } if (fl[k][6] > oldest) { oldest = fl[k][6]; slot = k; } }
            double a = R.nextDouble() * Math.PI * 2;
            float sp = 3.0F + R.nextFloat() * 5.0F;
            fl[slot] = scale ? new float[]{x, 1.4F + R.nextFloat() * 0.5F, z, (float) Math.cos(a) * sp * 0.6F, 4.0F + R.nextFloat() * 4.0F, (float) Math.sin(a) * sp * 0.6F, 0.0F, 0.7F + R.nextFloat() * 0.6F, R.nextFloat() * 360.0F} : new float[]{x, 1.4F + R.nextFloat() * 0.5F, z, (float) Math.cos(a) * sp, 6.0F + R.nextFloat() * 6.0F, (float) Math.sin(a) * sp,
                    0.0F, 0.9F + R.nextFloat() * 0.7F, R.nextFloat() * 360.0F};
        }
    }
    private static boolean anyFlakes() { for (float[] f : fl) if (f != null) return true; return false; }
    private static void flakes(StationView s, float dt) {
        Vector3f at = new Vector3f(AX, AY, AZ);
        for (int k = 0; k < FL; k++) {
            Optional<NodeView> on = s.node("hox_fl_" + k);
            if (on.isEmpty()) continue;
            NodeView n = on.get();
            float[] f = fl[k];
            if (f == null) { n.setVisible(false); continue; }
            if (!flShaped[k]) { flakeShape(n); flShaped[k] = true; }
            f[6] += dt;
            if (f[6] > f[7]) { fl[k] = null; n.setVisible(false); continue; }
            if (f[1] > 0.05F) {
                f[4] -= 38.0F * dt;
                f[0] += f[3] * dt; f[1] += f[4] * dt; f[2] += f[5] * dt;
                f[8] += 540.0F * dt;
                if (f[1] <= 0.05F) { f[1] = 0.05F; f[3] *= 0.2F; f[5] *= 0.2F; }
            }
            float fade = Math.min(1.0F, (f[7] - f[6]) / 0.3F);
            n.moveTo(at.x + f[0], at.y + f[1], at.z + f[2], 0.0F);
            n.rotateTo(f[8] * 0.7F, f[8], 0.0F, 0.0F);
            n.scaleTo(Math.max(0.05F, fade), 0.0F);
            n.setVisible(true);
        }
    }
    private static void flakeShape(NodeView n) {
        if (sprite == null) return;
        float u = ((flakeSrc % w) + 0.5F) / w, v = ((flakeSrc / w) + 0.5F) / h;
        float a = fish ? 0.32F : 0.28F, t = fish ? 0.05F : 0.22F;   // scales: thin and round-ish; crumbs: little lumps
        MeshShape.Builder mb = MeshShape.builder();
        float[][] fc = {{0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
        for (float[] d : fc) {
            float[][] c = new float[4][3];
            for (int i = 0; i < 4; i++) {
                float s1 = (i == 0 || i == 3) ? -1 : 1, s2 = (i < 2) ? -1 : 1;
                if (d[1] != 0) c[i] = new float[]{s1 * a, d[1] * t, s2 * a};
                else if (d[0] != 0) c[i] = new float[]{d[0] * a, s1 * t, s2 * a};
                else c[i] = new float[]{s1 * a, s2 * t, d[2] * a};
            }
            for (int i = 0; i < 4; i++) mb.corner(c[i][0], c[i][1], c[i][2], u, v, d[0], d[1], d[2]);
            for (int i = 3; i >= 0; i--) mb.corner(c[i][0], c[i][1], c[i][2], u, v, -d[0], -d[1], -d[2]);
        }
        n.setShape(mb.build(), sprite);
        n.setTint(0xFFFFFFFF);
    }

    private static void sfx(String id, float vol, float pitch) {
        if (st == null) return;
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(new ResourceLocation("minecraft", id));
            st.playSound(e, null, Math.max(0.03F, vol * 0.55F), pitch * (0.92F + R.nextFloat() * 0.16F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
}
