package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Quaternionf;

import java.util.Optional;

/**
 * Anything on a stick, at the cutting board. Put a stick (or skewer) on the board and it pops out of the bag into
 * your LEFT hand, held up like a skewer. Whatever food you take from the bag you hold in your RIGHT hand; carry it to
 * the stick's tip and push down to stab it on: it slides down the stick. When the recipe is done the board makes the
 * dish as usual and your left hand lowers.
 *
 * All of it is drawn flat on the screen over the scene (the board's own look of the stick and its layers is hidden
 * meanwhile); what's on the stick is the board's own layers, so the board still decides what fits.
 */
public final class BoardStick {
    private BoardStick() { }

    // ---------------------------------------------------------------- state (from the board, each frame)
    private static boolean up;                 // a stick is on the board
    private static Item stick;
    private static final Item[] foods = new Item[9];
    private static int foodCount;
    private static float popT = 1.0F, downT = 1.0F;   // stick popping out of the bag / left hand lowering
    private static final float[] slide = new float[9];  // each food sliding down from the tip (0 .. 1)
    private static long lastNs;
    private static final long T0 = System.nanoTime();
    private static boolean said;
    private static StationView st;

    // the stab
    private static boolean armed;              // the food was over the tip, ready to go down
    private static long stabAt, placedAt;
    private static float lastHy = Float.NaN;
    private static final float HELD = 0.2F;           // food in hand and on the stick: this share of the screen's height
    private static final float[] stabAtPos = new float[9];
    private static boolean hidCarried;
    private static ItemStack dish;                 // the finished dish, held in the left hand
    private static float dishFly = -1.0F;          // its flight into the bag (0 .. 1), -1 while held
    private static float flipT = -1.0F;            // the toss: up spinning, turning into the dish, caught (0 .. 1)
    private static long pendingUntil, lastHeldAt;
    private static float armTw;
    private static final float SNAP = 1.45F;          // how far the wrist snaps over in the flick (radians)
    // the throw's key poses: times, values, speeds (per second). Hand height (share of screen height, + is down),
    // across (share of width), and the wrist's twist (radians): cock back, whip up and snap over (the release is the
    // third key, at full speed), follow through, settle.
    private static final float[] AY_T = {0.0F, 0.10F, 0.20F, 0.34F, 0.54F}, AY_V = {0.0F, 0.08F, -0.34F, -0.30F, 0.0F}, AY_S = {0.0F, 0.0F, -3.6F, 0.0F, 0.0F};
    private static final float[] AX_T = AY_T, AX_V = {0.0F, -0.015F, 0.040F, 0.030F, 0.0F}, AX_S = {0.0F, 0.0F, 0.35F, 0.0F, 0.0F};
    private static final float[] TW_T = AY_T, TW_V = {0.0F, 0.50F, 0.50F - SNAP, -0.80F, 0.0F}, TW_S = {0.0F, 0.0F, -26.0F, 0.0F, 0.0F};

    /** A smooth path through key values with given speeds (cubic Hermite between keys). */
    private static float keys(float t, float[] kt, float[] kv, float[] ks) {
        int i = 0;
        while (i < kt.length - 2 && t > kt[i + 1]) i++;
        float d = kt[i + 1] - kt[i], u = Math.max(0.0F, Math.min(1.0F, (t - kt[i]) / d));
        float h00 = 2 * u * u * u - 3 * u * u + 1, h10 = u * u * u - 2 * u * u + u, h01 = -2 * u * u * u + 3 * u * u, h11 = u * u * u - u * u;
        return kv[i] * h00 + ks[i] * d * h10 + kv[i + 1] * h01 + ks[i + 1] * d * h11;
    }
    private static Item lastHeld;
    private static boolean wasPending;

