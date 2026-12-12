package com.handsonextras;

import net.minecraft.world.item.ItemStack;

/** Item tags, by reflection (the same code on either loader). */
public final class Tags {
    private Tags() { }
    private static Object[] knives;
    private static java.lang.reflect.Method is;
    private static boolean failed;

    /** In Farmer's Delight's knives tag (c:/forge:tools/knives, farmersdelight:tools/knives)? null if tags can't be read. */
    public static Boolean knife(ItemStack s) {
        if (failed) return null;
        try {
            if (knives == null) {
                java.util.List<Object> l = new java.util.ArrayList<>();
                for (String[] t : new String[][]{{"c", "tools/knives"}, {"forge", "tools/knives"}, {"farmersdelight", "tools/knives"}}) {
                    Object k = itemTag(t[0], t[1]);
                    if (k != null) l.add(k);
                }
                if (l.isEmpty()) { failed = true; return null; }
                knives = l.toArray();
            }
            if (is == null)
                for (java.lang.reflect.Method m : ItemStack.class.getMethods())
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getSimpleName().equals("TagKey") && m.getReturnType() == boolean.class) { is = m; break; }
            if (is == null) { failed = true; return null; }
            for (Object k : knives) if ((Boolean) is.invoke(s, k)) return true;
            return false;
        } catch (Throwable t) { HO.oops(t); failed = true; return null; }
    }

    private static final java.util.Map<String, Object> TAGS = new java.util.HashMap<>();
    /** In the item tag ns:path? null if tags can't be read. */
    public static Boolean has(ItemStack s, String ns, String path) {
        try {
            Object k = TAGS.computeIfAbsent(ns + ":" + path, x -> { try { return itemTag(ns, path); } catch (Throwable t) { return null; } });
            if (k == null) return null;
            if (is == null)
                for (java.lang.reflect.Method m : ItemStack.class.getMethods())
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getSimpleName().equals("TagKey") && m.getReturnType() == boolean.class) { is = m; break; }
            return is == null ? null : (Boolean) is.invoke(s, k);
        } catch (Throwable t) { return null; }
    }

    private static Object itemTag(String ns, String path) throws Exception {
        Object itemKey = null;
        for (java.lang.reflect.Field fl : Class.forName("net.minecraft.core.registries.Registries").getFields()) {
            Object v = fl.get(null);
            if (v != null && String.valueOf(v).endsWith("minecraft:item]")) { itemKey = v; break; }
        }
        Class<?> rk = Class.forName("net.minecraft.resources.ResourceKey");
        Class<?> rl = Class.forName("net.minecraft.resources.ResourceLocation");
        Object id = null;
        for (java.lang.reflect.Constructor<?> c : rl.getDeclaredConstructors())
            if (c.getParameterCount() == 2 && c.getParameterTypes()[0] == String.class && c.getParameterTypes()[1] == String.class) { c.setAccessible(true); id = c.newInstance(ns, path); break; }
        if (id == null) for (java.lang.reflect.Method m : rl.getMethods())
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == String.class && m.getParameterTypes()[1] == String.class && m.getReturnType() == rl) { id = m.invoke(null, ns, path); break; }
        for (java.lang.reflect.Method m : Class.forName("net.minecraft.tags.TagKey").getMethods())
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == rk && m.getParameterTypes()[1] == rl)
                return m.invoke(null, itemKey, id);
        return null;
    }
}
