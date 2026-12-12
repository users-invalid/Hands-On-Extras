package com.handsonextras;

import java.lang.reflect.Method;

/** A fish's own data (its species, size, colours... for mods like Starcatcher with one entity for many fish), by reflection. */
public final class FishData {
    private FishData() { }

    /** The entity's saved data, without where it was (or null). */
    public static Object save(Object entity) {
        try {
            Object tag = Class.forName("net.minecraft.nbt.CompoundTag").getConstructor().newInstance();
            Method m = find(entity.getClass(), 1, "saveWithoutId", "m_20240_");
            if (m == null) return null;
            m.invoke(entity, tag);
            for (String k : new String[]{"Pos", "Motion", "Rotation", "UUID", "FallDistance", "Fire", "Air", "OnGround", "PortalCooldown", "Leash", "Passengers", "Brain", "HurtTime", "DeathTime", "HurtByTimestamp"})
                try { find(tag.getClass(), 1, "remove", "m_128473_").invoke(tag, k); } catch (Throwable ignored) { }
            return tag;
        } catch (Throwable t) { return null; }
    }

    /** Puts saved data back into an entity. */
    public static void load(Object entity, Object tag) {
        try {
            Object copy = find(tag.getClass(), 0, "copy", "m_6426_").invoke(tag);
            Method m = find(entity.getClass(), 1, "load", "m_20258_");
            if (m != null) m.invoke(entity, copy);
        } catch (Throwable ignored) { }
    }

    /** The first item id found anywhere in the data (a fish entity keeping which fish it is), or null. */
    public static String itemIn(Object tag, java.util.function.Predicate<String> isItem) {
        try { return scan(tag, isItem, 0); } catch (Throwable t) { return null; }
    }
    private static String scan(Object o, java.util.function.Predicate<String> isItem, int depth) throws Exception {
        if (o == null || depth > 6) return null;
        String cn = o.getClass().getSimpleName();
        if (cn.equals("StringTag")) {
            String v = (String) find(o.getClass(), 0, "getAsString", "m_7916_").invoke(o);
            return v != null && v.contains(":") && isItem.test(v) ? v : null;
        }
        if (cn.equals("CompoundTag")) {
            java.util.Set<?> keys = (java.util.Set<?>) find(o.getClass(), 0, "getAllKeys", "m_128431_").invoke(o);
            Method get = find(o.getClass(), 1, "get", "m_128423_");
            for (Object k : keys) { String r = scan(get.invoke(o, k), isItem, depth + 1); if (r != null) return r; }
            return null;
        }
        if (o instanceof java.util.List<?> l) { for (Object x : l) { String r = scan(x, isItem, depth + 1); if (r != null) return r; } }
        return null;
    }

    private static Method find(Class<?> c, int params, String... names) {
        for (Method m : c.getMethods()) if (m.getParameterCount() == params) for (String n : names) if (m.getName().equals(n)) return m;
        return null;
    }
}