    /** The board's own look of the made dish (and its "made it" flourish): hidden, the dish is in your hand. */
    private static void hideBoardDish(StationView s) {
        s.node("item").ifPresent(nd -> nd.setVisible(false));
        s.node("item_block").ifPresent(nd -> nd.setVisible(false));
        s.node("pile").ifPresent(nd -> nd.setVisible(false));
        s.node("lift").ifPresent(nd -> nd.setVisible(false));
        for (String id : new String[]{"layer", "item_crack", "item_gone", "block_gone"}) s.node(id).ifPresent(nd -> nd.setVisible(false));
        for (int i = 0; i < 9; i++) {
            s.node("lift_" + i).ifPresent(nd -> nd.setVisible(false));
            s.node("layer_" + i).ifPresent(nd -> nd.setVisible(false));
        }
    }

    static boolean isStick(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try {
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_());
            String n = k == null ? "" : k.m_135815_();
            if (s.m_41720_().m_41472_()) return false;          // a finished dish on a stick (barbecue_stick ...) is food, not a stick
            return n.equals("stick") || n.contains("skewer") || n.endsWith("_stick") && !n.contains("butter") && !n.contains("cinnamon");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** From BoardBowl.frame: what's on the board. */
    static void frame(StationView s, ItemStack[] layers, int count, ItemStack shown) {
        boolean foc = true;
        try { foc = s.isFocused(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (!foc) {                                          // leaving (or not yet in): nothing in your hands
            if (up || dish != null || popT < 1.0F) reset();
            awayFromBoard = true;
            for (int i = 0; i < 9; i++) s.node("layer_" + i).ifPresent(nd -> nd.setVisible(false));
            return;
        }
        boolean fresh = awayFromBoard || s != st || System.nanoTime() - frameAt > 2_000_000_000L;
        awayFromBoard = false;
        if (fresh) reset();                                  // came back to the board (or another one): fresh
        frameAt = System.nanoTime();
        st = s;
        boolean now = count > 0 && isStick(layers[0]);
        // a skewer left half made from before you walked off: it goes back to you (not into your hand again)
        if (fresh) leftover = now;
        if (leftover) {
            if (!now) { leftover = false; }
            else {
                if (System.nanoTime() - placedAt > 250_000_000L) {
                    placedAt = System.nanoTime();
                    try { s.sendAction("take", new CompoundTag()); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                    if (!saidLeft) { saidLeft = true; com.handsonextras.HO.debug("[HOD-STICK] a skewer left from before: giving it back"); }
                }
                for (int i = 0; i < 9; i++) s.node("layer_" + i).ifPresent(nd -> nd.setVisible(false));
                return;
            }
        }
        // made: the dish comes up in your left hand in place of the stick (the board's own copy of it hidden)
        if (!now && up) {
            pendingUntil = System.nanoTime() + 1_500_000_000L;   // gone: the dish may follow a moment later
            // the last thing put on made the dish in the same moment, so the board never showed it on the stick:
            // put it on here (what you were holding), so it's there for the toss
            if (lastHeld != null && foodCount < 9 && System.nanoTime() - lastHeldAt < 1_500_000_000L
                    && System.nanoTime() - stabAt > 1_500_000_000L) {   // (a stab already put it on)
                foods[foodCount] = lastHeld; slide[foodCount] = 0.0F;
                if (stabAtPos[foodCount] <= 0.0F) stabAtPos[foodCount] = 0.95F;
                foodCount++;
            }
        }
        if (now) {                                       // what you're holding (the last thing put on)
            try {
                ItemStack c = Minecraft.m_91087_().f_91074_.f_36095_.m_142621_();
                if (c != null && !c.m_41619_() && !isStick(c)) { lastHeld = c.m_41720_(); lastHeldAt = System.nanoTime(); }
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        boolean pending = !now && dish == null && System.nanoTime() < pendingUntil;
        if (pending && shown != null && !shown.m_41619_() && !isStick(shown)) {
            dish = shown.m_41777_(); dishFly = -1.0F; flipT = 0.0F; pendingUntil = 0L;
            com.handsonextras.HO.debug("[HOD-STICK] made " + ForgeRegistries.ITEMS.getKey(dish.m_41720_()) + ": in your left hand (click it to put it in the bag)");
        }
        if (now || pending || dish != null) hideBoardDish(s);    // (while skewering the board shows nothing of its own)
        if (dish != null) {
            boolean still = shown != null && !shown.m_41619_() && shown.m_41720_() == dish.m_41720_();
            if (!still && dishFly < 0.0F) { dish = null; downT = 0.0F; emptyHand(); }   // taken some other way
            
        }
        if (now && !up) {
            popT = 0.0F; downT = 1.0F; java.util.Arrays.fill(slide, 1.0F); java.util.Arrays.fill(stabAtPos, 0.0F); foodCount = 0;
            if (!said) { said = true; com.handsonextras.HO.debug("[HOD-STICK] a stick on the board: into your left hand"); }
        }
        if (!now && !pending && dish == null && downT >= 1.0F && wasPending) downT = 0.0F;   // no dish came: the hand lowers
        if (!now && up && dish == null && !pending) downT = 0.0F;
        wasPending = pending;
        up = now;
        try {                                                // the board's own floating "carried" piece: gone while the
            if (now != hidCarried) { s.setCarriedHidden(now); hidCarried = now; }   // stick's out (it's in your hand instead)
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (!now && count == 0) {                            // a stick taken from the bag: straight into your left hand
            try {
                ItemStack carried = Minecraft.m_91087_().f_91074_.f_36095_.m_142621_();
                if (isStick(carried) && System.nanoTime() - placedAt > 800_000_000L) {
                    placedAt = System.nanoTime();
                    CompoundTag t = new CompoundTag();
                    t.m_128379_("one", true);
                    s.sendAction("place", t);
                    com.handsonextras.HO.debug("[HOD-STICK] took a stick from the bag: it pops into your left hand");
                }
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        if (!now) return;
        stick = layers[0].m_41720_();
        int n = 0;
        // a whole dish on the stick: made straight away (no click needed)
        StringBuilder rk = new StringBuilder();
        for (int i = 0; i < count; i++) rk.append(ForgeRegistries.ITEMS.getKey(layers[i].m_41720_())).append(';');
        if (!rk.toString().equals(readyKey)) {
            readyKey = rk.toString();
            try {
                if (mDishOf == null) mDishOf = Class.forName("com.pockyl.handson_delight.assembly.Assembling")
                        .getMethod("dishOf", java.util.List.class, net.minecraft.world.level.Level.class, ResourceLocation.class);
                java.util.List<ItemStack> l = new java.util.ArrayList<>();
                for (int i = 0; i < count; i++) l.add(layers[i]);
                Object o = mDishOf.invoke(null, l, Minecraft.m_91087_().f_91073_, null);
                if (o instanceof Optional<?> op && op.isPresent()) {
                    s.sendAction("assemble", new CompoundTag());
                    com.handsonextras.HO.debug("[HOD-STICK] the skewer's complete: making it");
                }
            } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-STICK] dish check: " + t); }
        }
        Item[] board = new Item[9];
        for (int i = 1; i < count && i < 9; i++) board[n++] = layers[i].m_41720_();
        // what you stabbed shows on the stick straight away; the board catches up a moment later (and then it's the
        // same piece, carrying on where it is, never popping off and back on)
        boolean waiting = n < foodCount && System.nanoTime() - stabAt < 1_500_000_000L;
        if (!waiting) {
            for (int i = 0; i < n; i++) {
                if (i >= foodCount || foods[i] != board[i]) slide[i] = 0.0F;   // a new one (placed the board's way): slides on
                foods[i] = board[i];
            }
            for (int i = n; i < 9; i++) foods[i] = null;
            foodCount = n;
        }
        for (int i = 0; i < 9; i++) {                         // the board's own look of the stick and its layers: hidden
            final int li = i;
            s.node("layer_" + i).ifPresent(nd -> nd.setVisible(false));
        }
    }

    // ---------------------------------------------------------------- where things are on the screen
    /** The stick's bottom (held) and tip, in gui pixels: up and a little tilted, left of the middle. */
    private static float[] stickLine(float gw, float gh) {
        float bx = gw * 0.29F, by = gh * 0.94F, tx = gw * 0.37F, ty = gh * 0.22F;   // (its bottom runs down through the fist)
        return new float[]{bx, by, tx, ty};
    }

    /** Draws the left hand, the stick and the food on it (before your right hand). */
    static void drawLeft(GuiGraphics g, Minecraft mc, StationView s, float dt) {
        if (!HandCursor.isBoardSt(s) || System.nanoTime() - frameAt > 400_000_000L) return;   // (not at the board any more)
        boolean pend = !up && dish == null && System.nanoTime() < pendingUntil;
        if (!up && downT >= 1.0F && dish == null && !pend) return;
        float gw = g.m_280182_(), gh = g.m_280206_();
        popT = Math.min(1.0F, popT + dt / 0.55F);
        if (!up && dish == null && !pend) downT = Math.min(1.0F, downT + dt / 0.4F);
        if (dish != null && dishFly >= 0.0F) {
            dishFly = Math.min(1.0F, dishFly + dt / 0.4F);
            if (dishFly >= 1.0F) { dish = null; dishFly = -1.0F; downT = 0.0F; emptyHand(); }   // in the bag: the hand's empty
        }
        for (int i = 0; i < foodCount; i++) slide[i] = Math.min(1.0F, slide[i] + dt / 0.22F);

        float[] L = stickLine(gw, gh);
        // idle: the hand breathes and sways a little (the stick with it), never quite still
        float clk = (System.nanoTime() - T0) / 1.0e9F;
        float bob = (float) Math.sin(clk * 2.1F) * gh * 0.007F + (float) Math.sin(clk * 0.7F + 1.3F) * gh * 0.004F;
        float swayDeg = (float) Math.sin(clk * 1.25F) * 2.2F + (float) Math.sin(clk * 0.45F + 0.6F) * 1.2F;
        {
            float px = L[0] + (L[2] - L[0]) * 0.24F, py = L[1] + (L[3] - L[1]) * 0.24F;   // swaying round the fist
            double a = Math.toRadians(swayDeg);
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            float[] p0 = rot(L[0] - px, L[1] - py, ca, sa), p1 = rot(L[2] - px, L[3] - py, ca, sa);
            L = new float[]{px + p0[0], py + p0[1] + bob, px + p1[0], py + p1[1] + bob};
        }
        float e = ease(popT), d = ease(downT);
        // popping out of the bag: from the bag's mouth, spinning, growing, into the hand
        int[] bag = HandCursor.bagTarget();
        float fromX = bag != null ? bag[0] : gw * 0.9F, fromY = bag != null ? bag[1] : gh * 0.4F;
        float drop = up || dish != null || pend ? 0.0F : d * gh * 0.7F;   // lowering away when done
        float ox = (1.0F - e) * (fromX - L[0]), oy = (1.0F - e) * (fromY - L[1]) + drop;
        float bx = L[0] + ox, by = L[1] + oy, tx = L[2] + ox, ty = L[3] + oy;
        float spin = (1.0F - e) * 720.0F;
        float size = 0.35F + 0.65F * e;
        float mx = (bx + tx) / 2.0F, my = (by + ty) / 2.0F;
        tx = mx + (tx - mx) * size; ty = my + (ty - my) * size; bx = mx + (bx - mx) * size; by = my + (by - my) * size;
        if (spin != 0.0F) {
            double a = Math.toRadians(spin);
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            float[] p = rot(bx - mx, by - my, ca, sa), q = rot(tx - mx, ty - my, ca, sa);
            bx = mx + p[0]; by = my + p[1]; tx = mx + q[0]; ty = my + q[1];
        }
        // the left hand holds it low on the stick; it comes up from below as the stick arrives
        float gx = bx + (tx - bx) * 0.24F, gy = by + (ty - by) * 0.24F;   // the fist, a quarter up the stick
        float handUp = Math.min(1.0F, popT * 1.6F);
        float hy = gy + (1.0F - ease(handUp)) * gh * 0.5F + drop;
        // made: the stick's tossed up spinning, turns into the dish at the top, and drops back into your hand
        boolean showStick = dish == null;
        float sbx = bx, sby = by, stx = tx, sty = ty;
        if (dish != null && flipT >= 0.0F && flipT < 1.0F) {
            float t0 = flipT;
            flipT = Math.min(1.0F, flipT + dt / 1.0F);
            float t = flipT;
            // the sounds: the throw's whoosh, the stick whirring round as it goes up and comes down, the catch
            if (t0 < 0.17F && t >= 0.17F) sfx(s, "entity.player.attack.sweep", 0.45F, 1.45F);
            for (float w : new float[]{0.27F, 0.36F, 0.62F, 0.72F, 0.80F})
                if (t0 < w && t >= w) sfx(s, "entity.player.attack.nodamage", w < 0.5F ? 0.35F - (w - 0.27F) : 0.2F + (w - 0.62F) * 1.2F, 1.6F + (w > 0.5F ? 0.15F : 0.0F));
            if (t0 < 0.87F && t >= 0.87F) { sfx(s, "item.armor.equip_leather", 0.6F, 1.3F); sfx(s, "block.wood.hit", 0.35F, 1.4F); }
            // the arm: cocks the wrist back and dips (wind-up), then whips up hard and SNAPS the wrist over at the top --
            // that snap is the flick that sends the stick spinning -- follows through, settles, reaches up for the catch
            float ay, ax, tw;
            // one smooth motion through every key pose (each joins the next at the same speed: no stops or jerks)
            if (t < 0.54F) {
                ay = gh * keys(t, AY_T, AY_V, AY_S);
                ax = gw * keys(t, AX_T, AX_V, AX_S);
                tw = keys(t, TW_T, TW_V, TW_S);
            }
            else if (t < 0.74F) { ay = 0.0F; ax = 0.0F; tw = 0.0F; }
            else if (t < 0.86F) { float u = sm5((t - 0.74F) / 0.12F); ay = -gh * 0.07F * u; ax = 0.0F; tw = 0.0F; }
            else                { float u = (t - 0.86F) / 0.14F; ay = -gh * 0.07F * (1.0F - sm5(u)) + (float) Math.sin(u * Math.PI) * gh * 0.035F; ax = 0.0F; tw = 0.0F; }
            hy += ay; gx += ax; armTw = tw;
            // the stick: turns with the wrist until it's let go at the snap, then flies straight up spinning steadily,
            // and (as the dish) comes straight down into the hand, exactly upright
            float H = gh * 1.3F, catchY = -gh * 0.07F, lift, side = 0.0F;
            if (t < 0.20F) { lift = -ay; side = ax; }
            else if (t < 0.42F) { float u = (t - 0.20F) / 0.22F; lift = gh * 0.34F + (H - gh * 0.34F) * (1.0F - (1.0F - u) * (1.0F - u)); side = gw * 0.040F; }
            else if (t < 0.56F) { lift = H; side = gw * 0.040F; }
            else if (t < 0.86F) { float u = (t - 0.56F) / 0.30F; lift = H + (-catchY - H) * (u * u); side = gw * 0.040F * (1.0F - u); }
            else { lift = -ay; side = 0.0F; }
            float turn;
            float relA = TW_V[2];                                           // where the wrist left it at the release
            if (t < 0.20F) turn = tw;
            else if (t < 0.86F) {
                // from the release to the catch: starting at the very speed the snap gave it, easing smoothly to rest
                // upright in the hand (a smooth curve, so the spin never jumps or jerks)
                float u = (t - 0.20F) / 0.66F, D = 0.66F;
                float target = -(float) (4.0 * Math.PI);
                float v0 = TW_S[2] * D;                                     // the snap's speed at the release (per u)
                float h00 = 2 * u * u * u - 3 * u * u + 1, h10 = u * u * u - 2 * u * u + u, h01 = -2 * u * u * u + 3 * u * u;
                turn = relA * h00 + v0 * h10 + target * h01;               // (and no speed at all at the catch)
            } else turn = 0.0F;
            // turning in the fist up to the release; in the air it spins about its middle, which carries on from
            // wherever the wrist left it (no jump), easing back over the hand by the catch
            float pvx, pvy, cx, cy;
            float gpx = bx + (tx - bx) * 0.24F, gpy = by + (ty - by) * 0.24F, mpx = (bx + tx) / 2.0F, mpy = (by + ty) / 2.0F;
            if (t < 0.20F) { pvx = gpx; pvy = gpy; cx = gpx + side; cy = gpy; }
            else {
                float u = Math.min(1.0F, (t - 0.20F) / 0.66F);
                float oa = relA * (1.0F - u);
                float[] mo = rot(mpx - gpx, mpy - gpy, (float) Math.cos(oa), (float) Math.sin(oa));
                pvx = mpx; pvy = mpy; cx = gpx + mo[0] + side; cy = gpy + mo[1];
            }
            float ca = (float) Math.cos(turn), sa = (float) Math.sin(turn);
            float[] p = rot(bx - pvx, by - pvy, ca, sa), q = rot(tx - pvx, ty - pvy, ca, sa);
            sbx = cx + p[0]; sby = cy - lift + p[1]; stx = cx + q[0]; sty = cy - lift + q[1];
            showStick = t < 0.5F;
        }
        // the stick (under the hand, so the fist closes round it) -- or, once made, the dish in its place
        if (!showStick && dish != null) {
            float f = dishFly < 0.0F ? 0.0F : ease(dishFly);
            float fx0 = sbx, fy0 = sby, fx1 = stx, fy1 = sty;
            if (f > 0.0F) {                                          // into the bag: flies off, shrinking
                float tgx = bag != null ? bag[0] : gw * 0.9F, tgy = bag != null ? bag[1] : gh * 0.4F;
                float cx = (bx + tx) / 2.0F + (tgx - (bx + tx) / 2.0F) * f, cy = (by + ty) / 2.0F + (tgy - (by + ty) / 2.0F) * f;
                float k = 1.0F - 0.85F * f;
                fx0 = cx + (bx - (bx + tx) / 2.0F) * k; fy0 = cy + (by - (by + ty) / 2.0F) * k;
                fx1 = cx + (tx - (bx + tx) / 2.0F) * k; fy1 = cy + (ty - (by + ty) / 2.0F) * k;
            }
            drawAlong(g, dish, fx0, fy0, fx1, fy1, 150.0F);
            dishX0 = fx0; dishY0 = fy0; dishX1 = fx1; dishY1 = fy1;
        } else if (stick != null) drawAlong(g, new ItemStack(stick), sbx, sby, stx, sty, 150.0F);
        // the food on it: the first one furthest down, each sliding down from the tip when it goes on
        float rbx = bx, rby = by, rtx = tx, rty = ty;
        bx = sbx; by = sby; tx = stx; ty = sty;                     // (the food rides along on the toss)
        for (int i = 0; i < foodCount && showStick; i++) {
            if (foods[i] == null) continue;
            float at = 0.42F + i * 0.14F;                           // its place along the stick (0 bottom .. 1 tip): first on goes
            at = Math.min(0.92F, at);                               // lowest (just over the hand), the next ones above it
            float k = ease(slide[i]);
            float pos = Math.max(at, stabAtPos[i]) + (at - Math.max(at, stabAtPos[i])) * k;   // from where it went on, down to its place
            float px = bx + (tx - bx) * pos, py = by + (ty - by) * pos;
            float sz = gh * HELD;                                    // as big as it was in your hand: it doesn't shrink
            PoseStack ps = g.m_280168_();
            ps.m_85836_();
            ps.m_252880_(px, py, 160.0F + i);
            float stickAng = (float) Math.toDegrees(Math.atan2(ty - by, tx - bx));
            float tilt = stickAng + 90.0F + (i % 2 == 0 ? -28.0F : 24.0F) - 45.0F;   // run through, sideways and a bit askew
            ps.m_252781_(new Quaternionf().rotationZ((float) Math.toRadians(tilt)));
            ps.m_85841_(sz / 16.0F, sz / 16.0F, 1.0F);
            ps.m_252880_(-8.0F, -8.0F, 0.0F);
            g.m_280480_(new ItemStack(foods[i]), 0, 0);
            ps.m_85849_();
        }
        HandCursor.leftArm(g, mc, gx + 2.0F, hy + 2.0F, flipT >= 0.0F && flipT < 1.0F ? armTw : 0.0F);   // the left hand, holding it
        stickTipX = rtx; stickTipY = rty; stickBaseX = rbx; stickBaseY = rby;
    }
    private static float stickTipX = Float.NaN, stickTipY, stickBaseX, stickBaseY;

    /** Before your right hand: the food you're holding, as big as you'd hold it, its lower part in your fist. */
    static void drawHeldUnder(GuiGraphics g, Minecraft mc, StationView s, float hx, float hy) {
        if (!HandCursor.isBoardSt(s) || !up || popT < 1.0F) return;
        ItemStack carried = ItemStack.f_41583_;
        try { carried = mc.f_91074_.f_36095_.m_142621_(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (carried == null || carried.m_41619_() || isStick(carried)) return;
        float gh = g.m_280206_();
        float size = gh * HELD;                                     // the size you hold food at in first person
        boolean overTip = !Float.isNaN(stickTipX) && Math.abs(hx - stickTipX) < 26.0F && hy < stickTipY + 8.0F && hy > stickTipY - 70.0F;
        PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(hx - size * 0.12F, hy - size * 0.30F, 150.0F);
        ps.m_252781_(new Quaternionf().rotationZ((float) Math.toRadians(overTip ? 0 : -20)));
        ps.m_85841_(size / 16.0F, size / 16.0F, 1.0F);
        ps.m_252880_(-8.0F, -8.0F, 0.0F);
        g.m_280480_(carried, 0, 0);
        ps.m_85849_();
    }

    /** After your right hand: the stab onto the stick. */
    static void drawHeld(GuiGraphics g, Minecraft mc, StationView s, float hx, float hy) {
        if (!HandCursor.isBoardSt(s) || !up || popT < 1.0F) { armed = false; return; }
        ItemStack carried = ItemStack.f_41583_;
        try { carried = mc.f_91074_.f_36095_.m_142621_(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (carried == null || carried.m_41619_() || isStick(carried)) { armed = false; return; }
        boolean overTip = !Float.isNaN(stickTipX) && Math.abs(hx - stickTipX) < 26.0F && hy < stickTipY + 8.0F && hy > stickTipY - 70.0F;
        // the stab: over the tip, then down past it
        // the stab: the food on the stick's upper part, pushed down (no clicking)
        float vx = stickTipX - stickBaseX, vy = stickTipY - stickBaseY, l2 = vx * vx + vy * vy;
        float along = l2 > 0 ? ((hx - stickBaseX) * vx + (hy - stickBaseY) * vy) / l2 : 0.0F;
        float ca = Math.max(0.0F, Math.min(1.0F, along));
        float dist = (float) Math.hypot(hx - (stickBaseX + vx * ca), hy - (stickBaseY + vy * ca));
        float gh = g.m_280206_();
        boolean onStick = along > 0.45F && along < 1.15F && dist < Math.max(18.0F, gh * 0.06F);
        float down = Float.isNaN(lastHy) ? 0.0F : hy - lastHy;
        lastHy = hy;
        if (onStick && down > Math.max(1.5F, gh * 0.006F) && System.nanoTime() - stabAt > 350_000_000L) {
            stabAtPos[Math.min(8, foodCount)] = Math.min(1.0F, along);
            if (foodCount < 9) { foods[foodCount] = carried.m_41720_(); slide[foodCount] = 0.0F; foodCount++; }   // on it now
            lastHeld = carried.m_41720_(); lastHeldAt = System.nanoTime();
            stabAt = System.nanoTime();
            try {
                CompoundTag t = new CompoundTag();
                t.m_128379_("one", true);
                s.sendAction("place", t);
                com.handsonextras.HO.debug("[HOD-STICK] stabbed " + ForgeRegistries.ITEMS.getKey(carried.m_41720_()) + " onto the stick");
            } catch (Throwable ex) { com.handsonextras.HO.oops(ex); com.handsonextras.HO.warn("[HOD-STICK] stab failed: " + ex); }
        }
    }

    // ---------------------------------------------------------------- helpers
    /** An item drawn along a line, its sprite's bottom-left to top-right (how sticks and tools are drawn). */
    private static void drawAlong(GuiGraphics g, ItemStack it, float x0, float y0, float x1, float y1, float z) {
        float vx = x1 - x0, vy = y1 - y0, len = (float) Math.hypot(vx, vy);
        if (len < 2.0F) return;
        float ang = (float) Math.atan2(vy, vx) - (float) Math.atan2(-11.0, 11.0);
        float sc = len / 15.556F;
        PoseStack ps = g.m_280168_();
        ps.m_85836_();
        ps.m_252880_(x0, y0, z);
        ps.m_252781_(new Quaternionf().rotationZ(ang));
        ps.m_85841_(sc, sc, 1.0F);
        ps.m_252880_(-2.5F, -13.5F, 0.0F);
        g.m_280480_(it, 0, 0);
        ps.m_85849_();
    }
    private static float[] rot(float x, float y, float c, float s) { return new float[]{x * c - y * s, x * s + y * c}; }
    private static void sfx(StationView s, String id, float vol, float pitch) {
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.m_262824_(new ResourceLocation("minecraft", id));
            s.playSound(e, null, Math.max(0.03F, vol * 0.55F), pitch * (0.95F + (float) Math.random() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    private static float sm5(float t) { t = Math.max(0.0F, Math.min(1.0F, t)); return t * t * t * (t * (t * 6.0F - 15.0F) + 10.0F); }
    private static float ease(float t) { t = Math.max(0.0F, Math.min(1.0F, t)); return 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t); }

    static boolean active() { return up; }
    /** The made dish is gone: nothing left in the left hand (no stick, no food) as it lowers. */
    private static void emptyHand() { stick = null; foodCount = 0; java.util.Arrays.fill(foods, null); }

    /** Walked away from the board (HandCursor's tick): reset, and coming back counts as fresh. */
    static void leftBoard() { reset(); awayFromBoard = true; }
    private static long frameAt;
    private static boolean leftover, saidLeft;
    private static String readyKey;
    private static java.lang.reflect.Method mDishOf;
    static volatile boolean awayFromBoard;

    /** Left the board: everything back to nothing (no stick in hand, no dish, the carried piece shown again). */
    static void reset() {
        if (hidCarried && st != null) { try { st.setCarriedHidden(false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); } }
        hidCarried = false;
        up = false; stick = null; dish = null; dishFly = -1.0F; flipT = -1.0F; pendingUntil = 0L; wasPending = false;
        popT = 1.0F; downT = 1.0F; foodCount = 0; java.util.Arrays.fill(foods, null); java.util.Arrays.fill(slide, 1.0F);
        java.util.Arrays.fill(stabAtPos, 0.0F); lastHeld = null; stickTipX = Float.NaN; lastHy = Float.NaN; readyKey = null;

    }
    private static float dishX0, dishY0, dishX1, dishY1;

    /** A press: on the dish in your left hand, it goes into the bag (and the press is ours). */
    static boolean click(StationView s) {
        if (dish == null || dishFly >= 0.0F || (flipT >= 0.0F && flipT < 1.0F)) return false;
        float mx = HandCursor.mouseGX, my = HandCursor.mouseGY;
        float vx = dishX1 - dishX0, vy = dishY1 - dishY0, l2 = vx * vx + vy * vy;
        float t = l2 > 0 ? Math.max(0.0F, Math.min(1.0F, ((mx - dishX0) * vx + (my - dishY0) * vy) / l2)) : 0.0F;
        float d = (float) Math.hypot(mx - (dishX0 + vx * t), my - (dishY0 + vy * t));
        if (d > Math.max(24.0F, HandCursor.guiH * 0.07F)) return false;
        try { s.sendAction("take", new CompoundTag()); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        dishFly = 0.0F;
        HandCursor.playPickup(s);
        com.handsonextras.HO.debug("[HOD-STICK] the dish goes in the bag");
        return true;
    }
}
