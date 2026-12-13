package com.handsonextras.client;

import com.pockyl.diegesis.api.client.MeshShape;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.Visual;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Vector3f;

import java.util.Optional;

/**
 * Sandwiches on the cutting board. The bread is a real 3D slice (crumb on the cut side, crust round it, the top
 * one domed), in the bread's own colour; what goes in between lies flat on it, one on another. When the sandwich
 * is made it stays on the board as it is (the top slice on): hold the mouse on it to pick it up, carry it about,
 * let go on the board to put it down there, or over the bag to put it away.
 *
 * The board still decides everything (what fits, when it's made); this only draws it, and its own look of the
 * layers and the made dish is hidden meanwhile.
 */
public final class BoardSandwich {
    private BoardSandwich() { }

    private static final int F = 8;
    private static boolean on, made;
    static boolean isOn() { return on || made || delivering; }
    private static Item bread;
    private static int breadColor = 0xD8A860;
    private static final Item[] fill = new Item[F];
    private static final Item[] shownFill = new Item[F], shownFill2 = new Item[F];
    private static int fillN;
    private static boolean topBread;                    // the last thing on is bread too: it's the top slice
    private static float hx = Float.NaN, hy, hz;        // where the sandwich stands (board pixels)
    private static float cx, cy, cz, cs = 1.0F;          // where it is now (it can be carried)
    private static boolean held, delivering;
    private static float delT, fromX, fromY, fromZ, toX, toY, toZ, overBagT;
    private static float grabX, grabY;
    private static long grabAt, lastNs;
    private static StationView st;
    private static boolean saidOn;
    private static ItemStack lastHeld;

