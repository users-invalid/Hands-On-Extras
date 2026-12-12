package com.handsonextras.client;

import java.lang.reflect.Method;

/**
 * Another mod's wood on the chopping block: its log split into halves and laid flat, in that wood's own textures.
 * The halves are our own (oak) split-log models, drawn with every oak picture swapped for the modded wood's: the
 * log's bark, its rings (end grain) and its planks for the split face, all read from that wood's own block models
 * (so any mod's wood works, whatever its textures are called).
 */
public final class ChopSkin {
    private ChopSkin() { }

    /** [bark, end, inner] sprites of a log item (another mod's wood), or null (vanilla / not found). */
    private static final java.util.Map<Object, Object[]> CACHE = new java.util.HashMap<>();
    public static Object[] of(Object logItem, Object planksItem) {
        if (logItem == null) return null;
        if (CACHE.containsKey(logItem)) return CACHE.get(logItem);
        Object[] r = null;
        try {
            Object logState = stateOf(logItem), plankState = planksItem == null ? null : stateOf(planksItem);
            Object bark = sprite(logState, "NORTH"), end = sprite(logState, "UP");
            Object inner = plankState == null ? null : sprite(plankState, "UP");
            Object neutral = atlasSprite("handson_delight", "block/chop/neutral_split");
            if (bark != null && end != null) r = neutral != null
                    ? new Object[]{bark, end, neutral, tintNeutral(planksItem)}       // (the split face: a grey split picture in this wood's planks colour)
                    : new Object[]{bark, end, null, tint(planksItem)};             // (fallback: oak's split, tinted)
            com.handsonextras.HO.warn("[HOD-CHOP] " + logItem + ": its own textures " + (r == null ? "not found (oak shown)" : "found: " + name(bark) + ", " + name(end) + ", split face tinted " + java.util.Arrays.toString((float[]) r[3])));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        CACHE.put(logItem, r);
        return r;
    }

    /** The tint for the grey split picture (its average is 0.78 grey): this wood's planks colour, same hue whatever the brightness. */
    private static float[] tintNeutral(Object planksItem) {
        int c = colour(planksItem);
        if (c < 0) return new float[]{0.85F, 0.7F, 0.45F};
        float[] t = new float[3];
        for (int i = 0; i < 3; i++) t[i] = ((c >> (16 - i * 8)) & 0xFF) / 255.0F / 0.78F;
        float mx = Math.max(t[0], Math.max(t[1], t[2]));
        if (mx > 1.0F) for (int i = 0; i < 3; i++) t[i] /= mx;
        return t;
    }
    /** A picture from the block atlas by name, or null. */
    @SuppressWarnings("unchecked")
    private static Object atlasSprite(String ns, String path) {
        try {
            Class<?> rl = Class.forName("net.minecraft.resources.ResourceLocation");
            Object id = null, atlas = null;
            for (java.lang.reflect.Constructor<?> c : rl.getDeclaredConstructors())
                if (c.getParameterCount() == 2 && c.getParameterTypes()[0] == String.class && c.getParameterTypes()[1] == String.class) { c.setAccessible(true); id = c.newInstance(ns, path); atlas = c.newInstance("minecraft", "textures/atlas/blocks.png"); break; }
            if (id == null) for (Method m : rl.getMethods())
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == String.class && m.getParameterTypes()[1] == String.class && m.getReturnType() == rl) {
                    id = m.invoke(null, ns, path); atlas = m.invoke(null, "minecraft", "textures/atlas/blocks.png"); break; }
            Class<?> mcC = Class.forName("net.minecraft.client.Minecraft");
            Object mc = null;
            for (String n : new String[]{"getInstance", "m_91087_"}) try { mc = mcC.getMethod(n).invoke(null); break; } catch (NoSuchMethodException ignored) { }
            for (Method m : mcC.getMethods())
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == rl && java.util.function.Function.class.isAssignableFrom(m.getReturnType())) {
                    Object sp = ((java.util.function.Function<Object, Object>) m.invoke(mc, atlas)).apply(id);
                    String n = name(sp);
                    return n != null && n.endsWith(path) ? sp : null;          // (not the "missing" picture)
                }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return null;
    }

