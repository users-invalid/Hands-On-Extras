package com.handsonextras.client;

/**
 * Sodium / Embeddium only animate a texture once something tells them it's on screen (to save work). Diegesis draws
 * the bowls itself and doesn't, so the liquid in a bowl (soup at a pot) sat still. While you're at a station we say
 * so for the bowl liquids ourselves, every frame. Without Sodium / Embeddium: nothing to do.
 */
final class LiquidTick {
    private LiquidTick() { }
    private static final String[] SPRITES = {"block/bowl/fill_round", "block/bowl/fill", "block/bowl/soup_rich", "block/bowl/soup_liquid", "block/bowl/soup_anim"};
    private static Object[] sprites;
    private static java.lang.reflect.Method mark;
    private static Object markOn;
    private static boolean gaveUp;

    static void tick(net.minecraft.client.Minecraft mc) {
        if (gaveUp) return;
        try {
            if (mark == null) {
                // Sodium 0.6+ (1.21): an interface with an INSTANCE; Embeddium / older Sodium: a static method
                for (String cn : new String[]{"net.caffeinemc.mods.sodium.api.texture.SpriteUtil", "org.embeddedt.embeddium.api.render.texture.SpriteUtil",
                        "me.jellysquid.mods.sodium.client.render.texture.SpriteUtil"}) {
                    try {
                        Class<?> c = Class.forName(cn);
                        for (java.lang.reflect.Method m : c.getMethods())
                            if (m.getName().equals("markSpriteActive") && m.getParameterCount() == 1) { mark = m; break; }
                        if (mark == null) continue;
                        if (!java.lang.reflect.Modifier.isStatic(mark.getModifiers())) {
                            java.lang.reflect.Field f = c.getField("INSTANCE");
                            markOn = f.get(null);
                        }
                        break;
                    } catch (ClassNotFoundException ignored) { }
                }
                if (mark == null) { gaveUp = true; return; }
            }
            if (sprites == null) {
                java.lang.reflect.Method atlas = null;
                for (java.lang.reflect.Method k : mc.getClass().getMethods()) if (k.getName().equals("m_91258_") && k.getParameterCount() == 1) { atlas = k; break; }
                if (atlas == null) { gaveUp = true; return; }
                @SuppressWarnings("unchecked")
                java.util.function.Function<net.minecraft.resources.ResourceLocation, Object> f =
                        (java.util.function.Function<net.minecraft.resources.ResourceLocation, Object>) atlas.invoke(mc, new net.minecraft.resources.ResourceLocation("minecraft", "textures/atlas/blocks.png"));
                sprites = new Object[SPRITES.length];
                for (int i = 0; i < SPRITES.length; i++) sprites[i] = f.apply(new net.minecraft.resources.ResourceLocation("handson_delight", SPRITES[i]));
            }
            for (Object s : sprites) if (s != null) mark.invoke(markOn, s);
        } catch (Throwable t) { gaveUp = true; com.handsonextras.HO.oops(t); }
    }
    /** (a resource reload) look the pictures up again. */
    static void forget() { sprites = null; }
}
