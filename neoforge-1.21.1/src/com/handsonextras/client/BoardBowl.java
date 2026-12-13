package com.handsonextras.client;

import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The pot's 3D bowl on the cutting board.
 *
 * - While the board is empty and you have a bowl, a bowl waits beside the board (node "bb_wait"), like the one
 *   beside a finished soup. Grab it (hold the mouse on it) and drop it on the board, or just click it.
 * - Once the board's first layer is a bowl, the flat bowl is hidden and the 3D bowl ("bb_bowl") stands in its place;
 *   whatever goes on top drops into the bowl, and anything poured (milk, ...) fills it ("bb_fill") as it pours.
 *
 * Runs once a frame from BoardBehavior.frame(), in place of its keepOnPile() call (which it still makes first).
 */
public final class BoardBowl {
    private BoardBowl() {}

    private static final float BOWL_SCALE = 0.85F;
    // The board's layers sit at (6.5, 1.01, 8) in "work"; moveTo() is measured from a node's own scene position,
    // so every node of ours is placed at [0, 0, 0] in the scene file and moved to these numbers.
    private static final float BASE_X = 6.5F, TOP = 1.01F, BASE_Z = 8.0F;     // on the board: about as wide as a layer (9 px)
    private static final float WAIT_SCALE = 0.8F;     // waiting beside the board (the pot's resting bowl)
    private static final float HELD_SCALE = 0.65F;
    // the pot's resting bowl sits at its REST from the pot's bag; the same from the board's bag
    private static final Vector3f WAIT = new Vector3f(5.0F, 4.0F, 10.0F);
    private static final float WAIT_Y = 4.0F;
    private static final float CARRY_Y = 5.0F;
    private static final float PIECE_SCALE = 0.3F;
    private static final float FILL_PER_LIQUID = 0.7F;

    private static Method mKeep;
    private static Field fLayers, fItem, fRestX, fRestY, fRestZ;
    private static boolean failed;