    /** How much to tint our oak split face so it's the colour of this wood's planks (per channel, vs oak planks). */
    private static float[] tint(Object planksItem) {
        try {
            int want = colour(planksItem), oak = colour(oakPlanks());
            if (want < 0 || oak < 0) return new float[]{1, 1, 1};
            float[] t = new float[3];
            for (int c = 0; c < 3; c++) {
                int sh = 16 - c * 8;
                float w = ((want >> sh) & 0xFF) / 255.0F, o = Math.max(0.05F, ((oak >> sh) & 0xFF) / 255.0F);
                t[c] = Math.max(0.15F, Math.min(1.6F, w / o));
            }
            // (a colour can only be darkened: if any channel would go past full, all three are scaled down together,
            // so the colour keeps its hue; clipping just the one turned a blue wood green on the brighter, flat faces)
            float mx = Math.max(t[0], Math.max(t[1], t[2]));
            if (mx > 1.0F) for (int c = 0; c < 3; c++) t[c] /= mx;
            return t;
        } catch (Throwable e) { return new float[]{1, 1, 1}; }
    }
    private static Object oakPlanks() throws Exception {
        Class<?> items = Class.forName("net.minecraft.world.item.Items");
        for (String n : new String[]{"OAK_PLANKS", "f_42647_"}) try { return items.getField(n).get(null); } catch (NoSuchFieldException ignored) { }
        return null;
    }
    /** An item's average colour (Hands-On Delight's own reckoning of it), or -1. */
    private static int colour(Object item) {
        try {
            if (item == null) return -1;
            Class<?> isC = Class.forName("net.minecraft.world.item.ItemStack");
            Object st = null;
            for (java.lang.reflect.Constructor<?> c : isC.getConstructors())
                if (c.getParameterCount() == 1 && c.getParameterTypes()[0].getSimpleName().equals("ItemLike")) { st = c.newInstance(item); break; }
            Method of = Class.forName("com.pockyl.handson_delight.client.FoodColors").getDeclaredMethod("of", isC);
            of.setAccessible(true);
            return ((Integer) of.invoke(null, st)) & 0xFFFFFF;
        } catch (Throwable t) { return -1; }
    }

    /** Which oak picture a quad uses: 0 the bark, 1 the rings, 2 the split face, -1 something else (the cut, say). */
    static int role(Object sprite) {
        String n = name(sprite);
        if (n == null) return -1;
        if (n.endsWith("oak_log_top")) return 1;
        if (n.endsWith("oak_log")) return 0;
        if (n.endsWith("oak_split")) return 2;
        return -1;
    }

    /** u, v (atlas) from the oak picture `from` to the same spot of `to`. */
    static float[] remap(Object from, Object to, float u, float v) {
        try {
            float[] a = bounds(from), b = bounds(to);
            if (a == null || b == null) return new float[]{u, v};
            float fu = (u - a[0]) / Math.max(1e-7F, a[1] - a[0]), fv = (v - a[2]) / Math.max(1e-7F, a[3] - a[2]);
            return new float[]{b[0] + fu * (b[1] - b[0]), b[2] + fv * (b[3] - b[2])};
        } catch (Throwable t) { return new float[]{u, v}; }
    }

