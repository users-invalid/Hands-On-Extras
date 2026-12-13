package com.handsonextras;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the game's recipes say, read once per recipe list (any loader, any mod, by reflection):
 *  - FOOD: everything used in a cooking recipe of any food mod (Farmer's Delight, Extra Delight, Barbeque's Delight,
 *    My Nether's Delight...) and the vanilla smoker / campfire, so the bag shows every ingredient of every food recipe;
 *  - KNIVES: every tool a cutting board recipe cuts with, where that recipe takes a knife (so any mod's knife that
 *    works on a cutting board is a knife here, tags included: Malum's, etc.).
 */
public final class Recipes {
    private Recipes() { }

    private static Object forManager;
    private static Set<Item> food = new HashSet<>(), knives = new HashSet<>();
    private static java.util.Map<Item, Item> planks = new java.util.HashMap<>();
    private static java.util.Map<Item, Item> cuts = new java.util.HashMap<>();
    private static java.util.List<java.util.List<java.util.Set<Item>>> sandwiches = new java.util.ArrayList<>();
    /**
     * A sandwich on the board that only lacks its top slice: some sandwich recipe has everything on the board in it,
     * and all it still needs is one piece of bread.
     */
    /** The board holds exactly one whole sandwich recipe (every part on, nothing more needed). */
    public static boolean sandwichComplete(java.util.List<Item> onBoard) {
        refresh();
        if (onBoard == null || onBoard.size() < 2) return false;
        for (java.util.List<java.util.Set<Item>> r : sandwiches) {
            if (r.size() != onBoard.size()) continue;
            java.util.List<java.util.Set<Item>> left = new java.util.ArrayList<>(r);
            boolean all = true;
            for (Item i : onBoard) {
                int at = -1;
                for (int k = 0; k < left.size(); k++) if (left.get(k).contains(i)) { at = k; break; }
                if (at < 0) { all = false; break; }
                left.remove(at);
            }
            if (all && left.isEmpty()) return true;
        }
        return false;
    }
    public static boolean onlyTopLeft(java.util.List<Item> onBoard, java.util.function.Predicate<Item> bread) {
        refresh();
        for (java.util.List<java.util.Set<Item>> r : sandwiches) {
            java.util.List<java.util.Set<Item>> left = new java.util.ArrayList<>(r);
            boolean all = true;
            for (Item i : onBoard) {
                int at = -1;
                for (int k = 0; k < left.size(); k++) if (left.get(k).contains(i)) { at = k; break; }
                if (at < 0) { all = false; break; }
                left.remove(at);
            }
            if (!all || left.size() != 1) continue;
            for (Item i : left.get(0)) if (bread.test(i)) return true;
        }
        return false;
    }
    /** What a knife on the cutting board cuts this into (a fish -> its fillet / slice), by the game's own recipes; or null. */
    public static Item cutOf(ItemStack s) { refresh(); return s == null ? null : cuts.get(item(s)); }
    /**
     * Which planks a log should give, when several recipes make planks out of it: its own wood's planks first (the
     * oak log's oak planks), then a recipe made for that log alone over one taking a whole tag of logs, and never
     * painted or dyed planks if anything plainer is there (Regions Unexplored's pink painted planks take any log).
     */
    private static int plankScore(Item log, Item planks, int choices) {
        String l = String.valueOf(id(log)), p = String.valueOf(id(planks));
        String lp = l.contains(":") ? l.substring(l.indexOf(':') + 1) : l, pp = p.contains(":") ? p.substring(p.indexOf(':') + 1) : p;
        String lns = l.contains(":") ? l.substring(0, l.indexOf(':')) : "", pns = p.contains(":") ? p.substring(0, p.indexOf(':')) : "";
        if (lp.startsWith("stripped_")) lp = lp.substring(9);
        for (String end : new String[]{"_log", "_wood", "_stem", "_hyphae"}) if (lp.endsWith(end)) { lp = lp.substring(0, lp.length() - end.length()); break; }
        int sc = 0;
        if (pp.equals(lp + "_planks")) sc += 1000;
        if (lns.equals(pns)) sc += 100;
        sc += Math.max(0, 50 - choices);
        for (String bad : new String[]{"painted", "dyed", "stained", "white_", "pink_", "red_", "blue_", "green_", "yellow_", "purple_", "orange_", "magenta_", "cyan_", "lime_", "black_", "gray_", "grey_", "brown_", "light_"})
            if (pp.contains(bad) && !pp.equals(lp + "_planks")) { sc -= 500; break; }
        return sc;
    }
    /** The planks a log (or stem, or any block named anything) crafts into, by the game's own recipes; or null. */
    public static Item planksOf(ItemStack s) { refresh(); return s == null ? null : planks.get(item(s)); }
    private static long triedAt;

    public static boolean food(ItemStack s) { refresh(); return s != null && food.contains(item(s)); }
    public static boolean knife(ItemStack s, Predicate<ItemStack> byName) { refresh(byName); return s != null && knives.contains(item(s)); }

    private static Predicate<ItemStack> nameTest = s -> false;
    private static void refresh(Predicate<ItemStack> byName) { if (byName != null) nameTest = byName; refresh(); }

    private static synchronized void refresh() {
        long now = System.nanoTime();
        if (now - triedAt < 2_000_000_000L) return;      // (looked every 2 s at most: the recipe list only changes on /reload or a new world)
        triedAt = now;
        Object rm0 = manager();
        if (rm0 == null || rm0 == forManager || building) return;
        building = true;                                 // (read in the background: in a big pack it takes seconds, which froze the first station)
        Thread t = new Thread(() -> { try { build(rm0); } finally { building = false; } }, "Hands On Extras recipes");
        t.setDaemon(true);
        t.start();
    }
    private static volatile boolean building;

    private static void build(Object rm) {
        try {
            Collection<?> all = null;
            for (String n : new String[]{"getRecipes", "m_44051_"}) {
                try { Method m = rm.getClass().getMethod(n); all = (Collection<?>) m.invoke(rm); break; } catch (NoSuchMethodException ignored) { }
            }
            if (all == null) return;
            Set<Item> f = new HashSet<>(), k = new HashSet<>();
            java.util.Map<Item, Item> pl = new java.util.HashMap<>(), cu = new java.util.HashMap<>();
            java.util.Map<Item, Integer> plScore = new java.util.HashMap<>();   // (how good each log's planks recipe is: the best one wins)
            java.util.List<java.util.List<java.util.Set<Item>>> sw = new java.util.ArrayList<>();
            for (Object r : all) {
                try {
                    Object rec = r;
                    try { Method v = r.getClass().getMethod("value"); rec = v.invoke(r); } catch (NoSuchMethodException ignored) { }   // (1.21: a RecipeHolder)
                    if (rec == null) continue;
                    String cls = rec.getClass().getName();
                    String type = "";
                    for (String n : new String[]{"getType", "m_6671_"}) {
                        try { type = String.valueOf(rec.getClass().getMethod(n).invoke(rec)); break; } catch (NoSuchMethodException ignored) { }
                    }
                    // a cutting board recipe: its tool
                    try {
                        Method tm = rec.getClass().getMethod("getTool");
                        ItemStack[] tools = items(tm.invoke(rec));
                        boolean knifeCut = false;
                        for (ItemStack t : tools) { Boolean kt = Tags.knife(t); if (kt != null ? kt : nameTest.test(t)) { knifeCut = true; break; } }
                        if (knifeCut) for (ItemStack t : tools) k.add(item(t));
                        if (knifeCut) try {                                           // (what it cuts into: its first result)
                            Object ings1 = null;
                            for (String n : new String[]{"getIngredients", "m_7527_"}) { try { ings1 = rec.getClass().getMethod(n).invoke(rec); break; } catch (NoSuchMethodException ignored) { } }
                            Item first = null;
                            try { Object rs = rec.getClass().getMethod("getResults").invoke(rec); if (rs instanceof java.util.List<?> rl && !rl.isEmpty() && rl.get(0) instanceof ItemStack r0) first = item(r0); } catch (NoSuchMethodException ignored) { }
                            if (first == null) { ItemStack r0 = result(rec); first = r0 == null ? null : item(r0); }
                            if (first != null && ings1 instanceof java.util.List<?> li1) for (Object ing : li1) for (ItemStack in : items(ing)) { Item ii = item(in); if (ii != null && ii != first) cu.putIfAbsent(ii, first); }
                        } catch (Throwable ignored) { }
                    } catch (NoSuchMethodException ignored) { }
                    // one thing in, planks out (any mod's wood: whatever its log is called)
                    try {
                        Object ings0 = null;
                        for (String n : new String[]{"getIngredients", "m_7527_"}) {
                            try { ings0 = rec.getClass().getMethod(n).invoke(rec); break; } catch (NoSuchMethodException ignored) { }
                        }
                        if (ings0 instanceof java.util.List<?> li) {
                            java.util.List<Object> real = new java.util.ArrayList<>();
                            for (Object ing : li) if (items(ing).length > 0) real.add(ing);
                            if (real.size() == 1) {
                                ItemStack out = result(rec);
                                Item oi = out == null ? null : item(out);
                                String on = oi == null ? "" : String.valueOf(id(oi));
                                if (on.endsWith("_planks") || on.endsWith(":planks")) {
                                    ItemStack[] ins = items(real.get(0));
                                    for (ItemStack in : ins) { Item ii = item(in); if (ii != null && ii != oi) { int sc = plankScore(ii, oi, ins.length); Integer had = plScore.get(ii); if (had == null || sc > had) { pl.put(ii, oi); plScore.put(ii, sc); } } }
                                }
                            }
                        }
                    } catch (Throwable ignored) { }
                    try {                                                         // a sandwich (what's in it, by recipe)
                        ItemStack out = result(rec);
                        String on = out == null ? "" : String.valueOf(id(item(out)));
                        if (on.contains("sandwich") || on.contains("burger") || on.contains("blt") || on.contains("panini") || on.contains("hoagie") || on.contains("melt") || on.contains("sub_") || on.contains("toastie")) {
                            Object ings2 = null;
                            for (String n : new String[]{"getIngredients", "m_7527_"}) { try { ings2 = rec.getClass().getMethod(n).invoke(rec); break; } catch (NoSuchMethodException ignored) { } }
                            if (ings2 instanceof java.util.List<?> li2) {
                                java.util.List<java.util.Set<Item>> parts = new java.util.ArrayList<>();
                                for (Object ing : li2) { java.util.Set<Item> opts = new HashSet<>(); for (ItemStack in : items(ing)) { Item ii = item(in); if (ii != null) opts.add(ii); } if (!opts.isEmpty()) parts.add(opts); }
                                if (parts.size() >= 2) sw.add(parts);
                            }
                        }
                    } catch (Throwable ignored) { }
                    if (!foodRecipe(type, cls)) continue;
                    Object ings = null;
                    for (String n : new String[]{"getIngredients", "m_7527_"}) {
                        try { ings = rec.getClass().getMethod(n).invoke(rec); break; } catch (NoSuchMethodException ignored) { }
                    }
                    if (ings instanceof Iterable<?> it)
                        for (Object ing : it) for (ItemStack s : items(ing)) { Item i = item(s); if (i != null && !gear(s)) f.add(i); }
                } catch (Throwable ignored) { }
            }
            food = f; knives = k; planks = pl; cuts = cu; sandwiches = sw; forManager = rm;
            HO.warn("[HOD-RECIPES] " + f.size() + " food ingredients, " + k.size() + " knives, " + pl.size() + " logs that make planks");
        } catch (Throwable t) { HO.oops(t); }
    }

    /** A cooking recipe: any food mod's own recipe type, or the vanilla smoker / campfire (not crafting, smelting ores, stonecutting...). */
    private static boolean foodRecipe(String type, String cls) {
        String t = type.toLowerCase(), c = cls.toLowerCase();
        if (t.contains("smoking") || t.contains("campfire")) return true;
        if (t.startsWith("minecraft:") || (!t.contains(":") && c.startsWith("net.minecraft"))) return false;
        if (t.startsWith("create:") || c.startsWith("com.simibubi.create")) return false;   // (Create's cutting / mixing: not cooking)
        String[] foodish = {"delight", "cook", "farmersdelight:cutting", "food", "bbq", "barbe", "skewer", "grill", "oven", "ferment", "keg", "bake", "dough", "juice", "drink", "coffee", "candy", "sandwich", "feast", "chop", "boil", "fry", "roast", "spit", "drying", "churn"};
        for (String w : foodish) if (t.contains(w) || c.contains(w)) return true;
        return false;
    }

    private static ItemStack result(Object rec) {
        for (java.lang.reflect.Method m : rec.getClass().getMethods())
            if ((m.getName().equals("getResultItem") || m.getName().equals("m_8043_")) && m.getParameterCount() == 1)
                try { Object o = m.invoke(rec, new Object[]{null}); if (o instanceof ItemStack st) return st; } catch (Throwable ignored) { }
        return null;
    }

    private static ItemStack[] items(Object ingredient) {
        if (ingredient == null) return new ItemStack[0];
        for (String n : new String[]{"getItems", "m_43908_"}) {
            try { Object o = ingredient.getClass().getMethod(n).invoke(ingredient); if (o instanceof ItemStack[] a) return a; } catch (Throwable ignored) { }
        }
        return new ItemStack[0];
    }

    /** The recipe list: the server's if there is one here, else the client world's. */
    private static Object manager() {
        for (String cn : new String[]{"net.minecraftforge.server.ServerLifecycleHooks", "net.neoforged.neoforge.server.ServerLifecycleHooks"}) {
            try {
                Object srv = Class.forName(cn).getMethod("getCurrentServer").invoke(null);
                if (srv != null) { Object rm = callManager(srv); if (rm != null) return rm; }
            } catch (Throwable ignored) { }
        }
        try {
            Class<?> mc = Class.forName("net.minecraft.client.Minecraft");
            Object inst = null;
            for (String n : new String[]{"getInstance", "m_91087_"}) { try { inst = mc.getMethod(n).invoke(null); break; } catch (NoSuchMethodException ignored) { } }
            if (inst == null) return null;
            Object level = null;
            for (String n : new String[]{"level", "f_91073_"}) { try { level = mc.getField(n).get(inst); break; } catch (NoSuchFieldException ignored) { } }
            return level == null ? null : callManager(level);
        } catch (Throwable ignored) { return null; }
    }
    private static Object callManager(Object o) {
        for (String n : new String[]{"getRecipeManager", "m_129894_", "m_7465_"}) {
            try { return o.getClass().getMethod(n).invoke(o); } catch (Throwable ignored) { }
        }
        return null;
    }
    private static Item item(ItemStack s) { return s == null || s.isEmpty() ? null : s.getItem(); }
    private static boolean gear(ItemStack s) { return s.isDamageableItem(); }   // (damageable: a tool, not food)
    private static Object id(Item i) { return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i); }
}