    /** Replaces "keepOnPile(st)" in BoardBehavior.frame(). */
    public static void pile(Object board, StationView st) {
        try {
            if (mKeep == null) {
                Class<?> c = board.getClass();
                mKeep = c.getDeclaredMethod("keepOnPile", StationView.class); mKeep.setAccessible(true);
                fLayers = c.getDeclaredField("shownLayers"); fLayers.setAccessible(true);
                fItem = c.getDeclaredField("shownItem"); fItem.setAccessible(true);
                fRestX = c.getDeclaredField("restX"); fRestX.setAccessible(true);
                fRestY = c.getDeclaredField("restY"); fRestY.setAccessible(true);
                fRestZ = c.getDeclaredField("restZ"); fRestZ.setAccessible(true);
            }
            mKeep.invoke(board, st);
            // a stack of fish on the board: just the one is shown (Hands-On's pile would show a second)
            Object si = fItem.get(board);
            if (si instanceof ItemStack is && com.handsonextras.station.OneOnBoard.isFish(is)) st.node("pile").ifPresent(n -> n.setVisible(false));
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!failed) { failed = true; com.handsonextras.HO.warn("[HOD-BOARDBOWL] hook: " + t); }
            return;
        }
        if (!com.handsonextras.HO.onScreen(st)) { BoardSlice.offScreen(st); return; }     // a board nearby, not the one you're at (its cut line hidden: it's only a guide while you're there)
        try {
            frame(board, st);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!loggedFrame) { loggedFrame = true; com.handsonextras.HO.debug("[HOD-BOARDBOWL] frame: " + t); t.printStackTrace(); }
        }
    }
    private static boolean loggedFrame;
    private static String lastTrace; private static int traces;
    private static final java.util.Set<net.minecraft.world.item.Item> seenItems = new java.util.HashSet<>();
    private static final java.util.Set<net.minecraft.world.item.Item> seenBlocks = new java.util.HashSet<>();
    private static long blockSince; private static net.minecraft.world.item.Item blockItem;
    /** (diagnostic, once per block) a block on the board: is Hands-On's own block spot showing it, and if not, who hid it */
    private static void seeBlock(StationView st, ItemStack s) {
        if (s == null || s.isEmpty() || !(s.getItem() instanceof net.minecraft.world.item.BlockItem)) { blockItem = null; return; }
        if (s.getItem() != blockItem) { blockItem = s.getItem(); blockSince = System.nanoTime(); return; }
        if (System.nanoTime() - blockSince < 500_000_000L || seenBlocks.size() > 50 || !seenBlocks.add(blockItem)) return;   // (settled for half a second)
        try {
            boolean vis = st.node("item_block").map(n -> n.isVisible()).orElse(false);
            String who = "";
            try { if (BoardSandwich.isOn()) who += " sandwich"; } catch (Throwable ignored) { }
            try { if (BoardStick.active()) who += " stick"; } catch (Throwable ignored) { }
            try { if (BoardSlice.active()) who += " fish"; } catch (Throwable ignored) { }
            try { if (BoardKelp.active()) who += " kelp"; } catch (Throwable ignored) { }
            boolean itemVis = st.node("item").map(n -> n.isVisible()).orElse(false);
            who += " (item spot " + (itemVis ? "showing" : "hidden") + ")";
            com.handsonextras.HO.warn("[HOD-BLOCK] board block " + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(blockItem) + ": Hands-On's block spot "
                    + (vis ? "showing it" : "HIDDEN" + (who.isEmpty() ? " (not by our sandwich/stick)" : " by our" + who)));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static java.lang.reflect.Method mIcon, mIconW, mIconH, mIconSprite;
    /** (diagnostic, once per item) can the board draw this item, and from which picture */
    private static void seeItem(ItemStack s) {
        if (s == null || s.isEmpty() || seenItems.size() > 200 || !seenItems.add(s.getItem())) return;
        String id = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()));
        try {
            if (mIcon == null) {
                Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
                Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
                mIcon = iv.getDeclaredMethod("icon", ItemStack.class); mIcon.setAccessible(true);
                mIconW = ic.getDeclaredMethod("width"); mIconW.setAccessible(true);
                mIconH = ic.getDeclaredMethod("height"); mIconH.setAccessible(true);
                mIconSprite = ic.getDeclaredMethod("sprite"); mIconSprite.setAccessible(true);
            }
            Object icon = ((java.util.Optional<?>) mIcon.invoke(null, s)).orElse(null);
            if (icon == null) com.handsonextras.HO.debug("board item " + id + ": no picture (block item: " + (s.getItem() instanceof net.minecraft.world.item.BlockItem) + ")");
            else com.handsonextras.HO.debug("board item " + id + ": picture " + mIconSprite.invoke(icon) + " " + mIconW.invoke(icon) + "x" + mIconH.invoke(icon));
        } catch (Throwable t) { com.handsonextras.HO.debug("board item " + id + ": check failed " + t); }
    }
    /** Bottled things (sauces, mayo...) on the board now, how many of them you've already poured, and whether a made dish is showing. */
    static volatile int liquidsOnBoard, pouredLiquids;
    static int bottlesOnBoard, pouredBottles;
    static boolean dishShowing;
    private static java.lang.reflect.Field fMotion;
    /** (diagnostic) what the board holds and what motion it's playing, each time it changes */
    private static void traceBoard(Object board, ItemStack[] layers, int count, ItemStack item) {
        if (traces > 300) return;
        try {
            if (fMotion == null) { fMotion = board.getClass().getDeclaredField("handMotion"); fMotion.setAccessible(true); }
            Object mo = fMotion.get(board);
            StringBuilder b = new StringBuilder("layers=").append(count).append('[');
            for (int i = 0; i < count; i++) b.append(i > 0 ? "," : "").append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(layers[i].getItem()));
            b.append("] item=").append(item == null || item.isEmpty() ? "-" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem())));
            b.append(" motion=").append(mo == null ? "-" : mo.getClass().getSimpleName());
            b.append(" stick=").append(BoardStick.active()).append(" bowlUp=").append(bowlUp);
            String t = b.toString();
            if (!t.equals(lastTrace)) { lastTrace = t; traces++; com.handsonextras.HO.warn("board: " + t); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    // ---------------------------------------------------------------- state
    private static long lastNanos;
    private static boolean wasHeld, waitShown, wasDown, grabbing;
    private static float waitX = WAIT.x, waitY = WAIT.y, waitZ = WAIT.z, waitScale = WAIT_SCALE;
    private static float placedCooldown;
    private static float fillShown, pourFrom;
    private static boolean wasPouring;
    private static int fillColor = 0xFFFFFF;
    private static boolean bowlUp, finished, dishReady, inBowlNow;
    private static String readyKey;
    private static final Item[] lastLayers = new Item[9];
    private static ItemStack shownDish;
    private static Item lastCarried;

    /** The board makes the dish in the same moment the last thing goes on, so this side never sees that last thing
     *  in the bowl. Take it from the recipe instead: whatever food the dish's recipe has that isn't in the bowl yet. */
    private static void fillFromRecipe(ItemStack dish) {
        try {
            if (dish == null || dish.isEmpty()) return;
            Class<?> ar = Class.forName("com.pockyl.handson_delight.assembly.AssemblyRecipes");
            if (mAll == null) {
                mAll = ar.getMethod("all");
                for (Method m : ar.getMethods()) if (m.getName().equals("assign") && m.getParameterCount() == 3) mAssign = m;
            }
            for (Object a : (List<?>) mAll.invoke(null)) {
                ItemStack res = (ItemStack) a.getClass().getMethod("result").invoke(a);
                if (res == null || res.getItem() != dish.getItem()) continue;
                if (mIngr == null) mIngr = a.getClass().getMethod("ingredients");
                List<?> ings = (List<?>) mIngr.invoke(a);
                boolean[] used = new boolean[9];
                List<Item> missing = new ArrayList<>();
                for (Object ing : ings) {
                    if (mItems == null) mItems = ing.getClass().getMethod("getItems");
                    ItemStack[] opts = (ItemStack[]) mItems.invoke(ing);
                    if (opts.length == 0) continue;
                    boolean skip = false;
                    for (ItemStack o : opts) if (isBowl(o) || com.handsonextras.HO.isPoured(o) || com.handsonextras.Bottles.bucketed(o)) skip = true;
                    if (skip) continue;
                    boolean have = false;
                    for (int i = 1; i < 9 && !have; i++) {
                        if (used[i] || absorbed[i] == null) continue;
                        for (ItemStack o : opts) if (o.getItem() == absorbed[i]) { used[i] = true; have = true; break; }
                    }
                    if (!have) {                         // the one you were carrying if it fits, else the recipe's first
                        Item pick = opts[0].getItem();
                        for (ItemStack o : opts) if (o.getItem() == lastCarried) { pick = lastCarried; break; }
                        missing.add(pick);
                    }
                }
                for (Item m : missing) {
                    for (int i = 1; i < 9; i++) if (absorbed[i] == null) { absorbed[i] = m; break; }
                    com.handsonextras.HO.debug("[HOD-BOARDBOWL] last thing in (from the recipe): " + BuiltInRegistries.ITEM.getKey(m));
                }
                return;
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("fillFromRecipe")) com.handsonextras.HO.warn("[HOD-BOARDBOWL] last thing from the recipe: " + t); }
    }
    private static Method mDishOf, mAll, mAssign, mIngr, mItems;
    private static boolean liquidRecipe;                  // the dish being made takes something poured (milk, broth, ...)

    /** Does any recipe that what's in the bowl could still become take a liquid (something poured, a bucket)? */
    private static boolean recipeWantsLiquid(ItemStack[] layers, int count) {
        try {
            for (int i = 0; i < count; i++) if (com.handsonextras.HO.isPoured(layers[i])) return true;
            Class<?> ar = Class.forName("com.pockyl.handson_delight.assembly.AssemblyRecipes");
            if (mAll == null) {
                mAll = ar.getMethod("all");
                for (Method m : ar.getMethods()) if (m.getName().equals("assign") && m.getParameterCount() == 3) mAssign = m;
            }
            List<ItemStack> l = new ArrayList<>();
            for (int i = 0; i < count; i++) l.add(layers[i]);
            for (Object a : (List<?>) mAll.invoke(null)) {
                if (mAssign.invoke(null, a, l, false) == null) continue;      // can't become this one
                if (mIngr == null) mIngr = a.getClass().getMethod("ingredients");
                for (Object ing : (List<?>) mIngr.invoke(a)) {
                    if (mItems == null) mItems = ing.getClass().getMethod("getItems");
                    for (ItemStack st : (ItemStack[]) mItems.invoke(ing))
                        if (com.handsonextras.HO.isPoured(st) || com.handsonextras.Bottles.bucketed(st)) return true;
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("liquidRecipe")) com.handsonextras.HO.warn("[HOD-BOARDBOWL] recipe liquid check: " + t); }
        return false;
    }
    private static NodeView bowlNode, waitNode;
    private static float cx = Float.NaN, cy, cz;                 // where the bowl stands (scene pixels, board top)
    private static final int BITS = 12;
    private static final Item[] absorbed = new Item[9];          // laid items already gone into the bowl, by layer
    private static final Vector3f[] absorbedFrom = new Vector3f[9];
    private static final Item[] bitShows = new Item[BITS];
    private static Object boardNow;
    private static float[] restXs, restYs, restZs;

    private static void frame(Object board, StationView st) throws Exception {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0.016F : Math.min(0.1F, (now - lastNanos) / 1.0e9F);
        lastNanos = now;
        if (placedCooldown > 0) placedCooldown -= dt;

        boardNow = board;
        ItemStack[] layers = (ItemStack[]) fLayers.get(board);
        ItemStack item = (ItemStack) fItem.get(board);
        int count = 0;
        if (layers != null) for (ItemStack s : layers) { if (s != null && !s.isEmpty()) count++; else break; }
        boolean empty = count == 0 && (item == null || item.isEmpty());

        boolean inBowl = count > 0 && isBowl(layers[0]);
        {   int b = 0; for (int i = 0; i < count; i++) if (layers[i] != null && com.handsonextras.Bottles.bottled(layers[i])) b++;
            if (count == 0 || b < pouredBottles) pouredBottles = Math.min(pouredBottles, b);   // (a new dish, or a bottle taken back off: not poured)
            boolean on3d = com.handsonextras.Config.handsOnPour(), b3d = com.handsonextras.Config.threeDBuckets(), r3d = com.handsonextras.Config.threeDBread();
            if (st.isInUse() && (on3d != modeSent || b3d != modeSentB || r3d != modeSentR || st != modeSentTo || System.nanoTime() - modeSentAt > 5_000_000_000L)) {   // (only once you're using the board: before that the action is dropped; again every 5 s)   // (on a change, or a new board; at most once a second)                // the board learns whether you pour bottles yourself (3D bottles)
                modeSentTo = st; modeSent = on3d; modeSentB = b3d; modeSentR = r3d; modeSentAt = System.nanoTime();
                try { net.minecraft.nbt.CompoundTag mt = new net.minecraft.nbt.CompoundTag(); mt.putBoolean("on", on3d); mt.putBoolean("nobuckets", !b3d); mt.putBoolean("nobread", !r3d); st.sendAction("hox_3d", mt); } catch (Throwable t3) { com.handsonextras.HO.warn("[HOD-BOTTLE] couldn't tell the board about 3D bottles: " + t3); }
            }
            bottlesOnBoard = b; dishShowing = item != null && !item.isEmpty();
            int lq = 0; for (int i = 0; i < count; i++) if (layers[i] != null && (com.handsonextras.Bottles.bottled(layers[i]) || com.handsonextras.Bottles.bucketed(layers[i]))) lq++;
            if (count == 0 || lq < pouredLiquids) pouredLiquids = Math.min(pouredLiquids, lq);
            liquidsOnBoard = lq; }
        if (com.handsonextras.HO.isDebug()) traceBoard(board, layers, count, item);
        seeItem(item);
        seeBlock(st, item);
        if (layers != null) for (int i = 0; i < count; i++) seeItem(layers[i]);
        shownDish = item;
        try { BoardSandwich.frame(st, layers, count, item); } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("sandwich")) com.handsonextras.HO.warn("[HOD-SANDWICH] " + t); }
        try { BoardSlice.frame(board, st); } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("slice")) com.handsonextras.HO.warn("[HOD-SLICE] " + t); }
        try { BoardStick.frame(st, layers, count, item); } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("stick")) com.handsonextras.HO.warn("[HOD-STICK] " + t); }
        bowlOnBoard(st, layers, count, inBowl, empty, dt);
        bottlesOnBoard(board, st, layers, count, inBowl, empty, dt);
        waitingBowl(st, !bowlUp && !rowUp, dt);
    }

    static boolean isBowl(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        try {
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            return k != null && "bowl".equals(k.getPath());
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** The inside of the bowl model rises from the middle (z 6.5) to the rim (z 10 at 5 px out). */
    /** The bowl model's inside radius at height z (its own pixels, measured off bowl.json). */
    private static float innerR(float z) {
        final float[] zs = {6.5F, 7.0F, 7.5F, 8.0F, 8.5F, 9.0F, 9.5F, 10.5F};
        final float[] rs = {2.0F, 3.0F, 3.5F, 4.0F, 4.5F, 4.75F, 5.0F, 5.0F};
        if (z <= zs[0]) return rs[0];
        for (int i = 1; i < zs.length; i++) if (z <= zs[i]) return rs[i - 1] + (rs[i] - rs[i - 1]) * (z - zs[i - 1]) / (zs[i] - zs[i - 1]);
        return rs[rs.length - 1];
    }
    private static float floor(float r) { return 6.5F + 0.62F * r; }

    // ---------------------------------------------------------------- the bowl on the board
    private static void bowlOnBoard(StationView st, ItemStack[] layers, int count, boolean inBowl, boolean empty, float dt) {
        Optional<NodeView> ob = st.node("bb_bowl"), of = st.node("bb_fill");
        if (ob.isEmpty()) return;
        NodeView bowl = ob.get();
        if (bowl != bowlNode) {                          // a new scene (the board was opened again)
            bowlNode = bowl; reset(st);
            bowl.setVisual(BowlLook.bowl(null));
            of.ifPresent(n -> n.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/fill_round"))
                    .withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)).asTranslucent()));
        }
        if (!inBowl) {
            // the dish is made (the milk went in last, say): it stays in the bowl until you take it
            if (bowlUp && !empty) {
                if (!finished) {                          // just made: the last things laid in count too (they may not
                    for (int i = 1; i < 9; i++)          // have landed before the dish was made)
                        if (absorbed[i] == null && lastLayers[i] != null) absorbed[i] = lastLayers[i];
                    fillFromRecipe(shownDish);           // and what went in with the very click that made it
                }
                finished = true;
            }
            if ((!bowlUp || empty) && !dishDelivering) { if (bowlUp) reset(st); dishHeld = false; return; }
        } else { finished = false; }                     // (a dish you picked up stays in your hand while it's being made)
        inBowlNow = inBowl;
        if (inBowl) {                                    // what you're carrying (the last thing you put in is the last carried)
            try {
                ItemStack carried = Minecraft.getInstance().player.inventoryMenu.getCarried();
                if (carried != null && !carried.isEmpty() && !isBowl(carried)) lastCarried = carried.getItem();
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        if (inBowl) for (int i = 0; i < 9; i++)          // what's in it now (food, not what's poured)
            lastLayers[i] = i > 0 && i < count && !com.handsonextras.HO.isPoured(layers[i]) ? layers[i].getItem() : null;
        if (inBowl) {                                    // is what's in it a whole dish already? (then you can pick it up)
            StringBuilder rk = new StringBuilder();
            for (int i = 0; i < count; i++) rk.append(BuiltInRegistries.ITEM.getKey(layers[i].getItem())).append('x').append(layers[i].getCount()).append(';');
            String r = rk.toString();
            if (!r.equals(readyKey)) {
                readyKey = r;
                dishReady = false;
                try {
                    if (mDishOf == null) {
                        Class<?> c = Class.forName("com.pockyl.handson_delight.assembly.Assembling");
                        mDishOf = c.getMethod("dishOf", List.class, net.minecraft.world.level.Level.class, ResourceLocation.class);
                    }
                    List<ItemStack> l = new ArrayList<>();
                    for (int i = 0; i < count; i++) l.add(layers[i]);
                    Object o = mDishOf.invoke(null, l, Minecraft.getInstance().level, null);
                    dishReady = o instanceof Optional<?> op && op.isPresent();
                } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("dishOf")) com.handsonextras.HO.warn("[HOD-BOARDBOWL] dish check: " + t); }
                if (dishReady) com.handsonextras.HO.debug("[HOD-BOARDBOWL] the bowl holds a whole dish: you can pick it up");
                boolean was = liquidRecipe;
                liquidRecipe = recipeWantsLiquid(layers, count);
                if (liquidRecipe != was) com.handsonextras.HO.debug("[HOD-BOARDBOWL] the dish " + (liquidRecipe ? "takes" : "has no") + " liquid: " + (liquidRecipe ? "no food filling" : "a full bowl of food"));
            }
        } else { readyKey = null; dishReady = false; }
        if (!inBowl && !finished) liquidRecipe = false;

        if (inBowl) {                                    // the bowl stands exactly where the board drew the bowl
            Optional<Vector3f> at = st.node("layer_0").flatMap(n -> localOf(st, n));
            if (at.isPresent()) { cx = at.get().x; cy = at.get().y; cz = at.get().z; }
            else { cx = BASE_X; cy = TOP; cz = BASE_Z; }
        }
        if (Float.isNaN(cx)) return;
        float by = cy + 2.5F * BOWL_SCALE;
        if (!bowlUp) {                                   // just put down: a little pop
            bowlUp = true;
            bowl.moveTo(cx, by, cz, 0.0F);
            bowl.scaleTo(BOWL_SCALE * 0.7F, 0.0F);
            bowl.scaleTo(BOWL_SCALE, 0.18F);
            bowl.setVisible(true);
            curX = cx; curY = by; curZ = cz; curS = 1.0F;
        }
        dishOnTop(st, dishHeld || dishDelivering);       // (carried: over everything, like the bag; on the board: in it)
        moveDish(st, bowl, cx, by, cz, dt);              // on the board, in your hand, or going into the bag
        if (!dishDelivering && !dishHeld && Math.abs(curX - cx) < 0.05F && Math.abs(curY - by) < 0.05F && Math.abs(curZ - cz) < 0.05F)
            bowl.moveTo(cx, by, cz, 0.06F);
        else { bowl.moveTo(curX, curY, curZ, 0.0F); bowl.scaleTo(BOWL_SCALE * curS, 0.0F); }
        if (dishDelivering && curS <= 0.02F) {           // in the bag: done
            dishDelivering = false; dishHeld = false;
            reset(st);
            return;
        }
        // (everything below goes where the bowl is now)
        final float baseY = by;
        by = curY; float bcx = curX, bcz = curZ;

        // the board's own look of everything is hidden: the bowl shows it instead
        for (int i = 0; i < 9; i++) {
            final int li = i;
            st.node("layer_" + i).ifPresent(n -> {
                if (finished || li == 0 || li >= count) { n.setVisible(false); return; }
                if (com.handsonextras.HO.isPoured(layers[li])) { if (!n.isMoving()) n.setVisible(false); return; }
                Item it = layers[li].getItem();
                if (absorbed[li] != it) {
                    if (n.isMoving()) return;            // let it land first
                    absorbed[li] = it;
                    absorbedFrom[li] = localOf(st, n).orElse(null);
                }
                n.setVisible(false);
            });
        }
        if (inBowl) for (int i = Math.max(1, count); i < 9; i++) absorbed[i] = null;   // taken back off
        if (finished) { st.node("item").ifPresent(n -> n.setVisible(false)); st.node("pile").ifPresent(n -> n.setVisible(false)); }

        // what's poured fills it; it never drains while the dish is on the board
        int liquids = 0; ItemStack lastLiquid = null;
        if (inBowl) for (int i = 1; i < count; i++) if (com.handsonextras.HO.isPoured(layers[i])) { liquids++; lastLiquid = layers[i]; }
        boolean nowPouring = HandCursor.pouringAt(st);
        if (nowPouring && !wasPouring) pourFrom = fillShown;
        wasPouring = nowPouring;
        if (nowPouring) {
            fillColor = HandCursor.pourColor & 0xFFFFFF;
            fillShown = Math.max(fillShown, Math.min(1.0F, pourFrom + HandCursor.pourShare * FILL_PER_LIQUID));
        } else {
            float target = Math.min(1.0F, liquids * FILL_PER_LIQUID);
            if (lastLiquid != null) {
                try { int c = HandCursor.liquidColor(lastLiquid) & 0xFFFFFF; if (c != 0) fillColor = c; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
            if (fillShown < target) fillShown = Math.min(target, fillShown + dt * 0.45F);   // buckets: it rises by itself
            else if (inBowl && fillShown > target) fillShown = Math.max(target, fillShown - dt * 1.6F); // taken back out: it goes down
        }
        float f = fillShown;
        StringBuilder key = new StringBuilder();
        for (int i = 1; i < 9; i++) if (absorbed[i] != null) key.append(i).append(':').append(absorbed[i]).append(';');
        // food in it: the bowl is full of it (a still, mottled bed in the food's colours), the pieces lying on top
        Optional<NodeView> obed = st.node("bb_bed");
        if (obed.isPresent()) {
            NodeView bed = obed.get();
            float liquidTop = f > 0.01F ? 7.3F + 2.65F * f : 0.0F;
            if (key.length() > 0 && liquidTop < BED_Z && !liquidRecipe) {      // (a liquid bowl: the liquid's on top, no bed showing through it)
                if (!bedLooked) {
                    bed.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/food_bed"))
                            .withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)));
                    bedLooked = true;
                }
                if (!key.toString().equals(bedKey)) { bedKey = key.toString(); bedColor = mixColour(); }
                float kb = (innerR(BED_Z) - 0.15F) / 5.0F;
                bed.setVisible(true);
                bed.setTint(0xFF000000 | bedColor);
                // the food shifts when the bowl moves (the other way, then springs back) and jiggles, settling
                float bdt = Math.min(0.05F, Math.max(0.001F, (System.nanoTime() - bedNs) / 1.0e9F)); bedNs = System.nanoTime();
                bedVX += (-bedOX * 90.0F - bedVX * 9.0F - dAX * 0.004F) * bdt; bedVZ += (-bedOZ * 90.0F - bedVZ * 9.0F - dAZ * 0.004F) * bdt;
                bedOX += bedVX * bdt; bedOZ += bedVZ * bdt;
                float lim = 0.55F * BOWL_SCALE * curS;
                bedOX = Math.max(-lim, Math.min(lim, bedOX)); bedOZ = Math.max(-lim, Math.min(lim, bedOZ));
                float jig = (float) Math.hypot(bedVX, bedVZ);
                float squash = 1.0F + Math.min(0.05F, jig * 0.02F) * (float) Math.sin(System.nanoTime() / 1.0e9F * 22.0F);
                bed.moveTo(bcx + bedOX, by + (BED_Z - 8.0F) * BOWL_SCALE * curS - 2.1F * kb * BOWL_SCALE * curS, bcz + bedOZ, 0.0F);
                bed.scaleTo(BOWL_SCALE * kb * curS * squash, 0.0F);
                bed.rotateTo(tiltX - bedOZ * 6.0F, tiltZ + bedOX * 6.0F, 0.0F, 0.0F);   // tips with the bowl, and leans as it shifts
            } else bed.setVisible(false);
        }
        float soupZ = 7.3F + 2.65F * f;                                       // full: a little under the rim (its top is 10.5: never through it)
        float k = (innerR(soupZ) - 0.15F) / 5.0F;                             // out to the wall, just inside it (no poking through)
        float soupY = by + (soupZ - 8.0F) * BOWL_SCALE * curS;
        if (of.isPresent()) {
            NodeView fill = of.get();
            if (f > 0.01F) {
                fill.setVisible(true);
                fill.setTint(0xFF000000 | fillColor);
                fill.moveTo(bcx, soupY - 2.1F * k * BOWL_SCALE * curS, bcz, 0.0F);
                fill.scaleTo(BOWL_SCALE * k * curS, 0.0F);
            } else fill.setVisible(false);
        }

        // whatever food went in: lots of little pieces of it (cut up the way the pot cuts it), floating and drifting
        // on what's poured, piled on the bottom before that, sliding when you move the bowl
        spoon(st, key.length() > 0 && (finished || dishReady) && f > 0.01F, bcx, by, bcz, dt);   // (a spoon only for something to spoon)
        if (key.length() > 0) {
            cerealBits(st, key.toString(), bcx, by, bcz, f, soupZ, dt);
            return;
        }
        if (cerealShown != null) {                       // everything taken back out: the pieces go too
            cerealShown = null;
            for (int i = 0; i < CEREAL_N; i++) st.node("bb_bit_" + i).ifPresent(n -> n.setVisible(false));
        }
        cerealShown = null;
        // the laid food, as pieces in the bowl (two of each), floating once there's something poured in
        int b = 0;
        for (int i = 1; i < 9 && b < BITS; i++) {
            Item it = absorbed[i];
            if (it == null) continue;
            for (int c = 0; c < 2 && b < BITS; c++, b++) {
                Optional<NodeView> on = st.node("bb_bit_" + b);
                if (on.isEmpty()) continue;
                NodeView n = on.get();
                float a = b * 2.39996F + 0.6F;
                float r = b == 0 ? 0.8F : Math.min(3.6F, 1.4F + 0.55F * (b % 4));
                float z = floor(r) + 0.45F + 0.08F * (b % 3);
                if (f > 0.01F) z = Math.max(z, soupZ + 0.18F + 0.06F * (b % 3));
                float tx = bcx + (float) Math.cos(a) * r * BOWL_SCALE, tz = bcz + (float) Math.sin(a) * r * BOWL_SCALE;
                float ty = by + (z - 8.0F) * BOWL_SCALE;
                float bob = f > 0.01F ? (float) Math.sin(System.nanoTime() / 4.0e8 + b) * 0.04F : 0.0F;
                if (bitShows[b] != it) {
                    bitShows[b] = it;
                    n.setVisual(com.pockyl.diegesis.api.scene.Visual.ofItem(it).withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)));
                    Vector3f from = absorbedFrom[i] != null ? absorbedFrom[i] : new Vector3f(tx, ty + 2.0F, tz);
                    n.moveTo(from.x, from.y + 0.3F, from.z, 0.0F);
                    n.rotateTo(0.0F, (b * 71.0F) % 360.0F, (c == 0 ? 8.0F : -10.0F), 0.0F);
                    n.scaleTo(PIECE_SCALE, 0.0F);
                    n.setVisible(true);
                    n.moveTo(tx, ty, tz, 0.28F);
                } else if (dishHeld || dishDelivering) n.moveTo(tx, ty + bob, tz, 0.0F);
                else if (!n.isMoving()) n.moveTo(tx, ty + bob, tz, 0.12F);
            }
        }
        for (; b < BITS; b++) {
            final int bi = b;
            if (bitShows[b] != null) { bitShows[b] = null; st.node("bb_bit_" + b).ifPresent(n -> n.setVisible(false)); }
        }
    }

    // ---------------------------------------------------------------- the finished dish: carry it to the bag
    // Like the soup bowl from the pot: hold the mouse on the bowl and it comes up into your hand, follows it, tips a
    // little the way you move, and what's in it slides about; let go over the bag and it goes in (the board gives you
    // the dish then); let go anywhere else and it settles back on the board.
    static volatile boolean dishHeld;
    private static boolean dishDelivering;
    private static float curX, curY, curZ, curS = 1.0F, dVX, dVZ, dAX, dAZ, lastCX = Float.NaN, lastCZ, tiltX, tiltZ;
    private static float delFromX, delFromY, delFromZ, delToX, delToY, delToZ, delT;
    private static final float DISH_LIFT = 4.5F;
    private static final float GRIP_PX = 5.0F;          // the soup bowl's grip: the rim, 5 bowl pixels out from the middle
    private static float gripUX, gripUZ;
    private static float overBagT, grabX, grabY;
    private static volatile boolean dishOverBag;
    /** The carried dish is over the bag (or on its way in): the bag opens for it. */
    static boolean bagWanted() { return (dishHeld && dishOverBag) || dishDelivering; }
    private static long grabAt;

    /** A press on the board: if it's on the finished dish's bowl, it's picked up (and the press is ours). */
    static boolean grabDish(StationView st) {
        try {
            if (!bowlUp || !(finished || dishReady) || dishHeld || dishDelivering || bowlNode == null) return false;
            if (HandCursor.overBag(st)) return false;                  // (the bag's own clicks stay the bag's)
            float[] sc = HandCursor.screenOfScene(st, curX, curY + 1.0F, curZ);
            boolean on = bowlNode.isHovered();
            float d = -1.0F;
            if (!on && sc != null) {
                d = (float) Math.hypot(HandCursor.mouseGX - sc[0], HandCursor.mouseGY - sc[1]);
                on = d <= Math.max(30.0F, HandCursor.guiH * 0.22F);   // anywhere on or near the bowl
            }
            if (sc == null) on = true;                                 // can't tell where it is on screen: the dish is the only thing there
            com.handsonextras.HO.debug("[HOD-BOARDBOWL] press: " + (on ? "picked up" : "not on the bowl") + " (" + (int) d + " px from it)");
            if (!on) return false;
            grabX = HandCursor.mouseGX; grabY = HandCursor.mouseGY; grabAt = System.nanoTime();
            if (!finished) {                                           // a whole dish still on the board as its layers: make it
                st.sendAction("assemble", new CompoundTag());
                com.handsonextras.HO.debug("[HOD-BOARDBOWL] picked up a whole dish: making it");
            }
            dishHeld = true;
            HandCursor.playPickup(st);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static void moveDish(StationView st, NodeView bowl, float cx, float by, float cz, float dt) {
        float tx = cx, ty = by, tz = cz, ts = 1.0F;
        if (dishDelivering) {
            delT = Math.min(1.0F, delT + dt / 0.38F);
            float e = delT * delT * (3 - 2 * delT);
            curX = delFromX + (delToX - delFromX) * e; curZ = delFromZ + (delToZ - delFromZ) * e;
            curY = delFromY + (delToY - delFromY) * e + (float) Math.sin(delT * Math.PI) * 2.0F;
            curS = Math.max(0.0F, 1.0F - e * e);
            return;
        }
        boolean down = false;
        try {
            long win = Minecraft.getInstance().getWindow().getWindow();
            down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 1) == 1 || org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == 1;   // held (either button)
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        boolean carried = System.nanoTime() - grabAt > 200_000_000L
                && Math.hypot(HandCursor.mouseGX - grabX, HandCursor.mouseGY - grabY) > 25.0F;
        boolean nearBag = false;                                        // the bowl itself can hide the bag from the mouse
        int[] bagAt = HandCursor.bagTarget();
        if (bagAt != null) nearBag = Math.hypot(HandCursor.mouseGX - bagAt[0], HandCursor.mouseGY - bagAt[1]) < HandCursor.guiH * 0.12F;
        boolean overBag = dishHeld && carried && !inBowlNow && (HandCursor.overBag(st) || nearBag);   // (only once it's made)
        overBagT = overBag ? overBagT + dt : 0.0F;
        dishOverBag = overBag;
        if (dishHeld && (!down || overBagT > 0.25F)) {                 // let go, or held over the bag a moment
            dishHeld = false;
            if (overBag) {
                st.sendAction("take", new CompoundTag());              // the dish goes to you
                com.handsonextras.HO.debug("[HOD-BOARDBOWL] dish put in the bag");
                dishDelivering = true; delT = 0.0F;
                delFromX = curX; delFromY = curY; delFromZ = curZ;
                int[] bag = HandCursor.bagTarget();
                Optional<Vector3f> to = Optional.empty();
                try {
                    if (bag != null && HandCursor.guiW > 0) to = st.screenOn(bag[0] / HandCursor.guiW, bag[1] / HandCursor.guiH, by + DISH_LIFT);
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                Vector3f tv = to.orElse(new Vector3f(curX + 6.0F, curY, curZ + 2.0F));
                delToX = tv.x; delToY = tv.y; delToZ = tv.z;
                HandCursor.playPickup(st);
                return;
            }
        }
        if (dishHeld) {
            // held by the rim: the hand's on its right side, so the bowl's middle sits a rim-width to the left
            // the same grip as the soup bowl: the hand at the rim's middle-right, the bowl's middle a rim-radius
            // away from it, towards the screen's left (whichever way the board is turned)
            Optional<Vector3f> c = st.cursorOn(by + DISH_LIFT);
            if (c.isPresent()) {
                float ux = 1.0F, uz = 0.0F;
                try {
                    float gw = HandCursor.guiW, gh = HandCursor.guiH, mx = HandCursor.mouseGX, my = HandCursor.mouseGY;
                    Optional<Vector3f> p0 = st.screenOn(mx / gw, my / gh, by + DISH_LIFT);
                    Optional<Vector3f> p1 = st.screenOn((mx + 20.0F) / gw, my / gh, by + DISH_LIFT);
                    if (p0.isPresent() && p1.isPresent()) {
                        float sx = p1.get().x - p0.get().x, sz = p1.get().z - p0.get().z, l = (float) Math.hypot(sx, sz);
                        if (l > 1.0e-5F) { ux = sx / l; uz = sz / l; }
                    }
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                if (gripUX == 0.0F && gripUZ == 0.0F) { gripUX = ux; gripUZ = uz; }
                gripUX += (ux - gripUX) * 0.2F; gripUZ += (uz - gripUZ) * 0.2F;
                float ul = (float) Math.hypot(gripUX, gripUZ); if (ul < 1.0e-5F) { gripUX = 1.0F; gripUZ = 0.0F; ul = 1.0F; }
                float R = GRIP_PX * BOWL_SCALE * curS;
                tx = c.get().x - gripUX / ul * R; ty = by + DISH_LIFT; tz = c.get().z - gripUZ / ul * R;
            }
        }
        float a = 1.0F - (float) Math.exp(-dt * (dishHeld ? 18.0F : 10.0F));
        float px = curX, pz = curZ;
        curX += (tx - curX) * a; curY += (ty - curY) * a; curZ += (tz - curZ) * a; curS += (ts - curS) * a;
        // how it's moving (for the slosh and the tilt), smoothed
        if (dt > 0.0F) {
            float vx = (curX - px) / dt, vz = (curZ - pz) / dt;
            float sv = Math.min(1.0F, dt * 14.0F);
            float nvx = dVX + (vx - dVX) * sv, nvz = dVZ + (vz - dVZ) * sv;
            dAX = (nvx - dVX) / dt; dAZ = (nvz - dVZ) / dt;
            float am = (float) Math.hypot(dAX, dAZ);
            if (am > 400.0F) { dAX *= 400.0F / am; dAZ *= 400.0F / am; }
            dVX = nvx; dVZ = nvz;
        }
        float wantTX = dishHeld ? Math.max(-12.0F, Math.min(12.0F, dVZ * 0.9F)) : 0.0F;
        float wantTZ = dishHeld ? Math.max(-12.0F, Math.min(12.0F, -dVX * 0.9F)) : 0.0F;
        float ta = Math.min(1.0F, dt * 8.0F);
        tiltX += (wantTX - tiltX) * ta; tiltZ += (wantTZ - tiltZ) * ta;
        bowl.rotateTo(tiltX, tiltZ, 0.0F, 0.0F);         // (the bowl model stands on its z: z only spins it, y tips it left/right)
    }

    // ---------------------------------------------------------------- the spoon in a finished cereal bowl
    // A wooden spoon standing in the bowl: its scoop on the bottom, a little off the middle, and its handle leaning
    // the other way, up past the rim (the whole spoon stays inside the bowl's walls). It rests leaning to the
    // screen's top-left (away from your hand) and swings round when you move the bowl, then springs back.
    private static float spA = Float.NaN, spV, spRest = Float.NaN;
    private static boolean spShown;
    private static final float SPOON_BASE = 1.6F;     // the scoop's distance from the middle (bowl px), opposite the lean:
                                                      // leaning 45 deg, the handle then rests on the rim (radius ~4.9)
    private static int spCal;                         // finding which way a turn of the node turns the spoon
    private static float spB0 = 90.0F, spSgn = -1.0F, spLastYaw;

    private static void spoon(StationView st, boolean show, float bcx, float by, float bcz, float dt) {
        Optional<NodeView> on = st.node("bb_spoon");
        if (on.isEmpty()) return;
        NodeView n = on.get();
        if (!show) {
            if (spShown) { n.setVisible(false); spShown = false; spA = Float.NaN; spV = 0.0F; spRest = Float.NaN; spCal = 0; }
            return;
        }
        // where "top-left on the screen" is, round the bowl
        float rest = Float.isNaN(spRest) ? (float) (Math.PI * 1.25) : spRest;
        try {
            float gw = HandCursor.guiW, gh = HandCursor.guiH;
            float[] c = HandCursor.screenOfScene(st, bcx, by, bcz);
            if (c != null && gw > 0) {
                Optional<Vector3f> p0 = st.screenOn(c[0] / gw, c[1] / gh, by);
                Optional<Vector3f> pl = st.screenOn((c[0] - 20.0F) / gw, (c[1] - 20.0F) / gh, by);
                if (p0.isPresent() && pl.isPresent()) {
                    float dx = pl.get().x - p0.get().x, dz = pl.get().z - p0.get().z;
                    if (Math.hypot(dx, dz) > 1.0e-4) rest = (float) Math.atan2(dz, dx);
                }
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (Float.isNaN(spRest)) spRest = rest;
        else { float d = (float) Math.atan2(Math.sin(rest - spRest), Math.cos(rest - spRest)); spRest += d * Math.min(1.0F, dt * 4.0F); }
        if (Float.isNaN(spA)) { spA = spRest; spV = 0.0F; }
        float sc = BOWL_SCALE * curS;
        if (dt > 0.0F) {
            float R = 4.0F * sc;                                        // where the handle meets the rim
            float push = (dAX * (float) Math.sin(spA) - dAZ * (float) Math.cos(spA)) / Math.max(0.5F, R);   // along the rim, against the move
            float d = (float) Math.atan2(Math.sin(spA - spRest), Math.cos(spA - spRest));
            float acc = push * 0.55F - 7.0F * d - 3.2F * spV;
            float h = Math.min(dt, 0.05F);
            spV = Math.max(-14.0F, Math.min(14.0F, spV + acc * h));
            spA += spV * h;
        }
        float bx = bcx - (float) Math.cos(spA) * SPOON_BASE * sc, bz = bcz - (float) Math.sin(spA) * SPOON_BASE * sc;
        float ry = by + (6.8F - 8.0F) * sc;                               // the scoop on the bottom
        if (!spShown) {
            n.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/spoon"))
                    .withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)));
            n.setVisible(true);
            spShown = true;
            com.handsonextras.HO.debug("[HOD-BOARDBOWL] spoon in the cereal (rests at " + (int) Math.toDegrees(spRest) + " deg)");
        }
        n.moveTo(bx, ry, bz, 0.0F);
        // the yaw that points the lean at spA: measured off the node itself the first frames (turn 0, then 90,
        // see where its +z went), so it can't come out mirrored
        float yaw;
        float lean = -1000.0F;
        try {
            org.joml.Matrix4fc m = n.sceneMatrix();
            Vector3f o = m.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F)), zz = m.transformPosition(new Vector3f(0.0F, 0.0F, 1.0F));
            if (Math.hypot(zz.x - o.x, zz.z - o.z) > 1.0e-6) lean = (float) Math.toDegrees(Math.atan2(zz.z - o.z, zz.x - o.x));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (spCal == 0) { yaw = 0.0F; spCal = 1; }
        else if (spCal == 1) { if (lean > -999.0F) spB0 = lean; yaw = 90.0F; spCal = 2; }
        else if (spCal == 2) {
            if (lean > -999.0F) {
                float d = lean - spB0; d = (float) Math.toDegrees(Math.atan2(Math.sin(Math.toRadians(d)), Math.cos(Math.toRadians(d))));
                spSgn = d >= 0.0F ? 1.0F : -1.0F;
                com.handsonextras.HO.debug("[HOD-BOARDBOWL] spoon turn: +z at " + (int) spB0 + " deg, turns " + (spSgn > 0 ? "with" : "against") + " the yaw (" + (int) d + ")");
            }
            spCal = 3; yaw = spSgn * ((float) Math.toDegrees(spA) - spB0);
        } else yaw = spSgn * ((float) Math.toDegrees(spA) - spB0);
        spLastYaw = yaw;
        n.rotateTo(0.0F, yaw, 0.0F, 0.0F);
        n.scaleTo(sc, 0.0F);
    }

    // ---------------------------------------------------------------- cereal: lots of little pieces
    private static final int CEREAL_N = 64;                // pieces at most (small foods get twice as many)
    private static int nActive = 12;
    private static final float[][] cer = new float[CEREAL_N][5];      // x, z (from the middle, scene px), vx, vz, spin
    private static final float[] cerSize = new float[CEREAL_N];       // each piece's size (1 = a corn flake)
    private static float dryK;                                        // 1: nothing poured (a heaped full bowl), 0: floating
    private static final float[] cerW = new float[CEREAL_N];          // each piece picture's width (model px)
    private static final float[] pieceScale = new float[CEREAL_N];
    private static final float[][] home = new float[CEREAL_N][2];     // where each piece sits in a bowl with no liquid
    private static final boolean[] homeSet = new boolean[CEREAL_N];
    private static float wiggle;
    private static float pieceZ = Float.NaN;                          // where the pieces lie (bowl px), eased
    private static float bedOX, bedOZ, bedVX, bedVZ;
    private static long bedNs = System.nanoTime();
    private static final float BED_Z = 9.0F;                          // the top of the food filling the bowl
    private static boolean bedLooked;
    private static String bedKey;
    private static int bedColor = 0xC8A070;

    /** The colours of everything in the bowl, mixed (each food's main colours, as in its picture). */
    private static int mixColour() {
        long r = 0, g = 0, b = 0; int n = 0;
        for (int i = 1; i < 9; i++) {
            if (absorbed[i] == null) continue;
            for (int c : palette(new ItemStack(absorbed[i]))) { r += (c >> 16) & 0xFF; g += (c >> 8) & 0xFF; b += c & 0xFF; n++; }
        }
        if (n == 0) return 0xC8A070;
        return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    /** How big a food's pieces are, as it would be for real: bacon, eggs, meat, fish are big pieces; most vegetables
     *  a bit bigger than a flake; rice, beans, berries, herbs small. */
    private static float sizeOf(Item it) {
        String n = "";
        try { ResourceLocation k = BuiltInRegistries.ITEM.getKey(it); n = k == null ? "" : k.getPath(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        String[] big = {"bacon", "egg", "steak", "beef", "pork", "chicken", "mutton", "lamb", "ham", "sausage", "meat", "fish",
                "salmon", "cod", "tuna", "shrimp", "prawn", "crab", "squid", "tofu", "patty", "cutlet", "nugget", "dumpling",
                "bread", "toast", "bun", "cheese", "omelet", "pancake", "waffle", "fillet", "rib", "wing", "drumstick",
                "trout", "bass", "carp", "tilapia", "perch", "herring", "sardine", "mackerel", "pike", "haddock",
                "halibut", "anchovy", "lobster", "octopus", "clam", "scallop", "mussel", "oyster", "turkey", "duck", "venison", "rabbit"};
        String[] small = {"rice", "bean", "pea", "corn", "berr", "seed", "grain", "herb", "leaf", "basil", "mint", "parsley",
                "cilantro", "chive", "flake", "puff", "oat", "nut", "raisin", "sesame", "sprout", "crumb", "powder", "sugar", "salt"};
        for (String w : big) if (n.contains(w)) return 1.9F;
        for (String w : small) if (n.contains(w)) return 0.9F;
        return 1.2F;
    }
    private static String cerealShown;
    private static final long CT0 = System.nanoTime();

    /** 1: corn flakes, 2: puffed rice (by the item's name), 0: neither. */
    private static final java.util.Set<String> said = new java.util.HashSet<>();
    private static int cerealKind(Item it) {
        if (it == null) return 0;
        try {
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(it);
            String n = k == null ? "" : k.getPath();
            if (n.contains("flake")) return 1;
            if (n.contains("puff") || n.contains("rice_crisp") || n.contains("crispy_rice") || n.contains("crisped_rice")
                    || (n.contains("rice") && (n.contains("pop") || n.contains("crisp") || n.contains("krisp") || n.contains("cereal")))) return 2;
            if (n.contains("cereal")) return 1;
            if (said.add(n)) com.handsonextras.HO.debug("[HOD-BOARDBOWL] in the bowl: " + k + " (not cereal)");
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return 0;
    }

    private static final java.util.Set<String> CHUNK_SHAPES = java.util.Set.of("chunk", "coin", "drop", "leaf", "nugget", "shred", "fillet");
    private static final java.util.Map<Item, List<com.pockyl.diegesis.api.scene.Visual>> looksOf = new java.util.HashMap<>();
    private static final Map<Object, Float> lookWidth = new IdentityHashMap<>();   // each piece picture's width (model px)
    private static com.pockyl.diegesis.api.scene.Visual piece(String model, Vector3f anchor, int tint) {
        com.pockyl.diegesis.api.scene.Visual v = com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bowl/" + model)).withAnchor(anchor);
        if (tint != 0) v = v.withTint(0xFF000000 | tint);
        float w = model.endsWith("_l") ? 13.0F : model.endsWith("_m") ? (model.contains("flake") || model.contains("puff") ? 9.0F : 10.8F) : (model.contains("flake") || model.contains("puff") ? 7.0F : 8.6F);
        lookWidth.put(v, w);
        return v;
    }
    private static Method mCut, mColour;

    /** The pieces one food item turns into in the bowl: the pot's own cut of it (shape, size, colour), or for corn
     *  flakes / puffed rice their own flakes and puffs. */
    private static List<com.pockyl.diegesis.api.scene.Visual> looks(Item it) {
        List<com.pockyl.diegesis.api.scene.Visual> have = looksOf.get(it);
        if (have != null) return have;
        List<com.pockyl.diegesis.api.scene.Visual> out = new ArrayList<>();
        Vector3f anchor = new Vector3f(8.0F, 8.0F, 8.0F);
        List<com.pockyl.diegesis.api.client.Floater> fl = new ArrayList<>();
        int ck = cerealKind(it);
        String how;
        if (ck != 0) {
            String kind = ck == 1 ? "flake" : "puff";
            for (String sz : new String[]{"m", "s", "s"})
                out.add(piece("chunk_" + kind + "_" + sz, anchor, 0));
            how = kind;
        } else if ("fillet".equals(shapeFor(it))) {          // fish: fillets of it, not the whole fish
            String n = String.valueOf(BuiltInRegistries.ITEM.getKey(it));
            boolean pink = n.contains("salmon") || n.contains("trout") || n.contains("tuna");
            boolean cooked = n.contains("cooked") || n.contains("fried") || n.contains("grilled") || n.contains("baked") || n.contains("smoked");
            int col = pink ? (cooked ? 0xE8A27A : 0xF08A60) : (cooked ? 0xEEE2C8 : 0xF4ECE2);
            for (String sz : new String[]{"l", "m", "l"}) out.add(piece("chunk_fillet_" + sz, anchor, col | 0x01000000));
            how = "fillets " + Integer.toHexString(col);
        } else {
            ItemStack stack = new ItemStack(it);
            try {
                if (mCut == null) {
                    Class<?> c = Class.forName("com.pockyl.handson_delight.client.CookedPieces");
                    mCut = c.getDeclaredMethod("cut", ItemStack.class, List.class); mCut.setAccessible(true);
                }
                mCut.invoke(null, stack, fl);
            } catch (Throwable t) { com.handsonextras.HO.oops(t); if (said.add("cut")) com.handsonextras.HO.warn("[HOD-BOARDBOWL] pot's cut not found: " + t); }
            StringBuilder sb = new StringBuilder();
            for (com.pockyl.diegesis.api.client.Floater fp : fl) {
                try {
                    String path = fp.sprite().getPath();
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    if (!CHUNK_SHAPES.contains(name)) name = "chunk";
                    if (shapeFor(it) != null) name = shapeFor(it);
                    String size = sizeOf(it) >= 1.6F ? "l" : fp.size() >= 1.5F ? "l" : fp.size() >= 1.0F ? "m" : "s";   // (big foods: big pieces)
                    out.add(piece("chunk_" + name + "_" + size, anchor, fp.color() & 0xFFFFFF | 0x01000000));
                    sb.append(name).append('_').append(size).append(' ');
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
            if (out.isEmpty()) {                                  // the pot has no cut for it: plain chunks in its colour
                int col = 0xB08850;
                try {
                    if (mColour == null) {
                        Class<?> c = Class.forName("com.pockyl.handson_delight.client.FoodColors");
                        mColour = c.getDeclaredMethod("of", ItemStack.class); mColour.setAccessible(true);
                    }
                    col = (Integer) mColour.invoke(null, stack);
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                for (String sz : sizeOf(it) >= 1.6F ? new String[]{"l", "m"} : new String[]{"m", "s"})
                    out.add(piece("chunk_" + (shapeFor(it) == null ? "chunk" : shapeFor(it)) + "_" + sz, anchor, (col & 0xFFFFFF) | 0x01000000));
                sb.append("plain chunks ").append(Integer.toHexString(col & 0xFFFFFF));
            }
            how = sb.toString().trim();
            // an item of several colours (an egg's white and yolk, a salad, ...): its pieces in each of them
            List<Integer> pal = palette(stack);
            if (pal.size() > 1) {
                List<com.pockyl.diegesis.api.scene.Visual> multi = new ArrayList<>();
                List<String> shapes = new ArrayList<>();
                for (com.pockyl.diegesis.api.client.Floater fp : fl) {
                    try {
                        String path = fp.sprite().getPath();
                        String name = path.substring(path.lastIndexOf('/') + 1);
                        if (!CHUNK_SHAPES.contains(name)) name = "chunk";
                        if (shapeFor(it) != null) name = shapeFor(it);
                        shapes.add(name + "_" + (sizeOf(it) >= 1.6F || fp.size() >= 1.5F ? "l" : fp.size() >= 1.0F ? "m" : "s"));
                    } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                }
                if (shapes.isEmpty()) { String sh = shapeFor(it) == null ? "chunk" : shapeFor(it); boolean bg = sizeOf(it) >= 1.6F; shapes.add(sh + (bg ? "_l" : "_m")); shapes.add(sh + (bg ? "_m" : "_s")); }
                StringBuilder cs = new StringBuilder();
                float sum = 0; for (int c : pal) sum += palShare.getOrDefault(c, 0.1F);
                List<Integer> seq = new ArrayList<>();               // 10 pieces' colours: each colour by how much of the food
                for (int c : pal) {                                  // it is, never less than one piece
                    int n = Math.max(1, Math.round(10.0F * palShare.getOrDefault(c, 0.1F) / Math.max(0.01F, sum)));
                    for (int q = 0; q < n; q++) seq.add(c);
                }
                java.util.Collections.shuffle(seq, new java.util.Random(it.hashCode()));
                for (int k = 0; k < seq.size(); k++)
                    multi.add(piece("chunk_" + shapes.get(k % shapes.size()), anchor, (seq.get(k) & 0xFFFFFF) | 0x01000000));
                for (int c : pal) cs.append(Integer.toHexString(c)).append(' ');
                out = multi;
                how += " | colours " + cs.toString().trim();
            }
        }
        com.handsonextras.HO.debug("[HOD-BOARDBOWL] " + BuiltInRegistries.ITEM.getKey(it) + " in the bowl as: " + how);
        looksOf.put(it, out);
        return out;
    }

    /** A piece's shape for what the food really is (bacon is strips, not coins); null: keep the pot's own shape. */
    private static String shapeFor(Item it) {
        String n = "";
        try { ResourceLocation k = BuiltInRegistries.ITEM.getKey(it); n = k == null ? "" : k.getPath(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        String[][] map = {
            {"fillet", "fish", "salmon", "cod", "tuna", "trout", "bass", "carp", "tilapia", "perch", "herring", "sardine",
                    "mackerel", "pike", "haddock", "halibut", "anchovy", "fillet"},
            {"shred", "bacon", "strip", "jerky", "noodle", "pasta", "spaghetti", "ramen", "udon", "fries", "shred"},
            {"leaf", "cabbage", "lettuce", "spinach", "kale", "basil", "mint", "herb", "parsley", "cilantro", "seaweed", "kelp", "nori", "leaf"},
            {"coin", "carrot", "cucumber", "zucchini", "banana", "sausage", "pepperoni", "radish", "coin"},
            {"nugget", "rice", "bean", "pea", "corn", "berr", "grape", "nut", "seed", "oat", "raisin", "chickpea", "lentil"},
            {"drop", "honey", "jam", "syrup", "sauce", "cream", "butter", "yogurt"},
            {"chunk", "egg", "beef", "pork", "chicken", "mutton", "steak", "meat", "tofu", "potato", "cheese", "bread", "toast", "ham", "patty", "mushroom", "onion", "tomato", "apple"}};
        for (String[] row : map) for (int j = 1; j < row.length; j++) if (n.contains(row[j])) return row[0];
        return null;
    }

    private static Method mImage, mContents;
    private static final Map<Integer, Float> palShare = new java.util.HashMap<>();
    /** The main colours of an item's picture (up to 3, most used first; the dark outline and tiny specks left out). */
    private static List<Integer> palette(ItemStack stack) {
        List<Integer> out = new ArrayList<>();
        try {
            Class<?> fc = Class.forName("com.pockyl.handson_delight.client.FoodColors");
            if (mImage == null) {
                mImage = fc.getDeclaredMethod("image", ItemStack.class); mImage.setAccessible(true);
                mContents = fc.getDeclaredMethod("contents", ItemStack.class); mContents.setAccessible(true);
            }
            Object img = mImage.invoke(null, stack), con = mContents.invoke(null, stack);
            if (img == null || con == null) return out;
            int w = (Integer) con.getClass().getMethod("width").invoke(con), h = (Integer) con.getClass().getMethod("height").invoke(con);
            Method px = img.getClass().getMethod("getPixelRGBA", int.class, int.class);
            Map<Integer, int[]> bins = new java.util.HashMap<>();   // 4-bit colour -> count, r, g, b sums
            int total = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int p = (Integer) px.invoke(img, x, y);
                if ((p >>> 24) < 128) continue;
                int r = p & 0xFF, g = (p >> 8) & 0xFF, b = (p >> 16) & 0xFF;
                int key = ((r >> 5) << 6) | ((g >> 5) << 3) | (b >> 5);
                int[] a = bins.computeIfAbsent(key, k -> new int[4]);
                a[0]++; a[1] += r; a[2] += g; a[3] += b; total++;
            }
            if (total == 0) return out;
            List<int[]> list = new ArrayList<>(bins.values());
            list.sort((a, b) -> b[0] - a[0]);
            float maxLum = 0;
            for (int[] a : list) maxLum = Math.max(maxLum, lum(a));
            for (int[] a : list) {
                if (a[0] < total * 0.025F) break;                      // specks (a carrot's green top still counts)
                if (lum(a) < maxLum * 0.4F) continue;                  // the dark outline / shading
                int r = a[1] / a[0], g = a[2] / a[0], b = a[3] / a[0];
                boolean near = false;
                for (int c : out) {
                    int dr = ((c >> 16) & 0xFF) - r, dg = ((c >> 8) & 0xFF) - g, db = (c & 0xFF) - b;
                    if (dr * dr + dg * dg + db * db < 70 * 70) { near = true; break; }
                }
                if (!near) { out.add((r << 16) | (g << 8) | b); palShare.put((r << 16) | (g << 8) | b, a[0] / (float) total); }
                else for (int c : out) {               // a near shade adds to the colour it's near
                    int dr = ((c >> 16) & 0xFF) - r, dg = ((c >> 8) & 0xFF) - g, db = (c & 0xFF) - b;
                    if (dr * dr + dg * dg + db * db < 70 * 70) { palShare.merge(c, a[0] / (float) total, Float::sum); break; }
                }
                if (out.size() >= 4) break;
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (said.add("palette")) com.handsonextras.HO.debug("[HOD-BOARDBOWL] colours of an item: " + t);
        }
        return out;
    }
    private static float lum(int[] a) { return (0.3F * a[1] + 0.59F * a[2] + 0.11F * a[3]) / a[0]; }

    private static void cerealBits(StationView st, String kinds, float bx, float by, float bz, float f, float soupZ, float dt) {
        float clock = (System.nanoTime() - CT0) / 1.0e9F;
        // the free surface: on the milk once there's milk, otherwise piled on the bottom
        // the pieces lie on the food bed; once what's poured rises over the bed they float on it (and rise with it)
        // (a dish that takes a liquid: no food filling; the pieces lie on the bottom until it's poured, then float on it)
        boolean floating = liquidRecipe ? f > 0.01F : f > 0.01F && soupZ >= BED_Z - 0.05F;
        dryK += ((floating || liquidRecipe ? 0.0F : 1.0F) - dryK) * Math.min(1.0F, dt * 4.0F);
        float zT = liquidRecipe ? (f > 0.01F ? soupZ : 7.2F) + 0.15F : Math.max(BED_Z, f > 0.01F ? soupZ : BED_Z) + 0.15F;
        if (Float.isNaN(pieceZ)) pieceZ = zT;
        pieceZ += (zT - pieceZ) * Math.min(1.0F, dt * 5.0F);              // never jumps
        float z = pieceZ;
        float inner = (innerR(z) - 0.6F - 0.3F * (1.0F - dryK)) * BOWL_SCALE * curS;   // the inside, a little in from the wall
        float y = by + (z - 8.0F) * BOWL_SCALE * curS;
        float heap = 1.0F + 0.95F * dryK;              // pieces' size, a full bowl of food
        if (!kinds.equals(cerealShown)) {                             // (re)dress: each food in turn, its pieces in turn
            int keptFor = cerealShown == null ? 0 : nActive;
            cerealShown = kinds;
            List<List<com.pockyl.diegesis.api.scene.Visual>> per = new ArrayList<>();
            List<Float> perSize = new ArrayList<>();
            java.util.Set<Item> seen = new java.util.HashSet<>();
            List<Integer> copies = new ArrayList<>();
            for (int i = 1; i < 9; i++) if (absorbed[i] != null && seen.add(absorbed[i])) {
                List<com.pockyl.diegesis.api.scene.Visual> l = looks(absorbed[i]);
                int cp = 0;
                for (int j = 1; j < 9; j++) if (absorbed[j] == absorbed[i]) cp++;
                if (!l.isEmpty()) { per.add(l); perSize.add(sizeOf(absorbed[i])); copies.add(cp); }
            }
            // how many pieces of each: 12 shared out, small foods (corn flakes, rice, ...) twice as many
            int nt = per.size();
            int[] left = new int[nt]; int total = 0;
            for (int t = 0; t < nt; t++) {                // (put in twice: half as many again; three times: twice as many)
                float more = 1.0F + 0.5F * (copies.get(t) - 1);
                // each food its own share, whatever else is in (adding egg never takes bacon pieces away)
                left[t] = Math.max(1, Math.round(10.0F * (perSize.get(t) <= 0.9F ? 2.0F : 1.0F) * more));
                total += left[t];
            }
            if (total > CEREAL_N) {                       // more than the bowl holds: everyone gives a little, nobody's left out
                float k = (float) CEREAL_N / total; total = 0;
                for (int t = 0; t < nt; t++) { left[t] = Math.max(2, (int) Math.floor(left[t] * k)); total += left[t]; }
                for (int t = nt - 1; total > CEREAL_N && t >= 0; t = t == 0 ? nt - 1 : t - 1) { if (left[t] > 2) { left[t]--; total--; } else if (t == 0) break; }
            }
            int wasActive = nActive;
            nActive = Math.min(CEREAL_N, total);
            int[] slotType = new int[nActive], slotNo = new int[nActive];
            int[] used = new int[nt];
            for (int i = 0, t = 0; i < nActive && t < nt; ) {          // each food's pieces together, in the order they went in
                if (left[t] <= 0) { t++; continue; }
                slotType[i] = t; slotNo[i] = used[t]++; left[t]--; i++;
            }
            for (int i = nActive; i < CEREAL_N; i++) st.node("bb_bit_" + i).ifPresent(n -> n.setVisible(false));
            for (int i = 0; i < nActive; i++) {
                final int ii = i;
                if (per.isEmpty()) break;
                List<com.pockyl.diegesis.api.scene.Visual> l = per.get(slotType[i]);
                final com.pockyl.diegesis.api.scene.Visual look = l.get(slotNo[i] % l.size());
                cerSize[i] = perSize.get(slotType[i]);
                Float lw = lookWidth.get(look); cerW[i] = lw == null ? 10.8F : lw;
                float a0 = i * 2.39996F + 0.3F, r0 = inner * (float) Math.sqrt((i + 0.5F) / nActive) * (0.9F + 0.08F * dryK);
                if (i >= keptFor) {   // new pieces start in place; old ones stay where they are
                    cer[i][0] = (float) Math.cos(a0) * r0; cer[i][1] = (float) Math.sin(a0) * r0; cer[i][2] = 0; cer[i][3] = 0;
                    cer[i][4] = (i * 67.0F) % 360.0F;
                }
                homeSet[i] = false;
                st.node("bb_bit_" + i).ifPresent(n -> {
                    n.setVisual(look);
                    n.scaleTo(0.42F * cerSize[ii], 0.0F);
                    n.setVisible(true);
                });
                if (i < BITS) bitShows[i] = null;
            }
        }
        float gap = 0.95F * curS * (1.0F + 0.1F * dryK);    // a full bowl: spread out over all of it
        float shake = Math.min(1.0F, (float) Math.hypot(dAX, dAZ) / 120.0F);
        wiggle += ((shake > wiggle ? shake : 0.0F) - wiggle) * Math.min(1.0F, dt * (shake > wiggle ? 20.0F : 3.0F));
        for (int i = 0; i < nActive; i++) {
            float[] c = cer[i];
            // the piece must fit inside the bowl's wall at this height: shrink it if it's too wide, and keep its middle
            // in from the wall (in a full bowl it may tuck a little under the rim, so the food reaches the edge)
            float rim = Math.max(0.5F, innerR(z) - 0.1F) * BOWL_SCALE * curS;
            float scl = 0.42F * cerSize[i] * heap * curS;
            float half = cerW[i] * 0.5F * 0.65F * scl;                 // (the pictures have an empty margin round them)
            float maxHalf = rim * (0.66F - 0.06F * dryK);
            if (half > maxHalf) { scl *= maxHalf / half; half = maxHalf; }
            pieceScale[i] = scl;
            float wall = Math.max(0.0F, rim - half * (1.0F - 0.55F * dryK));
            float fx = 0, fz = 0;
            if (floating) {
                fx -= dAX * 0.035F; fz -= dAZ * 0.035F;                // slides the other way when the bowl moves
                fx += (float) Math.sin(clock * 0.6F + i * 1.7F) * 0.35F; // a lazy drift on the milk
                fz += (float) Math.cos(clock * 0.5F + i * 2.1F) * 0.35F;
            } else {                                                   // no liquid: each piece has its place, but slides off it
                // when the bowl moves (the food shifts the other way and tumbles back). The places cover the whole bowl.
                int ri = (i * 7 + 3) % Math.max(1, nActive);            // (foods mixed across the bowl, not in rings)
                float ha = i * 2.39996F + 0.3F, hu = (float) Math.pow((ri + 0.5F) / nActive, 0.38);   // (leaning outward: the edge gets its share)
                home[i][0] = (float) Math.cos(ha) * hu * wall; home[i][1] = (float) Math.sin(ha) * hu * wall; homeSet[i] = true;
                fx += (home[i][0] - c[0]) * 16.0F - dAX * 0.03F;         // (pulled home softly, shoved by the bowl's moves)
                fz += (home[i][1] - c[1]) * 16.0F - dAZ * 0.03F;
            }
            if (floating) { homeSet[i] = false; }
            for (int j = 0; j < nActive; j++) {                       // don't stack up (big pieces keep further apart)
                if (j == i) continue;
                float gp = gap * heap * (cerSize[i] + cerSize[j]) * 0.5F;
                float dx = c[0] - cer[j][0], dz = c[1] - cer[j][1], d = (float) Math.hypot(dx, dz);
                if (d < gp && d > 1e-4F) { float push = (gp - d) * (floating ? 10.0F : 3.0F); fx += dx / d * push; fz += dz / d * push; }
            }
            fx -= c[2] * (floating ? 2.2F : 5.5F); fz -= c[3] * (floating ? 2.2F : 5.5F);
            c[2] += fx * dt; c[3] += fz * dt;
            float sp = (float) Math.hypot(c[2], c[3]);
            float vmax = floating ? 6.0F : 4.5F;
            if (sp > vmax) { c[2] *= vmax / sp; c[3] *= vmax / sp; }
            c[0] += c[2] * dt; c[1] += c[3] * dt;
            float r = (float) Math.hypot(c[0], c[1]);
            if (r > wall) {                                            // the bowl's wall
                float nx = c[0] / r, nz = c[1] / r;
                c[0] = nx * wall; c[1] = nz * wall;
                float vn = c[2] * nx + c[3] * nz;
                if (vn > 0) { c[2] -= 1.4F * vn * nx; c[3] -= 1.4F * vn * nz; }
            }
            if (floating) c[4] += (c[2] * 9.0F + 4.0F) * dt;           // turns slowly as it drifts (on liquid)
            else c[4] += c[2] * 14.0F * dt;                            // tumbles a little as it slides
            float bob = floating ? (float) Math.sin(clock * 2.1F + i * 1.3F) * 0.05F : 0.0F;   // only bobs when it really floats
            float rr = inner > 1e-4F ? Math.min(1.0F, (float) Math.hypot(c[0], c[1]) / inner) : 0.0F;
            float mound = dryK * ((1.0F - rr * rr) * 0.25F + (i % 3) * 0.12F) * BOWL_SCALE * curS;   // a little heaped, in layers
            final float px = bx + c[0], py = y + bob + mound, pz = bz + c[1];
            float wg = floating ? 0.0F : wiggle * (float) Math.sin(clock * 15.0F + i * 2.3F);   // a little shake as the bowl moves
            final float rx = 90.0F + (i % 2 == 0 ? 8.0F : -10.0F) + (floating ? (float) Math.sin(clock * 1.7F + i) * 6.0F : wg * 7.0F);
            final float ry = c[4] + wg * 9.0F, rz = (i * 37.0F) % 24.0F - 12.0F, ps = pieceScale[i];
            final boolean inside = Math.hypot(c[0], c[1]) + half * (1.0F - 0.55F * dryK) <= rim + 0.15F * BOWL_SCALE * curS;   // (never poking out)
            st.node("bb_bit_" + i).ifPresent(n -> {
                n.setVisible(inside);
                n.moveTo(px, py, pz, 0.0F);
                n.rotateTo(rx, ry, rz, 0.0F);
                n.scaleTo(ps, 0.0F);
            });
        }
    }

    private static Boolean dishTop;
    private static void dishOnTop(StationView st, boolean top) {
        if (dishTop != null && dishTop == top) return;
        dishTop = top;
        for (String id : new String[]{"bb_bowl", "bb_fill", "bb_bed", "bb_spoon"}) st.node(id).ifPresent(n -> n.setOnTop(top));
        for (int b = 0; b < CEREAL_N; b++) st.node("bb_bit_" + b).ifPresent(n -> n.setOnTop(top));
    }

    private static void reset(StationView st) {
        dishTop = null;
        cerealShown = null; tiltX = 0; tiltZ = 0; curS = 1.0F; dVX = 0; dVZ = 0; dAX = 0; dAZ = 0;
        st.node("bb_bowl").ifPresent(n -> n.rotateTo(0.0F, 0.0F, 0.0F, 0.0F));
        bowlUp = false; finished = false; fillShown = 0.0F; wasPouring = false; cx = Float.NaN;
        java.util.Arrays.fill(absorbed, null); java.util.Arrays.fill(absorbedFrom, null); java.util.Arrays.fill(lastLayers, null);
        st.node("bb_bowl").ifPresent(n -> n.setVisible(false));
        st.node("bb_fill").ifPresent(n -> n.setVisible(false));
        st.node("bb_bed").ifPresent(n -> n.setVisible(false)); bedLooked = false; bedKey = null; pieceZ = Float.NaN;
        st.node("bb_spoon").ifPresent(n -> n.setVisible(false)); spShown = false; spA = Float.NaN; spV = 0.0F; spRest = Float.NaN; spCal = 0;
        for (int b = 0; b < BITS; b++) { bitShows[b] = null; st.node("bb_bit_" + b).ifPresent(n -> n.setVisible(false)); }
        for (int b = BITS; b < CEREAL_N; b++) st.node("bb_bit_" + b).ifPresent(n -> n.setVisible(false));
    }

    /** A node's origin in "work"'s own pixels (where our nodes, placed at [0,0,0] under work, get moved to). */
    static Optional<Vector3f> localOf(StationView st, NodeView n) {
        Optional<NodeView> ow = st.node("work");
        if (ow.isEmpty()) return Optional.empty();
        org.joml.Matrix4fc w = ow.get().sceneMatrix();
        Vector3f o = w.transformPosition(new Vector3f(0, 0, 0));
        Vector3f ex = sub(w.transformPosition(new Vector3f(1, 0, 0)), o);
        Vector3f ey = sub(w.transformPosition(new Vector3f(0, 1, 0)), o);
        Vector3f ez = sub(w.transformPosition(new Vector3f(0, 0, 1)), o);
        Vector3f p = sub(n.sceneMatrix().transformPosition(new Vector3f(0, 0, 0)), o);
        float lx = dot(ex, ex), ly = dot(ey, ey), lz = dot(ez, ez);
        if (lx < 1e-9F || ly < 1e-9F || lz < 1e-9F) return Optional.empty();
        return Optional.of(new Vector3f(dot(p, ex) / lx, dot(p, ey) / ly, dot(p, ez) / lz));
    }
    private static Vector3f sub(Vector3f a, Vector3f b) { return new Vector3f(a.x - b.x, a.y - b.y, a.z - b.z); }
    private static float dot(Vector3f a, Vector3f b) { return a.x * b.x + a.y * b.y + a.z * b.z; }

    private static float dist(Vector3f a, Vector3f b) {
        float x = a.x - b.x, y = a.y - b.y, z = a.z - b.z;
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    // ---------------------------------------------------------------- the bowl waiting beside the board
    /** (HandCursor, each frame and on leaving) you're not at this board any more (at a pot, say, or gone): the bowl
     *  that was waiting for you there, out in front of your eyes, goes away instead of hanging in the air. */
    static void notAt(StationView now) {
        try {
            NodeView w = waitNode;
            if (w == null) {
                if (dishHeld && bowlNode != null && (now == null || !now.node("bb_bowl").map(n -> n == bowlNode).orElse(false))) { dishHeld = false; bowlNode.setVisible(false); }
                return;
            }
            boolean here = now != null && now.node("bb_wait").map(n -> n == w).orElse(false);
            if (here) return;
            if (waitShown || wasHeld) com.handsonextras.HO.debug("[HOD-BOARDBOWL] left the board: its waiting bowl put away");
            w.setVisible(false);
            waitShown = false; wasHeld = false; grabbing = false;
            if (dishHeld) { dishHeld = false; if (bowlNode != null) bowlNode.setVisible(false); }   // (a dish you were carrying: back on the board when you come back)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void waitingBowl(StationView st, boolean boardEmpty, float dt) {
        Optional<NodeView> ow = st.node("bb_wait");
        if (ow.isEmpty()) return;
        NodeView w = ow.get();
        if (w != waitNode) { waitNode = w; waitShown = false; wasHeld = false; w.setVisual(BowlLook.bowl(null)); }
        int slot = boardEmpty && placedCooldown <= 0 ? bowlSlot() : -1;
        // (only shows with a bowl in your inventory)
        boolean focused = true;
        try { focused = st.isFocused(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        boolean show = focused && slot >= 0 && !HandCursor.pouringAt(st) && (carriedEmpty() || wasHeld);   // only while you're at the board
        // Diegesis sends the board's code the drag, not us: watch the mouse ourselves
        boolean down = false;
        try {
            long win = Minecraft.getInstance().getWindow().getWindow();
            down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == 1;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (show && down && !wasDown && w.isHovered()) grabbing = true;
        if (!down) grabbing = grabbing && false;
        wasDown = down;
        boolean held = show && (grabbing || (down && wasHeld));
        if (!show) {
            if (waitShown) { w.setVisible(false); waitShown = false; }
            wasHeld = false;
            return;
        }
        if (!waitShown) {
            waitShown = true;
            st.screenOn(0.80F, 0.68F, WAIT_Y).ifPresent(v -> WAIT.set(v.x, WAIT_Y, v.z));
            waitX = WAIT.x; waitY = WAIT.y; waitZ = WAIT.z; waitScale = WAIT_SCALE * 0.6F;
            w.setVisible(true);
            w.setOnTop(true);                                    // (over the world, like the bag)
        }
        // the same place on screen as the pot's bowl: bottom right, under the bag
        Optional<Vector3f> spot = st.screenOn(0.80F, 0.68F, WAIT_Y);
        if (spot.isPresent()) { WAIT.set(spot.get().x, WAIT_Y, spot.get().z); }
        float tx = WAIT.x, ty = WAIT.y + (float) Math.sin(System.nanoTime() / 6.0e8) * 0.08F, tz = WAIT.z, ts = WAIT_SCALE;
        float rot = -60.0F;
        if (held) {
            Optional<Vector3f> c = st.cursorOn(CARRY_Y);
            if (c.isPresent()) { tx = c.get().x; ty = CARRY_Y; tz = c.get().z; ts = HELD_SCALE; rot = -80.0F; }
        } else if (w.isHovered()) ts = WAIT_SCALE * 1.12F;
        float a = 1.0F - (float) Math.exp(-dt * (held ? 22.0F : 9.0F));
        waitX += (tx - waitX) * a; waitY += (ty - waitY) * a; waitZ += (tz - waitZ) * a; waitScale += (ts - waitScale) * a;
        w.moveTo(waitX, waitY, waitZ, 0.0F);
        w.scaleTo(waitScale, 0.0F);
        w.rotateTo(rot + 60.0F, 0.0F, 0.0F, 0.08F);

        if (wasHeld && !held) {                          // let go: on the board puts it down
            Optional<Vector3f> c = st.cursorOn(1.0F);
            float px = c.map(v -> v.x).orElse(waitX), pz = c.map(v -> v.z).orElse(waitZ);
            boolean onBoard = px > 0.0F && px < 16.0F && pz > 0.0F && pz < 16.0F;
            boolean clicked = dist(new Vector3f(waitX, waitY, waitZ), WAIT) < 1.5F;   // a click without carrying it off
            if (onBoard || clicked) {
                CompoundTag t = new CompoundTag();
                t.putInt("from", slot); t.putBoolean("one", true);   // (just the one bowl, not part of the stack)
                st.sendAction("place", t);
                placedCooldown = 1.0F;
                w.setVisible(false); waitShown = false;
            }
        }
        wasHeld = held;
    }

    private static boolean carriedEmpty() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return false;
        ItemStack c = p.containerMenu.getCarried();
        return c == null || c.isEmpty();
    }

    private static long stockedAt;
    /** No bowl in the inventory, but one in a backpack: move one into the inventory (the pot and board need it there). */
    static void stockBowl() {
        long now = System.nanoTime();
        if (now - stockedAt < 2_000_000_000L) return;
        if (bowlSlot() >= 0) return;
        for (Map.Entry<Integer, ItemStack> e : com.handsonextras.forge.PackReach.FOUND.entrySet()) {
            if (isBowl(e.getValue())) {
                stockedAt = now;
                com.handsonextras.forge.PackReach.stock(e.getKey());
                return;
            }
        }
    }

    /** The first inventory slot with a bowl in it, or -1. */
    private static int bowlSlot() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return -1;
        var items = p.getInventory().items;
        for (int i = 0; i < items.size(); i++) if (isBowl(items.get(i))) return i;
        return -1;
    }

    // ================================================================ glass bottles lined up (Extra Delight sauces)
    // Laid glass bottles stand up in a row of 3D bottles; whatever is poured (a bucket of ...) goes into them one
    // after another, the bucket moving along the row as it pours. Like the bowl, they stay until the dish is taken.
    private static final float BTL_SCALE = 0.62F, BTL_GAP = 4.6F;
    private static final Vector3f BTL_ANCHOR = new Vector3f(8.0F, 0.0F, 8.0F);
    private static boolean rowUp, rowDone;
    private static NodeView rowNode;
    private static int rowCount, rowColor = 0xFFFFFF;
    private static final int[] rowLevel = {-1, -1, -1, -1};
    private static float rowFill;                 // 0..rowCount bottles' worth poured
    private static float rcy = 1.01F, rcx, rcz, dirX = 1.0F, dirZ = 0.0F, rowPop;
    /** How far the pour is moved along the row right now (scene pixels, along scene x); read by HandCursor. */
    static volatile float bucketShift, bucketShiftZ;
    private static float axX = 1, axZ = 0, azX = 0, azZ = 1;    // work's x and z, as scene x and z
    static volatile boolean bucketRow;

    private static float targetX, targetZ;
    static float bucketTargetX() { return targetX; }
    private static int curBottle;
    static int currentBottle() { return curBottle; }
    static float bucketTargetZ() { return targetZ; }

    /** How many bottles stand on the board waiting to be filled (0 if none). */
    /** Where bottle b of the row stands (its base, in the scene), exactly as the board places it; null if none. */
    static Vector3f bottleAt(int b) {
        if (b < 0 || b >= rowCount) return null;
        float[] o = slotOf(b, rowCount);
        return new Vector3f(rcx + o[0], rcy, rcz + o[1]);
    }
    /** A bowl is down on the board (a bucket pours into it, no bottles needed). */
    static boolean bowlDown() { return bowlUp; }
    static int rowBottles() { return rowUp && !capping ? rowCount : 0; }
    private static StationView rowStation;
    /** Bottles waiting at this station (0 anywhere else: the pot has nothing to do with the board's bottles). */
    static int rowBottles(StationView st) { return st != null && st == rowStation ? rowBottles() : 0; }

    static boolean isGlassBottle(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        try {
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            return k != null && "glass_bottle".equals(k.getPath());
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static Field fHandMotion, fAge, fFlow;
    /** How much of the board's current pour is out (0..1), or -1 if nothing's pouring. */
    private static float boardPour(Object board) {
        try {
            if (fHandMotion == null) { fHandMotion = board.getClass().getDeclaredField("handMotion"); fHandMotion.setAccessible(true); }
            Object m = fHandMotion.get(board);
            if (!com.handsonextras.HO.isPour(m)) return -1.0F;
            if (fAge == null) {
                fAge = com.handsonextras.HO.motionAgeField();
                fFlow = m.getClass().getDeclaredField("flow"); fFlow.setAccessible(true);
            }
            float age = fAge.getFloat(m), flow = fFlow.getFloat(m);
            return Math.max(0.0F, Math.min(1.0F, (age - 0.5F) / Math.max(0.1F, flow)));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return -1.0F; }
    }

    private static void bottlesOnBoard(Object board, StationView st, ItemStack[] layers, int count, boolean inBowl, boolean empty, float dt) {
        if (st.node("bb_btl_0").isEmpty()) return;
        if (!com.handsonextras.Config.handsOnPour()) {              // (3D bottles off: the board's own look of the bottles)
            if (rowUp) resetRow(st);
            rowNode = null;                                         // (on again: the row starts fresh)
            return;
        }
        NodeView first = st.node("bb_btl_0").get();
        rowStation = st;
        if (first != rowNode) { rowNode = first; boolean keep = finishPending; resetRow(st); finishPending = keep; }
        int bottles = 0, firstBottle = -1, liquids = 0; ItemStack liquid = null;
        if (!inBowl) for (int i = 0; i < count; i++) {
            if (isGlassBottle(layers[i])) { bottles += Math.max(1, layers[i].getCount()); if (firstBottle < 0) firstBottle = i; }
            else if (com.handsonextras.HO.isPoured(layers[i]) || com.handsonextras.Bottles.bucketed(layers[i])) { liquids++; liquid = layers[i]; }
        }
        bottles = Math.min(4, bottles);
        if (bottles == 0) {
            if (rowUp && !empty) rowDone = true;          // the sauce is made: they stay until it's taken
            if (!rowUp || empty) { if (rowUp) resetRow(st); return; }
        } else rowDone = false;

        if (!rowDone) {
            rowCount = Math.max(rowCount, bottles);
            if (!rowUp) {
                rowUp = true; rowPop = 0.0F;
                try {                                       // the row runs left to right on screen
                    float[] rx = (float[]) fRestX.get(board), rz = (float[]) fRestZ.get(board);
                    int at = Math.max(0, firstBottle);
                    rcx = rx[at]; rcz = rz[at];
                } catch (Throwable t) { com.handsonextras.HO.oops(t); rcx = 6.5F; rcz = 8.0F; }
                Optional<Vector3f> mid = st.node("item").flatMap(n -> localOf(st, n));   // the middle of the board
                rcx = mid.map(v -> v.x).orElse(BASE_X); rcz = mid.map(v -> v.z).orElse(BASE_Z); rcy = mid.map(v -> v.y).orElse(TOP);
                st.node("work").ifPresent(w -> {
                    org.joml.Matrix4fc m = w.sceneMatrix();
                    Vector3f o = m.transformPosition(new Vector3f(0, 0, 0));
                    Vector3f ax = m.transformPosition(new Vector3f(1, 0, 0)), az = m.transformPosition(new Vector3f(0, 0, 1));
                    float lx = (float) Math.hypot(ax.x - o.x, ax.z - o.z), lz = (float) Math.hypot(az.x - o.x, az.z - o.z);
                    if (lx > 1e-6F && lz > 1e-6F) {
                        axX = (ax.x - o.x) / lx; axZ = (ax.z - o.z) / lx; azX = (az.x - o.x) / lz; azZ = (az.z - o.z) / lz;
                    }
                });
            }
            // the board's own look of the bottles and the poured layer is hidden
            for (int i = 0; i < Math.min(count, 9); i++) {
                final int li = i;
                if (isGlassBottle(layers[i]) || com.handsonextras.HO.isPoured(layers[i]) || com.handsonextras.Bottles.bucketed(layers[i]))
                    st.node("layer_" + i).ifPresent(n -> { if (!n.isMoving()) n.setVisible(false); });
            }
            if (liquid != null) {
                try { int c = HandCursor.liquidColor(liquid) & 0xFFFFFF; if (c != 0) rowColor = c; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
        } else {
            for (int i = 0; i < 9; i++) st.node("layer_" + i).ifPresent(n -> n.setVisible(false));
            st.node("item").ifPresent(n -> n.setVisible(false));
            st.node("pile").ifPresent(n -> n.setVisible(false));
        }

        // what's poured goes into them one after another
        float share = HandCursor.pourAway() ? -1.0F : boardPour(board);
        if (HandCursor.pouringAt(st)) share = HandCursor.pourShare;
        boolean flowing = share >= 0.0F;
        if (flowing) {
            rowPoured = true; waitForPour = false;
            float want = share * rowCount;
            // a bucket fills only the bottle it's over: no drop in the next one before it has stood up and moved there
            int over = HandCursor.pailOverBottle;
            if (over >= 0) want = Math.min(want, over + 1.0F);
            rowFill = Math.max(rowFill, want);
        }
        else {
            if (rowDone && rowDoneAt == 0L) rowDoneAt = System.nanoTime();
            boolean noPourCame = rowDone && !rowPoured && !waitForPour && System.nanoTime() - rowDoneAt > 2_500_000_000L;
            if ((rowPoured || noPourCame) && rowFill < rowCount) rowFill = Math.min(rowCount, rowFill + dt * 1.5F);
        }
        if (HandCursor.pouringAt(st)) rowColor = HandCursor.pourColor & 0xFFFFFF;
        if (liquid == null && rowColor == 0xFFFFFF) {                  // the sauce is already made: the bucket's colour still
            ItemStack lastPoured = HandCursor.lastPouredStack;
            if (lastPoured != null) { Integer c = HandCursor.knownColor(lastPoured); if (c != null) rowColor = c; }
        }

        // the bucket follows along the row (scene x, as the row runs along the screen)
        int k = Math.max(0, Math.min(rowCount - 1, (int) Math.floor(rowFill)));
        float[] ok = slotOf(k, rowCount);
        float wantX = flowing && rowCount > 0 ? ok[0] * axX + ok[1] * azX : 0.0F;
        float wantZ = flowing && rowCount > 0 ? ok[0] * axZ + ok[1] * azZ : 0.0F;
        bucketRow = flowing && rowCount > 0;
        curBottle = k;
        targetX = rowCount > 0 ? ok[0] * axX + ok[1] * azX : 0.0F;
        targetZ = rowCount > 0 ? ok[0] * axZ + ok[1] * azZ : 0.0F;
        float a = 1.0F - (float) Math.exp(-dt * 7.0F);
        bucketShift += (wantX - bucketShift) * a; bucketShiftZ += (wantZ - bucketShiftZ) * a;
        if (!flowing) { bucketShift = 0.0F; bucketShiftZ = 0.0F; }

        rowPop = Math.min(1.0F, rowPop + dt / 0.2F);
        // all full and the bucket's away: a cork pops onto each, one after another
        if (!capping && rowCount > 0 && rowFill >= rowCount - 0.001F && !flowing && !HandCursor.pouringAt(st)) { capping = true; capT = -0.35F; }
        if (unpourPending) {
            unpourPending = false; finishPending = false;
            rowFill = 0.0F; rowPoured = false; capping = false; capT = 0.0F; waitForPour = true;
            java.util.Arrays.fill(rowLevel, -1);
            for (int b = 0; b < 4; b++) {
                corkState[b] = 0;
                st.node("bb_cork_" + b).ifPresent(c -> c.setVisible(false));
                st.node("bb_btlf_" + b).ifPresent(c -> c.setVisible(false));
            }
        }
        if (finishPending && System.nanoTime() - finishAt > 30_000_000_000L) finishPending = false;   // that board's long gone
        if (finishPending && rowUp) {
            finishPending = false;
            rowPoured = true; rowFill = rowCount; capping = true; capT = rowCount * CORK_EVERY + 1.0F;
            for (int b = 0; b < rowCount; b++) {                   // corks straight on, no hand
                final int bi = b;
                st.node("bb_cork_" + b).ifPresent(c -> {
                    c.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bottle/cork")).withAnchor(BTL_ANCHOR));
                    c.scaleTo(BTL_SCALE, 0.0F); c.rotateTo(0.0F, 0.0F, 0.0F, 0.0F);
                    float[] o2 = slotOf(bi, rowCount);
                    c.moveTo(rcx + o2[0], rcy, rcz + o2[1], 0.0F);
                    c.setVisible(true);
                });
                corkState[b] = 9;
            }
        }
        if (capping) capT += dt;
        for (int b = 0; b < 4; b++) {
            final int bi = b;
            Optional<NodeView> on = st.node("bb_btl_" + b), of = st.node("bb_btlf_" + b);
            if (on.isEmpty()) continue;
            NodeView n = on.get();
            if (b >= rowCount) { n.setVisible(false); of.ifPresent(x -> x.setVisible(false)); continue; }
            float[] o2 = slotOf(b, rowCount);
            float x = rcx + o2[0], z = rcz + o2[1], y = rcy;
            if (!n.isMoving()) n.moveTo(x, y, z, 0.15F);
            if (rowLevel[b] == -1) {                      // first shown
                n.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bottle/bottle_empty"))
                        .withAnchor(BTL_ANCHOR).asTranslucent());
                n.moveTo(x, y + 2.0F, z, 0.0F);
                n.moveTo(x, y, z, 0.18F);
                n.scaleTo(BTL_SCALE, 0.0F);
                n.setVisible(true);
                rowLevel[b] = 0;
            }
            cork(st, b, x, y, z);
            float f = Math.max(0.0F, Math.min(1.0F, rowFill - b));
            int level = Math.max(0, Math.min(10, (int) Math.ceil(f * 10.0F - 0.001F)));
            if (of.isPresent()) {
                NodeView fl = of.get();
                fl.moveTo(x, y, z, 0.0F);
                fl.scaleTo(BTL_SCALE, 0.0F);
                if (level != rowLevel[b] || level == 0) {
                    if (level == 0) fl.setVisible(false);
                    else {
                        fl.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bottle/bottle_drink_" + level))
                                .withAnchor(BTL_ANCHOR).withTint(0xFF000000 | rowColor));
                        fl.setVisible(true);
                    }
                    rowLevel[b] = level;
                }
            }
        }
    }

    /** Where bottle i of n stands, from the middle (work's pixels): two rows of two, back row first. */
    private static float[] slotOf(int i, int n) {
        float h = BTL_GAP * 0.5F;
        if (n <= 1) return new float[]{0, 0};
        if (n == 2) return new float[]{i == 0 ? -h : h, 0};
        int row = i / 2, col = i % 2;
        int rows = (n + 1) / 2;
        float z = rows == 1 ? 0 : (row == 0 ? -h : h);
        float x = (n == 3 && row == 1) ? 0 : (col == 0 ? -h : h);
        return new float[]{x, z};
    }

    private static boolean capping, rowPoured;
    private static float capT;
    private static long rowDoneAt;
    private static final int[] corkState = new int[4];        // 0 none, 1 dropping, 2 on
    static final float CORK_EVERY = 0.9F, CORK_DROP = 0.22F;
    // each bottle: carried over (0..C_LOWER), lowered into the neck, pressed home with a twist (C_PRESS..C_LIFT), hand lifts
    static final float C_SHOW = 0.12F, C_LOWER = 0.32F, C_PRESS = 0.48F, C_LIFT = 0.64F;
    private static volatile boolean finishPending;
    /** You left mid-pour: the bottles are simply full and corked. */
    private static long finishAt;
    static void finishNow() { finishPending = true; finishAt = System.nanoTime(); }
    private static volatile boolean unpourPending, waitForPour;
    private static Object modeSentTo; private static boolean modeSent = true, modeSentB = true, modeSentR = true; private static long modeSentAt;
    /** You left mid-pour: the bottles go back to empty and wait for the pour to start over. */
    static void unpour() { unpourPending = true; }
    static boolean corking() { return capping && capT < rowCount * CORK_EVERY + 0.5F; }
    static float capTime() { return capT; }
    static int rowBottles0() { return rowCount; }
    /** Bottle b's place from the board's middle, in scene x/z (for the hand). */
    static float[] bottleOffset(int b) {
        float[] o = slotOf(b, rowCount);
        return new float[]{o[0] * axX + o[1] * azX, o[0] * axZ + o[1] * azZ};
    }

    private static void cork(StationView st, int b, float x, float y, float z) {
        Optional<NodeView> on = st.node("bb_cork_" + b);
        if (on.isEmpty()) return;
        NodeView c = on.get();
        if (!capping) { if (corkState[b] != 0) { corkState[b] = 0; c.setVisible(false); } return; }
        float t = capT - b * CORK_EVERY;
        if (t < C_LOWER * 0.85F) return;                           // shows as the hand arrives over the bottle
        if (corkState[b] == 0) {                                   // in the fingers, over the bottle, straight
            corkState[b] = 1;
            c.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/bottle/cork")).withAnchor(BTL_ANCHOR));
            c.scaleTo(BTL_SCALE, 0.0F);
            c.rotateTo(0.0F, 0.0F, 0.0F, 0.0F);
            c.moveTo(x, y + 4.0F, z, 0.0F);
            c.setVisible(true);
        }
        if (corkState[b] == 1 && t >= C_LOWER) {                   // lowered onto the neck, smoothly
            corkState[b] = 2;
            c.moveTo(x, y + 0.6F, z, C_PRESS - C_LOWER);
        }
        if (corkState[b] == 2 && t >= C_PRESS) {                   // pressed home: a short firm push and a soft pop
            corkState[b] = 3;
            c.moveTo(x, y, z, C_LIFT - C_PRESS);
            HandCursor.corkSound(st, b);
        }
    }

    private static void resetRow(StationView st) {
        capping = false; rowPoured = false; capT = 0; rowDoneAt = 0L; finishPending = false; waitForPour = false;
        java.util.Arrays.fill(corkState, 0);
        for (int b = 0; b < 4; b++) st.node("bb_cork_" + b).ifPresent(n -> n.setVisible(false));
        rowUp = false; rowDone = false; rowCount = 0; rowFill = 0.0F; bucketShift = 0.0F; bucketShiftZ = 0.0F; bucketRow = false;
        java.util.Arrays.fill(rowLevel, -1);
        for (int b = 0; b < 4; b++) {
            st.node("bb_btl_" + b).ifPresent(n -> n.setVisible(false));
            st.node("bb_btlf_" + b).ifPresent(n -> n.setVisible(false));
        }
    }
}