    // ---- reflection (either loader)
    private static final java.util.Map<Object, float[]> BOUNDS = new java.util.HashMap<>();
    private static float[] bounds(Object sprite) throws Exception {
        float[] b = BOUNDS.get(sprite);
        if (b != null) return b;
        b = new float[]{call(sprite, "getU0", "m_118409_"), call(sprite, "getU1", "m_118410_"), call(sprite, "getV0", "m_118411_"), call(sprite, "getV1", "m_118412_")};
        BOUNDS.put(sprite, b);
        return b;
    }
    private static float call(Object o, String a, String b) throws Exception {
        for (String n : new String[]{a, b}) try { return (Float) o.getClass().getMethod(n).invoke(o); } catch (NoSuchMethodException ignored) { }
        throw new NoSuchMethodException(a);
    }
    private static final java.util.Map<Object, String> NAMES = new java.util.HashMap<>();
    static String name(Object sprite) {
        if (sprite == null) return null;
        String n = NAMES.get(sprite);
        if (n != null) return n;
        try {
            Object contents = null;
            for (Method m : sprite.getClass().getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("SpriteContents")) { contents = m.invoke(sprite); break; }
            if (contents != null)
                for (Method m : contents.getClass().getMethods())
                    if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("ResourceLocation")) { n = String.valueOf(m.invoke(contents)); break; }
        } catch (Throwable ignored) { }
        if (n == null) n = "";
        NAMES.put(sprite, n);
        return n;
    }
    static Object spriteOfQuad(Object quad) {
        try {
            for (Method m : quad.getClass().getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("TextureAtlasSprite")) return m.invoke(quad);
        } catch (Throwable ignored) { }
        return null;
    }
    private static Object stateOf(Object item) throws Exception {
        Object block = null;
        for (String n : new String[]{"getBlock", "m_40614_"}) try { block = item.getClass().getMethod(n).invoke(item); break; } catch (NoSuchMethodException ignored) { }
        if (block == null) return null;
        for (String n : new String[]{"defaultBlockState", "m_49966_"}) try { return block.getClass().getMethod(n).invoke(block); } catch (NoSuchMethodException ignored) { }
        return null;
    }
    private static Object sprite(Object state, String dir) throws Exception {
        if (state == null) return null;
        Class<?> mcC = Class.forName("net.minecraft.client.Minecraft");
        Object mc = null;
        for (String n : new String[]{"getInstance", "m_91087_"}) try { mc = mcC.getMethod(n).invoke(null); break; } catch (NoSuchMethodException ignored) { }
        Object disp = null;
        for (String n : new String[]{"getBlockRenderer", "m_91289_"}) try { disp = mcC.getMethod(n).invoke(mc); break; } catch (NoSuchMethodException ignored) { }
        Object model = null;
        for (Method m : disp.getClass().getMethods())
            if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getSimpleName().equals("BlockState") && m.getReturnType().getSimpleName().equals("BakedModel")) { model = m.invoke(disp, state); break; }
        if (model == null) return null;
        Method q = null;
        for (Method m : model.getClass().getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 3 && java.util.List.class.isAssignableFrom(m.getReturnType()) && p[1].isEnum()) { q = m; break; }
        }
        if (q == null) return null;
        Object d = null;
        for (Object c : q.getParameterTypes()[1].getEnumConstants()) if (((Enum<?>) c).name().equals(dir)) d = c;
        Object rnd = null;
        try {
            Class<?> rs = Class.forName("net.minecraft.util.RandomSource");
            for (String n : new String[]{"create", "m_216327_"}) try { rnd = rs.getMethod(n).invoke(null); break; } catch (NoSuchMethodException ignored) { }
        } catch (Throwable ignored) { }
        java.util.List<?> qs = null;
        try { qs = (java.util.List<?>) q.invoke(model, state, d, rnd); } catch (Throwable ignored) { }
        if (qs == null || qs.isEmpty()) try { qs = (java.util.List<?>) q.invoke(model, state, null, rnd); } catch (Throwable ignored) { }
        if (qs == null || qs.isEmpty()) {                                   // (a model that only gives its faces unculled: the one facing that way)
            for (Object c : q.getParameterTypes()[1].getEnumConstants()) { try { qs = (java.util.List<?>) q.invoke(model, state, c, rnd); } catch (Throwable ignored) { } if (qs != null && !qs.isEmpty()) break; }
        }
        if (qs == null || qs.isEmpty()) {
            for (Method m : model.getClass().getMethods())                  // (its particle picture, at the least)
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("TextureAtlasSprite")) return m.invoke(model);
            return null;
        }
        return spriteOfQuad(qs.get(0));
    }
}