    static boolean isBread(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        try {
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null) return false;
            if (k.toString().equals("minecraft:bread")) return true;              // the one loaf that's in (Minecraft's own)
            String n = k.getPath();
            boolean slice = n.contains("slice") || n.contains("toast");   // (a slice or toast is always one to build on, whatever its bread: whole wheat, sourdough...)
            // not bread to build on: crumbs, doughs (not sourdough), puddings, cookies, bowls...
            if (!n.contains("sourdough") && (n.equals("dough") || n.endsWith("_dough") || n.startsWith("dough_") || n.contains("_dough_"))) return false;
            for (String no : new String[]{"crumb", "pudding", "bowl", "gingerbread", "shortbread", "batter", "flour", "seed", "breaded", "breadfruit", "sweetbread", "bread_crumbs", "breading"})
                if (n.contains(no)) return false;
            // the thick ones, whole loaves: not a slice to build a sandwich on
            if (!slice) for (String thick : new String[]{"loaf", "baguette", "boule", "whole_", "_block"})
                if (n.contains(thick)) return false;
            for (String yes : new String[]{"bread", "toast", "bagel", "brioche", "ciabatta", "focaccia", "pita", "naan", "croissant", "sourdough", "rye", "tortilla", "flatbread"})
                if (n.contains(yes)) return true;
            // any other mod's bread: tagged as bread
            for (String[] tg : new String[][]{{"c", "foods/bread"}, {"c", "breads"}, {"c", "bread"}, {"forge", "bread"}, {"forge", "breads"}})
                if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, tg[0], tg[1]))) return true;
            return n.equals("bun") || n.endsWith("_bun") || n.startsWith("bun_") || n.contains("_bun_");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** From BoardBowl.frame: what's on the board. */
    static void frame(StationView s, ItemStack[] layers, int count, ItemStack shown) {
        long now = System.nanoTime();
        frameNs = now;
        float dt = lastNs == 0 ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        if (!com.handsonextras.Config.threeDBread()) {                 // (3D bread off: Hands-On's own look)
            if (on || st != null) { clear(s); st = null; }
            boardNow.clear(); made = false;
            return;
        }
        if (s != st) { st = s; clear(s); }
        boolean building = count > 0 && isBread(layers[0]);
        boolean dish = !building && on && shown != null && !shown.isEmpty();
        if (!building && !dish && !delivering) { if (on) clear(s); return; }
        if (building) {
            if (!on) {
                on = true; made = false; held = false; cs = 1.0F;
                if (!saidOn) { saidOn = true; com.handsonextras.HO.debug("[HOD-SANDWICH] a sandwich on the board: 3D bread"); }
            }
            bread = layers[0].getItem();
            boardNow.clear(); for (int i = 0; i < count; i++) if (layers[i] != null) boardNow.add(layers[i].getItem());
            breadColor = colourOf(layers[0]);
            int n = 0; topBread = false;
            for (int i = 1; i < count && n < F; i++) {
                if (i == count - 1 && i > 1 && isBread(layers[i])) { topBread = true; topItem = layers[i].getItem(); break; }   // the top slice
                if (com.handsonextras.HO.isPoured(layers[i])) continue;                                   // sauces: no slice
                fill[n++] = layers[i].getItem();
            }
            for (int i = n; i < F; i++) fill[i] = null;
            fillN = n;
            Optional<Vector3f> at = s.node("layer_0").flatMap(nd -> BoardBowl.localOf(s, nd));
            float ax = at.map(v -> v.x).orElse(6.5F), ay = at.map(v -> v.y).orElse(1.01F), az = at.map(v -> v.z).orElse(8.0F);
            hx = ax; hy = ay; hz = az;
            try {                                               // what you're holding (the last thing put in)
                ItemStack c = Minecraft.getInstance().player.inventoryMenu.getCarried();
                if (c != null && !c.isEmpty()) lastHeld = c.copy();
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            if (!held) { cx = hx; cy = hy; cz = hz; }
        } else if (dish && !made) {
            made = true; topBread = true;
            // the last thing in made it in the same moment, so the board never showed it: add it (unless it's the bread)
            if (lastHeld != null && !isBread(lastHeld) && !com.handsonextras.HO.isPoured(lastHeld) && fillN < F
                    && (fillN == 0 || fill[fillN - 1] != lastHeld.getItem())) fill[fillN++] = lastHeld.getItem();
            com.handsonextras.HO.debug("[HOD-SANDWICH] made: the top slice slapped on, a sniff, then it stays on the board");
            dishStack = shown.copy();
            startAnim(s);
        }
        // the board's own look of the layers / the made dish: hidden
        for (int i = 0; i < 9; i++) s.node("layer_" + i).ifPresent(nd -> nd.setVisible(false));
        s.node("layer").ifPresent(nd -> nd.setVisible(false));
        s.node("lift").ifPresent(nd -> nd.setVisible(false));
        for (int i = 0; i < 9; i++) s.node("lift_" + i).ifPresent(nd -> nd.setVisible(false));   // (the last slice landing)
        if (on || made || delivering) {                      // (from the start: the board can show its dish a moment before we see it's made)
            for (String id : new String[]{"item", "item_block", "pile", "lift", "layer"}) s.node(id).ifPresent(nd -> nd.setVisible(false));
            for (int i = 0; i < 9; i++) s.node("lift_" + i).ifPresent(nd -> nd.setVisible(false));
        }
        if (anim) animate(s, dt); else move(s, dt);
        if (!on) return;                                     // (just went into the bag: nothing left to draw)
        draw(s);
    }

    // ---------------------------------------------------------------- drawing
    private static final float SLAB = 2.5F * 0.78F, TOP = 3.2F * 0.78F, LEAF = 0.12F;  // fillings squashed right together (they may overlap)

    private static void draw(StationView s) {
        Optional<NodeView> ob = s.node("bb_sw_bot"), ot = s.node("bb_sw_top");
        if (ob.isEmpty()) return;
        NodeView b = ob.get();
        if (hideAll) {                                             // (in your left hand: drawn there)
            b.setVisible(false);
            ot.ifPresent(n -> n.setVisible(false));
            for (int i = 0; i < F; i++) s.node("bb_sw_f" + i).ifPresent(n -> n.setVisible(false));
            return;
        }
        // the bread: its own picture made solid (the same 3D the board gives anything laid on it), so every bread
        // keeps its own shape, colours and details; a plain slice model only if that can't be made
        if (!botSet) {
            float th = sculpt(b, bread, false);
            if (th > 0.0F) { botSculpt = true; botThick = th; botQ = lastRec; botSpr = lastSprite; }
            else {
                botSculpt = false;
                String[] mt = modelFor(bread, false);
                botModel = mt[0]; botThick = Float.parseFloat(mt[1]) * 0.78F;
                b.setVisual(Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/sandwich/" + botModel)).withAnchor(new Vector3f(8.0F, 0.0F, 8.0F)));
            }
            botSet = true;
            breadShape(bread, botSculpt);
        }
        b.setTint(botSculpt ? 0xFFFFFFFF : 0xFF000000 | breadColor);
        b.moveTo(cx, cy, cz, 0.0F);
        b.scaleTo((botSculpt ? 1.0F : 0.78F) * cs, 0.0F);
        b.rotateTo(0.0F, swYaw, 0.0F, 0.0F);
        b.setVisible(true);
        float y = cy + botThick * cs;
        // each thing you put in is one flat piece lying down the middle of the slice, its long side along the loaf's
        // long side (the bread's own diagonal): the first toward one end, the next toward the other, then the next
        // layer up. Built in the bread's own frame, so it lines up whatever way the bread is drawn.
        float yBase = y;
        int layers = 0;
        for (int i = 0; i < F; i++) {
            s.node("bb_sw_g" + i).ifPresent(nd -> nd.setVisible(false));
            Optional<NodeView> on = s.node("bb_sw_f" + i);
            if (on.isEmpty()) continue;
            NodeView n = on.get();
            if (i >= fillN || fill[i] == null) { if (shownFill[i] != null) { n.setVisible(false); shownFill[i] = null; } continue; }
            int layer = i / 2;
            if (shownFill[i] != fill[i] || pieceBread[i] != bread) {
                pieceFlat[i] = piece(n, fill[i], i);
                fillQ[i] = pieceFlat[i] ? lastRec : null; fillSpr[i] = pieceFlat[i] ? lastSprite : null;
                if (!pieceFlat[i]) n.setVisual(Visual.ofItem(fill[i]).withAnchor(new Vector3f(8.0F, 8.0F, 8.0F)));
                shownFill[i] = fill[i]; pieceBread[i] = bread;
            }
            float py = yBase - 0.15F * cs + layer * LEAF * cs + (i % 2) * 0.03F * cs;
            fillY[i] = (py - cy) / cs;
            if (pieceFlat[i]) {
                n.moveTo(cx, py, cz, 0.0F);
                n.rotateTo(0.0F, swYaw, 0.0F, 0.0F);                  // the bread's own turn
                n.scaleTo(cs, 0.0F);
            } else {                                                  // (no picture to build from: the item, laid flat)
                double axis = Math.toRadians(swYaw);
                float side = (i % 2 == 0 ? -1.0F : 1.0F) * 1.6F * cs;
                n.moveTo(cx + (float) Math.cos(axis) * side, py, cz - (float) Math.sin(axis) * side, 0.0F);
                n.rotateTo(90.0F, swYaw, 0.0F, 0.0F);
                n.scaleTo(0.62F * cs, 0.0F);
            }
            n.setVisible(true);
            layers = layer + 1;
        }
        y = yBase + layers * LEAF * cs;
        if (ot.isPresent()) {
            NodeView t = ot.get();
            if (topBread) {
                if (!topSet) {
                    Item ti = topItem != null ? topItem : bread;
                    topSculpt = sculpt(t, ti, true) > 0.0F;
                    topQ = topSculpt ? lastRec : null; topSpr = topSculpt ? lastSprite : null;
                    if (!topSculpt) {
                        String[] mt = modelFor(ti, true);
                        t.setVisual(Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/sandwich/" + mt[0])).withAnchor(new Vector3f(8.0F, 0.0F, 8.0F)));
                        topColor = colourOf(new ItemStack(ti));
                    }
                    topSet = true;
                }
                t.setTint(topSculpt ? 0xFFFFFFFF : 0xFF000000 | topColor);
                sliceRestY = y + 0.06F * cs;
                topYOff = (sliceRestY - cy) / cs;
                t.moveTo(cx, y + 0.06F * cs + topLift * cs, cz, 0.0F);     // sitting on the filling (so you see it at the sides)
                t.scaleTo((topSculpt ? 1.0F : 0.78F) * cs, 0.0F);
                t.rotateTo(0.0F, swYaw, 0.0F, 0.0F);
                t.setVisible(!(anim && !slapped));                       // (still in your hand till the smack)
            } else t.setVisible(false);
        }
        topY = y + (topBread ? TOP * cs : 0.0F);
    }
    private static float topY;
    private static boolean botSet, topSet;
    private static Item topItem;
    private static String botModel = "slice";
    private static float botThick = 1.72F;
    private static int topColor = 0xD8A860;
    private static boolean botSculpt, topSculpt;
    private static java.lang.reflect.Method vIcon, vW, vH, vSolid, vColor, vSprite;

    /**
     * Sculpts a bread from its own picture: seen from above it has exactly the picture's outline and colours (each
     * bread its own), and it's given real thickness and shape -- edges rounded down like a baked crust, the middle
     * full. The bottom half shows its cut side: the crust round the rim in the picture's own crust colours, the
     * middle the picture's lightest (crumb) tones, speckled. The top half is the picture itself, domed like the top of
     * a loaf. Returns its thickness (scene px), or 0 if it can't be made (then a hand-made shape is used).
     */
    private static float sculpt(NodeView n, Item it, boolean top) {
        try {
            Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
            Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
            if (vIcon == null) {
                vIcon = iv.getDeclaredMethod("icon", ItemStack.class); vIcon.setAccessible(true);
                vW = ic.getDeclaredMethod("width"); vW.setAccessible(true);
                vH = ic.getDeclaredMethod("height"); vH.setAccessible(true);
                vSolid = ic.getDeclaredMethod("solid", int.class, int.class); vSolid.setAccessible(true);
                vColor = ic.getDeclaredMethod("color", int.class, int.class); vColor.setAccessible(true);
                vSprite = ic.getDeclaredMethod("sprite"); vSprite.setAccessible(true);
            }
            Optional<?> oi = (Optional<?>) vIcon.invoke(null, new ItemStack(it));
            if (oi.isEmpty()) return 0.0F;
            Object icon = oi.get();
            int w = (Integer) vW.invoke(icon), h = (Integer) vH.invoke(icon);
            boolean[] solid = new boolean[w * h];
            int[] col = new int[w * h];
            int count = 0;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                solid[y * w + x] = (Boolean) vSolid.invoke(icon, x, y);
                col[y * w + x] = (Integer) vColor.invoke(icon, x, y);
                if (solid[y * w + x]) count++;
            }
            if (count < 6) return 0.0F;
            // how far each pixel is from the edge (in pixels)
            float[] dist = new float[w * h];
            for (int i = 0; i < w * h; i++) dist[i] = solid[i] ? 999.0F : 0.0F;
            for (int pass = 0; pass < 2; pass++) {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) relax(dist, w, h, x, y, solid);
                for (int y = h - 1; y >= 0; y--) for (int x = w - 1; x >= 0; x--) relax(dist, w, h, x, y, solid);
            }
            float maxD = 1.0F;
            for (float d : dist) if (d < 900 && d > maxD) maxD = d;
            // the crumb: the picture's lightest tones (its inside), for the cut face
            java.util.List<int[]> light = new java.util.ArrayList<>();
            for (int i = 0; i < w * h; i++) if (solid[i]) light.add(new int[]{i, lum(col[i])});
            light.sort((a, b) -> b[1] - a[1]);
            int nLight = Math.max(1, light.size() / 4);
            float size = 10.0F, px = size / Math.max(w, h);          // the bread as wide as the board shows things
            float thick = top ? 1.25F : 1.05F;                    // (thinner: a slice, not a brick)
            float[] hgt = new float[w * h];
            java.util.Random rnd = new java.util.Random(it.hashCode());
            for (int i = 0; i < w * h; i++) {
                if (!solid[i]) continue;
                float e = Math.min(1.0F, dist[i] / Math.min(2.5F, maxD));          // rounded off at the edge
                float body = (float) Math.sqrt(e);
                float dome = top ? (float) Math.pow(Math.min(1.0F, dist[i] / maxD), 0.7) * 0.7F : 0.0F;
                hgt[i] = thick * (0.45F + 0.55F * body) + dome;
            }
            MeshShape.Builder mb = MeshShape.builder();
            rec = new java.util.ArrayList<>();
            float ox = w / 2.0F, oz = h / 2.0F;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!solid[i]) continue;
                float x0 = (x - ox) * px, x1 = (x + 1 - ox) * px, z0 = (y - oz) * px, z1 = (y + 1 - oz) * px, hy = hgt[i];
                // the face you see: the picture's own pixel (top half), or crumb inside / crust at the rim (bottom)
                int src = i;
                if (!top && dist[i] > 1.5F) src = light.get(rnd.nextInt(nLight))[0];
                float u = ((src % w) + 0.5F) / w, v = ((src / w) + 0.5F) / h;
                quad(mb, x0, hy, z0, x1, hy, z0, x1, hy, z1, x0, hy, z1, u, v, 0, 1, 0);
                quad(mb, x0, 0, z1, x1, 0, z1, x1, 0, z0, x0, 0, z0, u, v, 0, -1, 0);       // underneath
                // the sides, wherever the neighbour is lower (the crust: this pixel's own colour)
                float su = (x + 0.5F) / w, sv = (y + 0.5F) / h;
                side(mb, x0, x1, z0, z0, hy, nb(hgt, solid, w, h, x, y - 1), su, sv, 0, 0, -1);
                side(mb, x1, x0, z1, z1, hy, nb(hgt, solid, w, h, x, y + 1), su, sv, 0, 0, 1);
                side(mb, x0, x0, z1, z0, hy, nb(hgt, solid, w, h, x - 1, y), su, sv, -1, 0, 0);
                side(mb, x1, x1, z0, z1, hy, nb(hgt, solid, w, h, x + 1, y), su, sv, 1, 0, 0);
            }
            lastRec = rec; rec = null; lastSprite = spriteOf(it); if (lastSprite == null) lastSprite = atlasSprite((ResourceLocation) vSprite.invoke(icon));
            if (n != null) n.setShape(mb.build(), (ResourceLocation) vSprite.invoke(icon));
            float maxH = 0.0F; for (float v : hgt) maxH = Math.max(maxH, v);
            com.handsonextras.HO.debug("[HOD-SANDWICH] " + BuiltInRegistries.ITEM.getKey(it) + ": sculpted from its picture (" + (top ? "top" : "bottom") + ", " + w + "x" + h + ")");
            return top ? maxH : thick;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-SANDWICH] sculpting " + BuiltInRegistries.ITEM.getKey(it) + " failed: " + t);
            return 0.0F;
        }
    }

    // ---------------------------------------------------------------- the fillings: flat pieces along the bread
    private static final Item[] pieceBread = new Item[16];
    private static final boolean[] pieceFlat = new boolean[16];
    /** The bread's long axis (angle in its own frame), the middle of it, and its length/width (scene px, unscaled). */
    private static float bAng, bMx, bMz, bLen = 8.0F, bWid = 5.0F;

    private static Object iconOf(Item it) throws Exception {
        if (vIcon == null) sculptReflect();
        Optional<?> oi = (Optional<?>) vIcon.invoke(null, new ItemStack(it));
        return oi.orElse(null);
    }
    private static void sculptReflect() throws Exception {
        Class<?> iv = Class.forName("com.pockyl.handson_delight.client.ItemVoxels");
        Class<?> ic = Class.forName("com.pockyl.handson_delight.client.ItemVoxels$Icon");
        vIcon = iv.getDeclaredMethod("icon", ItemStack.class); vIcon.setAccessible(true);
        vW = ic.getDeclaredMethod("width"); vW.setAccessible(true);
        vH = ic.getDeclaredMethod("height"); vH.setAccessible(true);
        vSolid = ic.getDeclaredMethod("solid", int.class, int.class); vSolid.setAccessible(true);
        vColor = ic.getDeclaredMethod("color", int.class, int.class); vColor.setAccessible(true);
        vSprite = ic.getDeclaredMethod("sprite"); vSprite.setAccessible(true);
    }
    /** {mx, my, angle, length, width} of a picture's solid pixels (pixels; y down), or null. */
    private static float[] axisOf(Object icon, boolean[] solid, int w, int h) {
        double sx = 0, sy = 0; int n = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) { sx += x + 0.5; sy += y + 0.5; n++; }
        if (n < 3) return null;
        double mx = sx / n, my = sy / n, cxx = 0, cyy = 0, cxy = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) {
            double dx = x + 0.5 - mx, dy = y + 0.5 - my; cxx += dx * dx; cyy += dy * dy; cxy += dx * dy;
        }
        double a = 0.5 * Math.atan2(2 * cxy, cxx - cyy), ca = Math.cos(a), sa = Math.sin(a);
        double lo = 1e9, hi = -1e9, lo2 = 1e9, hi2 = -1e9;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) {
            double dx = x + 0.5 - mx, dy = y + 0.5 - my, u = dx * ca + dy * sa, v = -dx * sa + dy * ca;
            lo = Math.min(lo, u); hi = Math.max(hi, u); lo2 = Math.min(lo2, v); hi2 = Math.max(hi2, v);
        }
        return new float[]{(float) mx, (float) my, (float) a, (float) (hi - lo + 1), (float) (hi2 - lo2 + 1)};
    }
    private static boolean[] solidOf(Object icon, int w, int h) throws Exception {
        boolean[] solid = new boolean[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) solid[y * w + x] = (Boolean) vSolid.invoke(icon, x, y);
        return solid;
    }
    /** Measures the bread as the board shows it (the same sizing as {@link #sculpt}). */
    private static void breadShape(Item it, boolean sculpted) {
        bAng = 0.0F; bMx = 0.0F; bMz = 0.0F; bLen = 8.0F; bWid = 5.0F;
        if (!sculpted) return;
        try {
            Object icon = iconOf(it);
            if (icon == null) return;
            int w = (Integer) vW.invoke(icon), h = (Integer) vH.invoke(icon);
            float[] a = axisOf(icon, solidOf(icon, w, h), w, h);
            if (a == null) return;
            float px = 10.0F / Math.max(w, h);
            bMx = (a[0] - w / 2.0F) * px; bMz = (a[1] - h / 2.0F) * px;
            bAng = a[2]; bLen = a[3] * px; bWid = a[4] * px;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    /**
     * Builds a filling as a thin flat piece from its own picture, in the bread's frame: turned so its long side runs
     * along the bread's long side, and set down the middle of the slice (even slots toward one end, odd toward the
     * other). Returns false if it can't be built.
     */
    private static boolean piece(NodeView n, Item it, int slot) {
        try {
            Object icon = iconOf(it);
            if (icon == null) return false;
            int w = (Integer) vW.invoke(icon), h = (Integer) vH.invoke(icon);
            boolean[] solid = solidOf(icon, w, h);
            float[] a = axisOf(icon, solid, w, h);
            if (a == null) return false;
            // size: about half the slice long (two end to end fill it), no wider than the middle band, never
            // bigger than the item would be held
            float sc = Math.min(0.62F * bLen / a[3], 1.15F * bWid / a[4]);
            sc = Math.min(sc, 13.0F / 16.0F);
            double phi = bAng - a[2], cp = Math.cos(phi), sp = Math.sin(phi);
            float off = (slot % 2 == 0 ? -1.0F : 1.0F) * 0.22F * bLen;
            float ox = bMx + (float) Math.cos(bAng) * off, oz = bMz + (float) Math.sin(bAng) * off;
            float t = 0.38F;                                          // thin, like a real slice of meat / leaf
            MeshShape.Builder mb = MeshShape.builder();
            rec = new java.util.ArrayList<>();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                if (!solid[y * w + x]) continue;
                float u = (x + 0.5F) / w, v = (y + 0.5F) / h;
                float[][] c = new float[4][];
                float[][] q = {{x, y}, {x + 1, y}, {x + 1, y + 1}, {x, y + 1}};
                for (int k = 0; k < 4; k++) {
                    double dx = (q[k][0] - a[0]) * sc, dz = (q[k][1] - a[1]) * sc;
                    c[k] = new float[]{(float) (ox + dx * cp - dz * sp), (float) (oz + dx * sp + dz * cp)};
                }
                quad(mb, c[0][0], t, c[0][1], c[1][0], t, c[1][1], c[2][0], t, c[2][1], c[3][0], t, c[3][1], u, v, 0, 1, 0);
                quad(mb, c[3][0], 0, c[3][1], c[2][0], 0, c[2][1], c[1][0], 0, c[1][1], c[0][0], 0, c[0][1], u, v, 0, -1, 0);
                int[][] nbs = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};        // edges 0-1 (up), 1-2 (right), 2-3 (down), 3-0 (left)
                for (int k = 0; k < 4; k++) {
                    int xx = x + nbs[k][0], yy = y + nbs[k][1];
                    if (xx >= 0 && yy >= 0 && xx < w && yy < h && solid[yy * w + xx]) continue;
                    float[] p0 = c[k], p1 = c[(k + 1) % 4];
                    quad(mb, p0[0], t, p0[1], p1[0], t, p1[1], p1[0], 0, p1[1], p0[0], 0, p0[1], u, v, 0, 0, 1);
                }
            }
            lastRec = rec; rec = null; lastSprite = spriteOf(it); if (lastSprite == null) lastSprite = atlasSprite((ResourceLocation) vSprite.invoke(icon));
            n.setShape(mb.build(), (ResourceLocation) vSprite.invoke(icon));
            n.setTint(0xFFFFFFFF);
            return true;
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-SANDWICH] flat piece for " + BuiltInRegistries.ITEM.getKey(it) + " failed: " + e);
            return false;
        }
    }
    private static void relax(float[] d, int w, int h, int x, int y, boolean[] solid) {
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
    private static float nb(float[] hgt, boolean[] solid, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h || !solid[y * w + x]) return 0.0F;
        return hgt[y * w + x];
    }
    private static int lum(int c) { return ((c >> 16) & 0xFF) * 3 + ((c >> 8) & 0xFF) * 6 + (c & 0xFF); }
    private static void side(MeshShape.Builder mb, float xa, float xb, float za, float zb, float top, float low,
                             float u, float v, float nx, float ny, float nz) {
        if (low >= top - 1.0e-3F) return;
        quad(mb, xa, top, za, xb, top, zb, xb, low, zb, xa, low, za, u, v, nx, ny, nz);
    }
    /** One face, both ways round (so it shows whichever way the renderer culls). */
    private static void quad(MeshShape.Builder mb, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, float u, float v, float nx, float ny, float nz) {
        if (rec != null) rec.add(new float[]{ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, u, v, nx, ny, nz});
        mb.corner(ax, ay, az, u, v, nx, ny, nz).corner(bx, by, bz, u, v, nx, ny, nz).corner(cx, cy, cz, u, v, nx, ny, nz).corner(dx, dy, dz, u, v, nx, ny, nz);
        mb.corner(dx, dy, dz, u, v, -nx, -ny, -nz).corner(cx, cy, cz, u, v, -nx, -ny, -nz).corner(bx, by, bz, u, v, -nx, -ny, -nz).corner(ax, ay, az, u, v, -nx, -ny, -nz);
    }

    /** Which hand-made 3D bread a bread gets (by what it is), and how thick it is (model px): a slice of
     *  sandwich bread, toast, a bun (flat cut half below, domed with sesame on top), a bagel (a ring), a croissant
     *  (a crescent), a flatbread, a slab (brioche, ciabatta, focaccia), or Minecraft's bread (a little split loaf). */
    static String[] modelFor(Item it, boolean top) {
        String n = "";
        try { ResourceLocation k = BuiltInRegistries.ITEM.getKey(it); n = k == null ? "" : k.toString(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        String p = n.contains(":") ? n.substring(n.indexOf(':') + 1) : n;
        if (n.equals("minecraft:bread")) return top ? new String[]{"loaf_top", "3.4"} : new String[]{"loaf", "2.0"};
        if (p.contains("bagel")) return top ? new String[]{"bagel_top", "2.6"} : new String[]{"bagel", "2.2"};
        if (p.contains("croissant")) return new String[]{"croissant", "2.8"};
        if (p.contains("pita") || p.contains("naan") || p.contains("flatbread") || p.contains("flat_bread")) return new String[]{"flat", "0.9"};
        if (p.contains("brioche") || p.contains("ciabatta") || p.contains("focaccia")) return top ? new String[]{"slab_top", "2.4"} : new String[]{"slab", "2.05"};
        if (p.equals("bun") || p.contains("_bun") || p.contains("bun_")) return top ? new String[]{"bun_top", "3.5"} : new String[]{"bun_bottom", "2.0"};
        if (p.contains("toast")) return new String[]{"toast", "1.72"};
        return top ? new String[]{"slice_top", "1.72"} : new String[]{"slice", "1.72"};
    }

    private static void clear(StationView s) {
        lastHeld = null; boardNow.clear();
        waitGrab = false; anim = false; hideAll = false; topLift = 0.0F; popT = 0.0F; crumbs.clear(); botQ = null; topQ = null; handQ = null; handItem = null; java.util.Arrays.fill(fillQ, null);
        on = false; made = false; held = false; delivering = false; fillN = 0; topBread = false; cs = 1.0F; botSet = false; topSet = false; topItem = null;
        java.util.Arrays.fill(fill, null);
        java.util.Arrays.fill(shownFill, null); java.util.Arrays.fill(shownFill2, null); java.util.Arrays.fill(pieceBread, null);
        if (s == null) return;
        s.node("bb_sw_bot").ifPresent(n -> n.setVisible(false));
        s.node("bb_sw_top").ifPresent(n -> n.setVisible(false));
        for (int i = 0; i < F; i++) { s.node("bb_sw_f" + i).ifPresent(n -> n.setVisible(false)); s.node("bb_sw_g" + i).ifPresent(n -> n.setVisible(false)); }
    }

    /** (BoardHint) the last step's hint, once the sandwich is made and waiting on the board; else null. */
    private static long waitingAt;
    private static final java.util.List<net.minecraft.world.item.Item> boardNow = new java.util.ArrayList<>();
    /** A whole sandwich on the board (its last piece not the top slice): the server waits for your click to make it. */
    static boolean readyToSlam() {
        if (made || boardNow.size() < 2) return false;
        if (isBread(new ItemStack(boardNow.get(boardNow.size() - 1)))) return false;
        return com.handsonextras.Recipes.sandwichComplete(boardNow);
    }
    /** (HandCursor, a click on the board) the waiting sandwich: made now. */
    static boolean slamClick(StationView s) {
        if (!readyToSlam()) return false;
        // only a click on the sandwich itself: not on the bag or your inventory, and not while you're carrying something
        // (an ingredient you want to put back)
        try {
            if (HandCursor.overBag(s)) return false;
            var me = net.minecraft.client.Minecraft.getInstance().player;
            if (me != null && !me.containerMenu.getCarried().isEmpty()) return false;
            float[] sc = HandCursor.screenOfScene(s, cx, (cy + topY) / 2.0F, cz);
            if (sc == null) return false;
            float d = (float) Math.hypot(HandCursor.mouseGX - sc[0], HandCursor.mouseGY - sc[1]);
            if (d > Math.max(40.0F, HandCursor.guiH * 0.25F)) return false;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
        try { s.sendAction("hox_slam", new net.minecraft.nbt.CompoundTag()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return true;
    }
    static String finishHint() {
        if (!made && readyToSlam()) return Tr.t("sandwich.finish");
        if (made || System.nanoTime() - waitingAt > 250_000_000L || boardNow.isEmpty()) return null;
        // only when the recipe wants nothing more but the top slice (not while a filling or a sauce is still to come)
        if (readyToSlam()) return Tr.t("sandwich.finish");
        return com.handsonextras.Recipes.onlyTopLeft(boardNow, it -> isBread(new ItemStack(it))) ? Tr.t("sandwich.top") : null;
    }

    // ---------------------------------------------------------------- carrying it
    /** A press on the board: on the made sandwich, it's picked up (the press is ours). */
    static boolean grab(StationView s) {
        try {
            if (on && anim && !held && !delivering) {                     // still being made (your arm's still at it): the click waits, and takes hold once it's done
                waitGrab = true; return true;
            }
            if (!on || !made || held || delivering || anim) return false;
            if (HandCursor.overBag(s)) return false;
            float[] sc = HandCursor.screenOfScene(s, cx, (cy + topY) / 2.0F, cz);
            if (sc == null) return false;
            float d = (float) Math.hypot(HandCursor.mouseGX - sc[0], HandCursor.mouseGY - sc[1]);
            if (d > Math.max(45.0F, HandCursor.guiH * 0.4F)) return false;   // (a made sandwich is all there is on the board: a click anywhere near it takes hold of it, so the press never falls through to a plain take straight into your inventory)
            held = true; grabAt = System.nanoTime(); grabX = HandCursor.mouseGX; grabY = HandCursor.mouseGY;
            HandCursor.playPickup(s);
            com.handsonextras.HO.debug("[HOD-SANDWICH] picked up");
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static void move(StationView s, float dt) {
        if (delivering) {
            delT = Math.min(1.0F, delT + dt / 0.38F);
            float e = delT * delT * (3 - 2 * delT);
            cx = fromX + (toX - fromX) * e; cz = fromZ + (toZ - fromZ) * e;
            cy = fromY + (toY - fromY) * e + (float) Math.sin(delT * Math.PI) * 2.0F;
            cs = Math.max(0.0F, 1.0F - e * e);
            if (delT >= 1.0F) { delivering = false; clear(s); }
            return;
        }
        if (!held) return;
        boolean down = false;
        try {
            long win = Minecraft.getInstance().getWindow().getWindow();
            down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == 1 || org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 1) == 1;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        boolean carried = System.nanoTime() - grabAt > 200_000_000L && Math.hypot(HandCursor.mouseGX - grabX, HandCursor.mouseGY - grabY) > 20.0F;
        int[] bag = HandCursor.bagTarget();
        boolean nearBag = bag != null && Math.hypot(HandCursor.mouseGX - bag[0], HandCursor.mouseGY - bag[1]) < HandCursor.guiH * 0.12F;
        boolean overBag = carried && (com.handsonextras.Config.useBag() ? (HandCursor.overBag(s) || nearBag)
                                                         : HandCursor.mouseGY > HandCursor.guiH * 0.82F);   // (bag off: dragged down onto Hands-On's item strip)
        overBagT = overBag ? overBagT + dt : 0.0F;
        if (!down || overBagT > 0.25F) {
            held = false;
            if (overBag) {                                           // into the bag
                s.sendAction("take", new CompoundTag());
                delivering = true; delT = 0.0F;
                fromX = cx; fromY = cy; fromZ = cz;
                Optional<Vector3f> to = Optional.empty();
                try { if (bag != null && HandCursor.guiW > 0) to = s.screenOn(bag[0] / HandCursor.guiW, bag[1] / HandCursor.guiH, cy + 4.0F); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                Vector3f tv = to.orElse(new Vector3f(cx + 6.0F, cy, cz + 2.0F));
                toX = tv.x; toY = tv.y; toZ = tv.z;
                HandCursor.playPickup(s);
                com.handsonextras.HO.debug("[HOD-SANDWICH] put in the bag");
                return;
            }
            // put down: where you let go, if it's on the board; else back where it was
            boolean onBoard = cx > 1.5F && cx < 12.5F && cz > 1.5F && cz < 14.5F;
            if (onBoard) { hx = cx; hz = cz; }
            cy = hy;
            HandCursor.playPickup(s);
            return;
        }
        Optional<Vector3f> c = s.cursorOn(hy + 4.0F);
        if (c.isPresent()) {
            float a = 1.0F - (float) Math.exp(-dt * 18.0F);
            cx += (c.get().x - cx) * a; cz += (c.get().z - cz) * a; cy += (hy + 4.0F - cy) * a;
        }
    }

    private static final java.util.Map<Item, Integer> colourCache = new java.util.HashMap<>();
    private static java.lang.reflect.Method mFoodColour;
    /** (once per item: this used to be worked out again every frame) */
    private static int colourOf(ItemStack s) {
        return colourCache.computeIfAbsent(s.getItem(), k -> colourOfNow(s));
    }
    private static int colourOfNow(ItemStack s) {
        try {
            if (mFoodColour == null) {
                mFoodColour = Class.forName("com.pockyl.handson_delight.client.FoodColors").getDeclaredMethod("of", ItemStack.class);
                mFoodColour.setAccessible(true);
            }
            int c = (Integer) mFoodColour.invoke(null, s) & 0xFFFFFF;
            // a touch lighter, so the crumb reads as crumb
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            r = Math.min(255, r + (255 - r) / 4); g = Math.min(255, g + (255 - g) / 4); b = Math.min(255, b + (255 - b) / 4);
            return (r << 16) | (g << 8) | b;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return 0xD8A860; }
    }


    // ---------------------------------------------------------------- the finishing move
    // While you build, your LEFT arm waits at the side of the screen with the top slice in its fist (breathing and
    // swaying, like the stick). When the last thing's on it winds right back and smacks the slice down (crumbs fly,
    // the sandwich jumps), then takes the sandwich in its fist -- held like the stick -- brings it up in front of your
    // face for one long sniff, puts it back down, and lowers out of sight. Your right hand stays yours throughout.
    private static boolean waitGrab;
    private static boolean anim, slapped, sniffed, grabbedSnd, putSnd, hideAll;
    private static float animT, topLift, topDX, topDZ, sliceRestY = Float.NaN;
    private static final float swYaw = 17.0F;
    private static float popT, lhLast;
    private static long lhNs, frameNs;
    private static final long T0 = System.nanoTime();
    private static ItemStack dishStack = ItemStack.EMPTY;
    private static final float T_LOWER = 0.5F;   // (after the smack, how long your arm takes to go)
    private static final float T_WIND = 0.45F, T_SMACK = 0.57F, T_SETTLE = 0.85F, T_GRAB = 1.05F, T_FACE = 1.8F,
            T_SNIFF_END = 3.2F, T_DOWN = 3.7F, T_OUT = 4.15F;
    private static final java.util.List<float[]> crumbs = new java.util.ArrayList<>();   // x, y, vx, vy, age, life, size, colour
    private static long crumbNs;

    private static void startAnim(StationView s) {
        anim = true; animT = 0.0F; mapWarm = false; boardMap = null; slapped = false; sniffed = false; grabbedSnd = false; putSnd = false; hideAll = false;
        topLift = 0.0F; cx = hx; cy = hy; cz = hz; cs = 1.0F;
    }

    /** (frame) the move's timing on the board: the slice landing, the jump, the sounds, the sandwich off the board while it's in your hand. */
    private static void animate(StationView s, float dt) {
        animT += dt;
        float t = animT;
        if (t >= T_SMACK && t < T_SETTLE) {                          // squashed flat, a bounce
            float k = (t - T_SMACK) / (T_SETTLE - T_SMACK);
            topLift = -1.0F * (float) Math.sin(k * Math.PI * 2.5) * (1.0F - k);
        } else topLift = 0.0F;
        if (!slapped && t >= T_SMACK) {
            slapped = true;
            sfx(s, "entity.slime.squish_small", 1.6F, 1.2F);
            sfx(s, "entity.player.attack.strong", 1.1F, 1.25F);
            sfx(s, "block.wool.place", 1.2F, 0.7F);
            spawnCrumbs(s);
        }
        float shake = t >= T_SMACK && t < T_SMACK + 0.3F ? (1.0F - (t - T_SMACK) / 0.3F) : 0.0F;
        cx = hx + shake * 0.35F * (float) Math.sin(t * 90.0);
        cy = hy + shake * 0.5F * (float) Math.abs(Math.sin(t * 40.0));
        cz = hz; cs = 1.0F;
        hideAll = false;                                              // (no more picking it up to sniff: it stays on the board)
        if (t >= T_SETTLE + T_LOWER) {
            anim = false; topLift = 0.0F; cx = hx; cy = hy; cz = hz;
            if (waitGrab) {                                               // clicked while it was being made: still holding the mouse? it's in your hand now
                waitGrab = false;
                boolean down = false;
                try { long win = Minecraft.getInstance().getWindow().getWindow(); down = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 0) == 1 || org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, 1) == 1; } catch (Throwable ignored) { }
                if (down && made && !held && !delivering) { held = true; grabAt = System.nanoTime(); grabX = HandCursor.mouseGX; grabY = HandCursor.mouseGY; }
            }
        }
    }

    /** (HandCursor) your left arm: waiting with the top slice, or doing the move (behind your right arm). */
    static void drawLeft(net.minecraft.client.gui.GuiGraphics g, Minecraft mc) {
        StationView s = st;
        if (s == null || !on || System.nanoTime() - frameNs > 400_000_000L) return;
        try { if (BoardStick.active()) return; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        boolean idle = !made && !anim;
        if (!idle && !anim) return;
        if (held || delivering) return;
        long now = System.nanoTime();
        float dt = lhNs == 0L ? 0.016F : Math.min(0.1F, (now - lhNs) / 1.0e9F);
        lhNs = now;
        float W = g.guiWidth(), H = g.guiHeight();
        popT = Math.min(1.0F, popT + dt / 0.5F);
        // idle: where the stick's held, breathing and swaying
        float clk = (now - T0) / 1.0e9F;
        float bob = (float) Math.sin(clk * 2.1F) * H * 0.007F + (float) Math.sin(clk * 0.7F + 1.3F) * H * 0.004F;
        float sway = (float) Math.sin(clk * 1.25F) * 2.2F + (float) Math.sin(clk * 0.45F + 0.6F) * 1.2F;
        float ix = W * 0.309F, iy = H * 0.767F + bob + (1.0F - easeOut(popT)) * H * 0.5F;
        float bs = H * 0.42F;                                          // the slice, big in your hand
        ItemStack slice = new ItemStack(topItem != null ? topItem : bread);
        float swayR = (float) Math.toRadians(sway) * 0.5F;
        if (idle && (HandCursor.bottleOut() || System.nanoTime() - HandCursor.leftOtherAt < 150_000_000L)) { popT = 0.0F; return; }   // (a bottle out, or your left arm doing something else: no second arm; it comes back up after)   // (your left arm's doing something else: no second arm; it comes back up after)
        if (idle) {
            waitingAt = System.nanoTime();                                   // (the top slice waiting in your hand: the last step's hint)
            // held by its left end: the slice runs out to the right of your fist, level, its face to you
            boolean d3 = draw3D(g, false, ix + bs * SL_X, iy + bs * SL_Y, bs, SL_R + sway, 300.0F);
            if (!d3) drawItem(g, slice, ix + bs * SL_X, iy + bs * SL_Y, bs, SL_R + sway, 150.0F);
            if (!saidIdle) {
                saidIdle = true;
                com.handsonextras.HO.debug("[HOD-SANDWICH] left hand: bread " + BuiltInRegistries.ITEM.getKey(bread) + ", top " + (topItem == null ? "-" : BuiltInRegistries.ITEM.getKey(topItem))
                        + ", slice " + BuiltInRegistries.ITEM.getKey(slice.getItem()) + ", drawn " + (d3 ? "3D" : "flat") + ", size " + bs + ", scale " + (bs / Math.max(1.0F, bLen)));
            }
            HandCursor.sandwichLeft = true;
            try { HandCursor.leftArm(g, mc, ix, iy, swayR, 1.0F); } finally { HandCursor.sandwichLeft = false; }
            return;
        }
        float t = animT;
        float restYs = Float.isNaN(sliceRestY) ? hy + 2.0F : sliceRestY + 0.6F;
        float[] rest = HandCursor.screenOfScene(s, hx, restYs, hz);
        if (rest == null) rest = new float[]{W * 0.5F, H * 0.6F};
        float[] mid = HandCursor.screenOfScene(s, hx, (hy + topY) * 0.5F, hz);
        if (mid == null) mid = rest;
        // the sandwich's size on screen (so it's the same size the moment it's in your hand)
        float s0 = bs;
        if (t0Map() && boardMap == null) computeBoardMap(s);           // the board's view of it, taken once it's settled
        if (t0Map() && boardMap != null) {
            float lxx = (float) Math.cos(bAng), lzz = (float) Math.sin(bAng);
            s0 = Math.max(H * 0.05F, (float) Math.hypot(boardMap[2] * lxx + boardMap[6] * lzz, boardMap[3] * lxx + boardMap[7] * lzz) * bLen);
            float mY = (topYOff + 1.5F) * 0.5F;
            mid = new float[]{boardMap[0] + boardMap[4] * mY, boardMap[1] + boardMap[5] * mY};   // its middle, exactly
        } else {
            float[] e0 = HandCursor.screenOfScene(s, hx - 4.0F, hy, hz), e1 = HandCursor.screenOfScene(s, hx + 4.0F, hy, hz);
            if (e0 != null && e1 != null) s0 = Math.max(H * 0.1F, (float) Math.hypot(e1[0] - e0[0], e1[1] - e0[1]) * (bLen / 8.0F));
        }
        float impX = rest[0] - bs * SL_X, impY = rest[1] - bs * SL_Y;     // the slice right over its place
        float windX = rest[0] - W * 0.22F, windY = Math.max(H * 0.10F, rest[1] - H * 0.45F);
        float grabX = mid[0] - s0 * 0.12F, grabY = mid[1] + s0 * 0.30F;     // the sandwich in your fist
        float fx, fy, tw = 0.0F, grip = 1.0F;
        ItemStack inHand = ItemStack.EMPTY;
        float itemSize = bs, itemRot = 0.0F, offX = SL_X, offY = SL_Y;
        blendK = 1.0F;
        holdTilt = Float.NaN;
        if (t < T_WIND) {                                              // wind right back, up and out to the left
            float k = easeOut(t / T_WIND);
            fx = ix + (windX - ix) * k; fy = iy + (windY - iy) * k; tw = -0.55F * k; inHand = slice; itemRot = SL_R + 35.0F * k;
        } else if (t < T_SMACK) {                                      // and down hard, faster and faster
            float k = (t - T_WIND) / (T_SMACK - T_WIND); k = k * k * k;
            fx = windX + (impX - windX) * k; fy = windY + (impY - windY) * k; tw = -0.55F + 0.85F * k; inHand = slice; itemRot = (SL_R + 35.0F) * (1.0F - k);
        } else if (t < T_SETTLE) {                                     // flat hand on it (the slice is the board's now)
            float k = (t - T_SMACK) / (T_SETTLE - T_SMACK);
            fx = rest[0] - W * 0.02F; fy = rest[1] + H * 0.02F + topLift * 2.0F; tw = 0.3F * (1.0F - k); grip = 0.1F;
        } else {                                                       // and your arm lowers away (no sniff any more)
            float k = smooth((t - T_SETTLE) / T_LOWER);
            float ax = rest[0] - W * 0.02F, ay = rest[1] + H * 0.02F;
            float shX = W * 0.08F, shY = H + 30.0F;                    // (the left shoulder: back along the arm, never flipping)
            float ox = shX + (ax - shX) * 0.04F, oy = shY + (ay - shY) * 0.04F;
            fx = ax + (ox - ax) * k; fy = ay + (oy - ay) * k; grip = 0.1F + 0.5F * k;
        }
        if (!inHand.isEmpty()) {
            boolean whole = inHand == dishStack;
            float px = fx + itemSize * offX, py = fy + itemSize * offY;
            if (!draw3D(g, whole, px, py, itemSize, itemRot, 300.0F))
                drawItem(g, inHand, px, py, itemSize, whole ? 0.0F : itemRot, 150.0F);
        }
        HandCursor.sandwichLeft = true;
        try { HandCursor.leftArm(g, mc, fx, fy, tw, grip); } finally { HandCursor.sandwichLeft = false; }
    }

    private static void drawItem(net.minecraft.client.gui.GuiGraphics g, ItemStack it, float x, float y, float size, float rotDeg, float z) {
        com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(new org.joml.Quaternionf().rotationZ((float) Math.toRadians(rotDeg)));
        ps.scale(size / 16.0F, size / 16.0F, 1.0F);
        ps.translate(-8.0F, -8.0F, 0.0F);
        g.renderItem(it, 0, 0);
        ps.popPose();
    }
    private static float easeOut(float t) { t = Math.max(0.0F, Math.min(1.0F, t)); return 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t); }

    private static void spawnCrumbs(StationView s) {
        float[] o = HandCursor.screenOfScene(s, hx, topY, hz);
        if (o == null) return;
        java.util.Random r = new java.util.Random();
        int base = breadColor;
        float sz = Math.max(1.0F, HandCursor.guiH / 160.0F);
        for (int i = 0; i < 46; i++) {
            double a = Math.PI + r.nextDouble() * Math.PI;                    // out and up (gui y is down)
            float sp = 70.0F + r.nextFloat() * 220.0F;
            int c = shade(base, i % 3 == 0 ? 0.62F : i % 3 == 1 ? 1.0F : 1.18F);
            crumbs.add(new float[]{o[0] + (r.nextFloat() - 0.5F) * 30.0F, o[1] + (r.nextFloat() - 0.5F) * 8.0F,
                    (float) Math.cos(a) * sp * 1.4F, (float) Math.sin(a) * sp - 60.0F, 0.0F, 0.5F + r.nextFloat() * 0.5F,
                    sz * (r.nextFloat() < 0.3F ? 2.0F : 1.0F), Float.intBitsToFloat(c)});
        }
        crumbNs = System.nanoTime();
    }
    private static int shade(int c, float k) {
        int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * k)), g = Math.min(255, Math.round(((c >> 8) & 0xFF) * k)), b = Math.min(255, Math.round((c & 0xFF) * k));
        return (r << 16) | (g << 8) | b;
    }

    /** (HandCursor) the flying crumbs, under the arms. */
    static void drawCrumbs(net.minecraft.client.gui.GuiGraphics g) {
        if (crumbs.isEmpty()) return;
        long now = System.nanoTime();
        float dt = Math.min(0.05F, (now - crumbNs) / 1.0e9F);
        crumbNs = now;
        com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 340.0F);
        for (java.util.Iterator<float[]> it = crumbs.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            c[4] += dt;
            if (c[4] >= c[5]) { it.remove(); continue; }
            c[3] += 520.0F * dt;
            c[0] += c[2] * dt; c[1] += c[3] * dt;
            c[2] *= (float) Math.exp(-dt * 1.5);
            float a = 1.0F - Math.max(0.0F, (c[4] - c[5] * 0.6F) / (c[5] * 0.4F));
            int col = (Math.round(a * 255.0F) << 24) | (Float.floatToRawIntBits(c[7]) & 0xFFFFFF);
            int x = Math.round(c[0]), y = Math.round(c[1]), w = Math.max(1, Math.round(c[6]));
            g.fill(x, y, x + w, y + w, col);
        }
        ps.popPose();
    }


    private static float smooth(float t) { t = Math.max(0.0F, Math.min(1.0F, t)); return t * t * (3.0F - 2.0F * t); }
    private static void sfx(StationView s, String id, float vol, float pitch) {
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(com.handsonextras.HO.rl("minecraft", id));
            s.playSound(e, null, Math.max(0.03F, vol * 0.55F), pitch * (0.95F + (float) Math.random() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }


    // ---------------------------------------------------------------- the 3D bread and sandwich in your hand
    // The same 3D shapes the board shows (recorded as they're built), drawn on the screen in your fist.
    private static java.util.List<float[]> rec, lastRec, botQ, topQ, handQ;
    private static Object lastSprite, botSpr, topSpr, handSpr;
    private static Item handItem;
    private static final java.util.List<float[]>[] fillQ = new java.util.List[F];
    private static final Object[] fillSpr = new Object[F];
    private static final float[] fillY = new float[F];
    private static float topYOff = 2.0F;
    private static java.lang.reflect.Method mFlat, mU0, mU1, mV0, mV1;

    /** The item's picture on the texture sheet (what the 3D shapes are painted with). */
    /** A texture by name, from the block atlas (the one the board draws the bread with). */
    private static Object atlasSprite(ResourceLocation id) {
        if (id == null) return null;
        try {
            Object mc = Minecraft.getInstance();
            java.lang.reflect.Method m = null;
            for (java.lang.reflect.Method k : mc.getClass().getMethods()) if (k.getName().equals("getTextureAtlas")) { m = k; break; }
            @SuppressWarnings("unchecked")
            java.util.function.Function<ResourceLocation, Object> fn = (java.util.function.Function<ResourceLocation, Object>)
                    m.invoke(mc, com.handsonextras.HO.rl("minecraft", "textures/atlas/blocks.png"));
            return fn.apply(id);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    private static Object spriteOf(Item it) {
        try {
            if (mFlat == null) {
                mFlat = Class.forName("com.pockyl.handson_delight.client.ItemVoxels").getDeclaredMethod("flatTexture", Item.class);
                mFlat.setAccessible(true);
            }
            return mFlat.invoke(null, it);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    /** The top slice for your hand (built once per bread, not on the board). */
    private static long handTriedAt;
    private static boolean saidIdle;
    private static boolean saidHand;
    private static boolean handSlice() {
        Item it = topItem != null ? topItem : bread;
        if (it == null) return false;
        if (handItem == it && (handQ != null || System.nanoTime() - handTriedAt < 1_000_000_000L)) return handQ != null;   // (failed: try again in a second)
        handItem = it; handQ = null; handTriedAt = System.nanoTime();
        float th = sculpt(null, it, true);
        if (th > 0.0F && lastRec != null && lastSprite != null) { handQ = lastRec; handSpr = lastSprite; }
        if (!saidHand) {
            saidHand = true;
            com.handsonextras.HO.debug("[HOD-SANDWICH] hand slice " + BuiltInRegistries.ITEM.getKey(it) + ": thickness " + th + ", faces "
                    + (handQ == null ? "none" : handQ.size()) + ", picture " + handSpr + ", bread length " + bLen);
        }
        return handQ != null;
    }

    /**
     * Draws recorded shapes on the screen: turned (yaw, then tipped toward you by tilt, then rolled), scaled S gui px
     * per board px, centred at (x, y), lifted by dy board px, at depth z.
     */
    private static void drawMesh(net.minecraft.client.gui.GuiGraphics g, com.mojang.blaze3d.vertex.VertexConsumer vc, org.joml.Matrix4f pose,
                                 java.util.List<float[]> q, Object sprite, float x, float y, float z, float S, float dy,
                                 float yaw, float tilt, float roll, float bDy) throws Exception {
        float[] bm = useMap ? boardMap : null;
        if (q == null || sprite == null) return;
        if (mU0 == null) {
            Class<?> sc = sprite.getClass();
            mU0 = find(sc, "getU0"); mU1 = find(sc, "getU1"); mV0 = find(sc, "getV0"); mV1 = find(sc, "getV1");
        }
        float u0 = (Float) mU0.invoke(sprite), u1 = (Float) mU1.invoke(sprite), v0 = (Float) mV0.invoke(sprite), v1 = (Float) mV1.invoke(sprite);
        float cyw = (float) Math.cos(yaw), syw = (float) Math.sin(yaw), ct = (float) Math.cos(tilt), st2 = (float) Math.sin(tilt);
        float cr = (float) Math.cos(roll), sr = (float) Math.sin(roll);
        float[] o = new float[3];
        for (float[] f : q) {
            float U = u0 + (u1 - u0) * f[12], V = v0 + (v1 - v0) * f[13];
            float[] n = turn(f[14], f[15], f[16], cyw, syw, ct, st2, cr, sr);
            float n0 = n[0], n1 = n[1], n2 = n[2];
            float nl = (float) Math.sqrt(n0 * n0 + n1 * n1 + n2 * n2); if (nl < 1e-5F) nl = 1.0F;
            n0 /= nl; n1 /= nl; n2 /= nl;
            org.joml.Vector3f[] vs = VS;
            for (int k = 0; k < 4; k++) {
                float[] p = turn(f[k * 3], f[k * 3 + 1] + dy, f[k * 3 + 2], cyw, syw, ct, st2, cr, sr);
                float gx = x + p[0] * S, gy = y - p[1] * S, gz = z + p[2] * S * 0.12F;   // (depth squeezed: it stays under your hand)
                if (bm != null) {                                    // seen just as the board shows it: only moved, grown and turned on the screen
                    float lx = f[k * 3], ly = f[k * 3 + 1] + bDy - mapMidY, lz = f[k * 3 + 2];
                    float sx = bm[2] * lx + bm[4] * ly + bm[6] * lz, sy = bm[3] * lx + bm[5] * ly + bm[7] * lz;
                    gx = x + (sx * mapCos - sy * mapSin) * mapScale;
                    gy = y + (sx * mapSin + sy * mapCos) * mapScale;
                    gz = z + (bm[8] * lx + bm[9] * ly + bm[10] * lz) * bm[11] * mapScale * 0.12F;
                }
                vs[k].set(gx, gy, gz);
                if (pose != null) pose.transformPosition(vs[k]);
            }
            // both ways round: the screen flips it, so one way alone would be thrown away as facing off
            for (int k = 0; k < 4; k++)
                com.handsonextras.HO.vtx(vc, vs[k].x, vs[k].y, vs[k].z, 1.0F, 1.0F, 1.0F, 1.0F, U, V, 655360, 0xF000F0, n0, -n1, n2);
            for (int k = 3; k >= 0; k--)
                com.handsonextras.HO.vtx(vc, vs[k].x, vs[k].y, vs[k].z, 1.0F, 1.0F, 1.0F, 1.0F, U, V, 655360, 0xF000F0, n0, -n1, n2);   // (lit as its outside, either way)
        }
    }
    private static java.lang.reflect.Method find(Class<?> c, String name) throws Exception {
        for (Class<?> k = c; k != null; k = k.getSuperclass())
            for (java.lang.reflect.Method m : k.getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == 0) { m.setAccessible(true); return m; }
        throw new NoSuchMethodException(name);
    }
    /** yaw about up, then tipped toward you (up leans to the screen), then rolled in the screen; y up, z toward you. */
    private static final float[] TURN = new float[3];
    private static final org.joml.Vector3f[] VS = {new org.joml.Vector3f(), new org.joml.Vector3f(), new org.joml.Vector3f(), new org.joml.Vector3f()};
    /** (returns the same array every call: use it before the next) */
    private static float[] turn(float x, float y, float z, float cyw, float syw, float ct, float st2, float cr, float sr) {
        float x1 = x * cyw + z * syw, z1 = -x * syw + z * cyw;
        float y2 = y * ct - z1 * st2, z2 = y * st2 + z1 * ct;
        TURN[0] = x1 * cr - y2 * sr; TURN[1] = x1 * sr + y2 * cr; TURN[2] = z2;
        return TURN;
    }

    /**
     * Your fist's 3D: the top slice (whole = false) or the whole sandwich (whole = true), its middle at (x, y), as
     * long as size gui px. Returns false if the 3D isn't there (then the item's picture is drawn instead).
     */
    private static boolean draw3D(net.minecraft.client.gui.GuiGraphics g, boolean whole, float x, float y, float size, float rollDeg, float z) {
        try {
            if (whole ? botQ == null : !handSlice()) return false;
            float S = size / Math.max(1.0F, bLen);
            float yaw = bAng, tilt = (float) Math.toRadians(whole ? (Float.isNaN(holdTilt) ? 38.0F : holdTilt) : 58.0F), roll = (float) Math.toRadians(-rollDeg);
            com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
            org.joml.Matrix4f pose = ps.last().pose();
            net.minecraft.client.renderer.MultiBufferSource buf = g.bufferSource();
            com.mojang.blaze3d.vertex.VertexConsumer vc = Shade.wrapOne(buf.getBuffer(net.minecraft.client.renderer.Sheets.solidBlockSheet()));   // (shaded our own way)   // solid (nothing see-through)
            Shade.lights();
            if (whole) {
                float mid = (topYOff + 1.5F) * 0.5F;                   // centre it on the middle of the stack
                useMap = boardMap != null;
                drawMesh(g, vc, pose, botQ, botSpr, x, y, z, S, -mid, yaw, tilt, roll, 0.0F);
                for (int i = 0; i < F; i++) if (i < fillN && fillQ[i] != null) drawMesh(g, vc, pose, fillQ[i], fillSpr[i], x, y, z, S, fillY[i] - mid, yaw, tilt, roll, fillY[i]);
                if (topQ != null) drawMesh(g, vc, pose, topQ, topSpr, x, y, z, S, topYOff - mid, yaw, tilt, roll, topYOff);
                useMap = false;
            } else {
                float keep = blendK; blendK = 1.0F;
                try { drawMesh(g, vc, pose, handQ, handSpr, x, y, z, S, -0.8F, yaw, tilt, roll, 0.0F); } finally { blendK = keep; }
            }
            g.flush();
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();   // (the game's own lights back)
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!said3D) { said3D = true; com.handsonextras.HO.warn("[HOD-SANDWICH] 3D in the hand failed: " + t); }
            return false;
        }
    }
    private static boolean said3D;
    static final float T_LIFT = 0.5F;   // (how long the hand takes to lift it off the board into its hold)
    private static float blendK = 1.0F;
    private static boolean useMap;
    private static boolean t0Map() { return animT >= T_SETTLE; }
    private static float mapMidY, mapCos = 1.0F, mapSin, mapScale = 1.0F;
    /** screen = o + a*x + b*y + c*z for a point (x, y, z) of the sandwich as it sits on the board, and its depth toward you. */
    private static float[] boardMap;
    private static boolean mapWarm;

    private static void computeBoardMap(StationView s) {
        float W = HandCursor.guiW, H = HandCursor.guiH;
        double a = Math.toRadians(swYaw);
        float c = (float) Math.cos(a), sn = (float) Math.sin(a), L = 4.0F;
        float[] o = null, px = null, py = null, pz = null;
        for (int it = 0; it < (mapWarm ? 1 : 4); it++) {           // (the screen guesses settle in on the first go)
            o = HandCursor.screenOfSceneKey(s, "swO", hx, hy, hz);
            px = HandCursor.screenOfSceneKey(s, "swX", hx + c * L, hy, hz - sn * L);
            py = HandCursor.screenOfSceneKey(s, "swY", hx, hy + L, hz);
            pz = HandCursor.screenOfSceneKey(s, "swZ", hx + sn * L, hy, hz + c * L);
        }
        mapWarm = true;
        if (o == null || px == null || py == null || pz == null || W <= 0) { boardMap = null; return; }
        // which way is toward you (for what's in front of what)
        float dX = 0.0F, dY = 1.0F, dZ = 0.0F;
        try {
            Optional<Vector3f> lo = s.screenOn(o[0] / W, o[1] / H, hy), hi = s.screenOn(o[0] / W, o[1] / H, hy + 6.0F);
            if (lo.isPresent() && hi.isPresent()) {
                float vx = hi.get().x - lo.get().x, vy = hi.get().y - lo.get().y, vz = hi.get().z - lo.get().z;
                float l = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
                if (l > 1e-4F) { vx /= l; vy /= l; vz /= l; }
                dX = c * vx - sn * vz; dY = vy; dZ = sn * vx + c * vz;      // along the sandwich's own sides
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        float ax = (px[0] - o[0]) / L, ay = (px[1] - o[1]) / L;
        boardMap = new float[]{o[0], o[1], ax, ay, (py[0] - o[0]) / L, (py[1] - o[1]) / L, (pz[0] - o[0]) / L, (pz[1] - o[1]) / L,
                dX, dY, dZ, (float) Math.hypot(ax, ay)};
    }
    private static float holdTilt = Float.NaN;
    private static final float SL_X = 0.36F, SL_Y = 0.02F, SL_R = -14.0F;   // (and its turn: a little to the left)     // the slice's middle from your fist (its sizes)

    static boolean active() { return on; }
}
