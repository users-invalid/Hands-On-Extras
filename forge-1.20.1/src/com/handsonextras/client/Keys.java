package com.handsonextras.client;

import net.minecraft.client.KeyMapping;

/** Our keys, in Options > Controls ("Hands On Extras"): change them there. */
public final class Keys {
    private Keys() { }
    private static final String CAT = "key.categories.handsonextras";
    public static final KeyMapping CARVE = new KeyMapping("key.handsonextras.carve", 82, CAT);   // R
    public static final KeyMapping FISH = new KeyMapping("key.handsonextras.fish", 71, CAT);                  // G
    public static final KeyMapping TRICK = new KeyMapping("key.handsonextras.tricks", 82, CAT);   // R
    public static final KeyMapping BAGSET = new KeyMapping("key.handsonextras.bagset", 66, CAT);   // B
    public static final KeyMapping MASTERY = new KeyMapping("key.handsonextras.mastery", 77, CAT);   // M
    public static final KeyMapping LODGE = new KeyMapping("key.handsonextras.lodge", 82, CAT);   // R
    public static final KeyMapping SETTINGS = new KeyMapping("key.handsonextras.settings", -1, CAT);   // (none: set one in Controls; or Mods > Hands On Extras > Config)

    public static void register() {
        try {
            net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(
                    net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, net.minecraftforge.client.event.RegisterKeyMappingsEvent.class,
                    e -> { e.register(CARVE); e.register(FISH); e.register(TRICK); e.register(LODGE); e.register(BAGSET); e.register(MASTERY); e.register(SETTINGS); });
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** The key it's set to (GLFW code). */
    public static int code(KeyMapping k) {
        try { return k.getKey().getValue(); } catch (Throwable t) { return k == FISH ? 71 : 82; }
    }
    /** Is it held right now (polled, so it works with any screen open: the kitchen's own screens too). */
    public static boolean down(KeyMapping k) {
        int c = code(k);
        if (c < 0) return false;
        try { return org.lwjgl.glfw.GLFW.glfwGetKey(net.minecraft.client.Minecraft.getInstance().getWindow().getWindow(), c) == 1; } catch (Throwable t) { return false; }
    }
    /** Its name, for hints ("R", "G", ...). */
    public static String name(KeyMapping k) {
        int c = code(k);
        try {
            String n = org.lwjgl.glfw.GLFW.glfwGetKeyName(c, 0);
            if (n != null && !n.isEmpty()) return n.toUpperCase(java.util.Locale.ROOT);
        } catch (Throwable ignored) { }
        switch (c) { case 32: return Tr.t("key.space"); case 340: return Tr.t("key.left_shift"); case 341: return Tr.t("key.left_ctrl"); case 342: return Tr.t("key.left_alt"); case 258: return Tr.t("key.tab"); default: return Tr.t("key.code", c); }
    }
    /** The left mouse button is held right now. */
    public static boolean leftMouse() {
        try { return org.lwjgl.glfw.GLFW.glfwGetMouseButton(net.minecraft.client.Minecraft.getInstance().getWindow().getWindow(), 0) == 1; } catch (Throwable t) { return false; }
    }
}
