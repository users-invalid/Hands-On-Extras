package com.handsonextras.client;

import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Juice on the cutting board. Cutting something juicy (melon, tomato, berries, citrus...) leaves a splash of its juice
 * on the board where the knife went in. It soaks in and fades away within a few seconds. Each board keeps its own stains. (Drawn with the board's hox_stain_* nodes: see the cutting_board patch.)
 */
public final class BoardJuice {
    private BoardJuice() { }

    private static final int NODES = 8;
    private static final long LIFE_NS = 5_000_000_000L, FADE_NS = 3_500_000_000L, WIPE_NS = 350_000_000L;
    private static final Random R = new Random();

    private static final class Stain {
        float x, z, scale, turn;            // where on the board (the knife's own coordinates), how big, turned
        float sx, sz;                       // where the cursor was over it (for wiping)
        int color, shape;
        long born, wiped;
        int id;
    }
    private static final Map<Long, List<Stain>> boards = new HashMap<>();
    private static int ids;

    /** (juice by name) the colour of the juice, or 0 when it's not a juicy thing. */
    private static final String[][] JUICY = {
            {"watermelon", "E2384A"}, {"melon", "E8504A"}, {"tomato", "D42E1C"}, {"strawberr", "D8263C"}, {"raspberr", "C21E4C"},
            {"blueberr", "4A3A9A"}, {"blackberr", "3A1E46"}, {"sweet_berr", "B0203A"}, {"glow_berr", "F0A030"}, {"berr", "A82040"},
            {"cherry", "A0142A"}, {"grape", "6A2A7A"}, {"beetroot", "7A1030"}, {"pomegranate", "B8142E"}, {"plum", "6A1E4E"},
            {"orange", "F0921E"}, {"lemon", "F2DA3A"}, {"lime", "8CC83A"}, {"citrus", "F0B030"}, {"grapefruit", "F07A5A"},
            {"peach", "F4A86A"}, {"mango", "F4B030"}, {"pineapple", "F2D24A"}, {"kiwi", "8AB83A"}, {"apple", "E8D6A0"},
            {"pear", "E0E09A"}, {"cucumber", "B8D890"}, {"pepper", "C8301E"}, {"onion", "E8E0C8"}, {"carrot", "F0901E"}};

    static int juiceOf(ItemStack s) {
        try {
            if (s == null || s.isEmpty()) return 0;
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null) return 0;
            String p = k.getPath();
            if (p.contains("seed") || p.contains("juice") || p.contains("jam") || p.contains("pie") || p.contains("block") && !p.contains("melon")) return 0;
            for (String[] j : JUICY) if (p.contains(j[0])) return Integer.parseInt(j[1], 16);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return 0;
    }

    private static long key(StationView s) {
        try { return s.pos().asLong(); } catch (Throwable t) { com.handsonextras.HO.oops(t); return 0L; }
    }

    private static Field2 knife;
    private static final class Field2 { java.lang.reflect.Field x, z; }

    /** (KnifeTricks, a cut that went through) a splash where the knife went in, if what you're cutting is juicy. */
    static void cut(Object board, StationView s, ItemStack item) {
        int col = juiceOf(item);
        if (col == 0) return;
        try {
            if (knife == null) {
                Field2 f = new Field2();
                f.x = board.getClass().getDeclaredField("knifeX"); f.z = board.getClass().getDeclaredField("knifeZ");
                f.x.setAccessible(true); f.z.setAccessible(true);
                knife = f;
            }
            float kx = knife.x.getFloat(board), kz = knife.z.getFloat(board);
            Vector3f cur = s.cursorOn(1.0F).orElse(null);
            List<Stain> list = boards.computeIfAbsent(key(s), k -> new ArrayList<>());
            int n = R.nextInt(3) == 0 ? 2 : 1;                         // a splash, sometimes with a drop beside it
            for (int i = 0; i < n; i++) {
                Stain st = new Stain();
                float side = (R.nextBoolean() ? 1.0F : -1.0F) * (1.6F + R.nextFloat() * 1.6F);   // out past the edge of the cut, to one side
                float along = (R.nextFloat() - 0.5F) * 3.0F;
                st.x = kx + along; st.z = kz + side;
                st.scale = i == 0 ? 0.24F + R.nextFloat() * 0.12F : 0.10F + R.nextFloat() * 0.06F;
                st.turn = R.nextFloat() * 360.0F;
                st.shape = R.nextInt(4);
                st.color = col;
                st.born = System.nanoTime();
                st.id = ++ids;
                if (cur != null) { st.sx = cur.x + along; st.sz = cur.z + side; } else { st.sx = Float.NaN; }
                list.add(st);
            }
            while (list.size() > NODES) list.remove(0);                 // (the oldest soak away first)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static final int[] shownId = new int[NODES], shownAlpha = new int[NODES];
    private static final NodeView[] shownNode = new NodeView[NODES];

    /** (every frame at your board) the stains, fading. */
    static void frame(Object board, StationView s) {
        List<Stain> list = boards.get(key(s));
        long now = System.nanoTime();
        if (list != null) list.removeIf(st -> now - st.born > LIFE_NS || (st.wiped != 0L && now - st.wiped > WIPE_NS));
        for (int i = 0; i < NODES; i++) {
            NodeView n = s.node("hox_stain_" + i).orElse(null);
            if (n == null) continue;
            Stain st = list != null && i < list.size() ? list.get(i) : null;
            if (st == null) {
                if (shownId[i] != 0 || shownNode[i] != n) { n.setVisible(false); shownId[i] = 0; shownNode[i] = n; }
                continue;
            }
            if (shownId[i] != st.id || shownNode[i] != n) {
                n.setVisual(com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/board/stain_" + st.shape))
                        .withAnchor(new Vector3f(8.0F, 0.0F, 8.0F)).asTranslucent());
                n.moveTo(st.x, 0.0F, st.z, 0.0F);
                n.rotateTo(0.0F, st.turn, 0.0F, 0.0F);
                n.scaleTo(st.scale * 0.6F, 0.0F);
                n.scaleTo(st.scale, 0.12F);                              // (splashes out)
                n.setVisible(true);
                shownId[i] = st.id; shownNode[i] = n; shownAlpha[i] = -1;
            }
            long age = now - st.born;
            float a = 0.78F;
            if (age > LIFE_NS - FADE_NS) a *= 1.0F - (float) (age - (LIFE_NS - FADE_NS)) / FADE_NS;   // soaking in
            if (st.wiped != 0L) a *= 1.0F - Math.min(1.0F, (now - st.wiped) / (float) WIPE_NS);
            int al = Math.max(0, Math.min(255, Math.round(a * 255.0F)));
            if (Math.abs(al - shownAlpha[i]) >= 3) { n.setTint((al << 24) | (st.color & 0xFFFFFF)); shownAlpha[i] = al; }
        }
    }

    private static java.lang.reflect.Method mOverItem;

    /** (HandCursor, a click at the board) an empty hand on a stain: wiped off. True = the click's used. */
    static boolean click(StationView s, int button) {
        try {
            if (button != 0) return false;
            List<Stain> list = boards.get(key(s));
            if (list == null || list.isEmpty()) return false;
            ItemStack carried = Minecraft.getInstance().player.containerMenu.getCarried();
            if (carried != null && !carried.isEmpty()) return false;        // (an empty hand wipes)
            Object b = s.getClass().getMethod("behavior").invoke(s);
            if (mOverItem == null) { mOverItem = b.getClass().getDeclaredMethod("overItem", StationView.class); mOverItem.setAccessible(true); }
            if (((java.util.Optional<?>) mOverItem.invoke(b, s)).isPresent()) return false;   // (on the food: that's taking it)
            Vector3f cur = s.cursorOn(1.0F).orElse(null);
            if (cur == null) return false;
            long now = System.nanoTime();
            boolean any = false;
            for (Stain st : list) {
                if (st.wiped != 0L || Float.isNaN(st.sx)) continue;
                if (Math.hypot(cur.x - st.sx, cur.z - st.sz) < 4.5) { st.wiped = now; any = true; }
            }
            if (!any) return false;
            sfx(s, "block.wool.place", 0.7F, 1.3F);
            sfx(s, "item.bucket.empty", 0.15F, 1.9F);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static void sfx(StationView s, String id, float vol, float pitch) {
        try { s.playSound(net.minecraft.sounds.SoundEvent.createVariableRangeEvent(com.handsonextras.HO.rl("minecraft", id)), null, vol, pitch * (0.95F + R.nextFloat() * 0.1F)); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
