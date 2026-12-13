package com.handsonextras.station;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Whole fish: cut one at a time on the board (one goes on, not the stack). */
public final class OneOnBoard {
    private OneOnBoard() { }

    // a fish cut on the board leaves its bones: one pick-up of bone meal for whoever cut it
    private static final java.util.Map<java.util.UUID, Integer> bones = new java.util.concurrent.ConcurrentHashMap<>();
    private static java.lang.reflect.Field fCutting;
    /** (BoardLogicMixin, a chop on the server) the fish being cut: its bones are yours to pick up. */
    public static void chopped(Object logic, net.minecraft.world.entity.player.Player p) {
        try {
            if (p == null) return;
            if (fCutting == null) { fCutting = logic.getClass().getDeclaredField("cutting"); fCutting.setAccessible(true); }
            Object c = fCutting.get(logic);
            if (c instanceof ItemStack s && isFish(s)) bones.put(p.getUUID(), 1);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** (PackReach) picking the bones up: true once per fish cut. */
    public static boolean takeBones(net.minecraft.world.entity.player.Player p) {
        return p != null && bones.remove(p.getUUID()) != null;
    }

    /** (BoardLogicMixin) how many of this can go on the board at once. */
    public static int maxOnBoard(ItemStack s, int normal) {
        return isFish(s) ? Math.min(normal, 16) : normal;   // (a stack of fish goes on, up to 16: one is shown, all are cut together)
    }

    public static boolean isLoaf(ItemStack s) {
        String n = path(s);
        if (n == null) return false;
        // Starcatcher says itself which items are fish: its fishable tag, minus its crabs
        if (isStarcatcher(s)) {
            if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "starcatcher", "crabs"))) return false;
            if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "starcatcher", "starcaught_fishable"))) return true;
        }
        for (String no : new String[]{"slice", "crumb", "dough", "pudding", "toast", "sandwich", "bowl", "batter", "flour", "seed", "cake", "pie"})
            if (n.contains(no)) return false;
        return n.equals("bread") || n.contains("loaf") || n.contains("baguette") || n.contains("boule") || n.contains("bread");
    }
    public static boolean isFish(ItemStack s) {
        String n = path(s);
        if (n == null) return false;
        // Starcatcher says itself which items are fish: its fishable tag, minus its crabs
        if (isStarcatcher(s)) {
            if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "starcatcher", "crabs"))) return false;
            if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, "starcatcher", "starcaught_fishable"))) return true;
        }
        for (String no : new String[]{"cooked", "slice", "fillet", "roll", "bucket", "soup", "stew", "baked", "fried", "smoked", "grilled", "chowder", "pie", "spawn", "egg", "bone", "stick", "nugget", "taco", "fishing", "_rod"})
            if (n.contains(no)) return false;
        // fish scales as an item (scale, fish_scales...), but not a fish with "scale" in its name (enderscale, redscaled_tuna)
        if (n.equals("scale") || n.equals("scales") || n.endsWith("_scale") || n.endsWith("_scales")) return false;
        for (String yes : new String[]{"cod", "salmon", "fish", "tuna", "bass", "trout", "carp", "perch", "pike", "tilapia", "eel", "mackerel", "herring", "sardine", "anchovy", "catfish", "snapper", "grouper", "halibut", "minnow", "bluegill"})
            if (n.contains(yes)) return true;
        // any other mod's fish: tagged as a fish, or one a knife cuts into fillets / meat
        for (String[] tg : new String[][]{{"minecraft", "fishes"}, {"c", "foods/raw_fish"}, {"c", "foods/raw_fishes"}, {"c", "raw_fishes"}, {"c", "fishes"}})
            if (Boolean.TRUE.equals(com.handsonextras.Tags.has(s, tg[0], tg[1]))) return true;
        try {
            net.minecraft.world.item.Item cut = com.handsonextras.Recipes.cutOf(s);
            String c = cut == null ? "" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(cut));
            if (c.contains("fillet") || c.contains("fish")) return true;
        } catch (Throwable ignored) { }
        return false;
    }
    private static boolean isStarcatcher(ItemStack s) {
        try { ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem()); return k != null && k.getNamespace().equals("starcatcher"); }
        catch (Throwable t) { return false; }
    }
    private static String path(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        try { ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem()); return k == null ? null : k.getPath(); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
}
