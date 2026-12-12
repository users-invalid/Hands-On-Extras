package com.handsonextras.client;

import net.minecraft.client.KeyMapping;

/** Our keys, in Options > Controls ("Hands On Extras"): change them there. */
public final class Keys {
    private Keys() { }
    private static final String CAT = "Hands On Extras";
    public static final KeyMapping CARVE = new KeyMapping("Carve chopping block", 82, CAT);   // R
    public static final KeyMapping FISH = new KeyMapping("Take fish off spear", 71, CAT);                  // G
    public static final KeyMapping TRICK = new KeyMapping("Knife tricks", 82, CAT);   // R
    public static final KeyMapping BAGSET = new KeyMapping("Reset bag setup", 66, CAT);   // B
    public static final KeyMapping MASTERY = new KeyMapping("Mastery", 77, CAT);   // M
    public static final KeyMapping LODGE = new KeyMapping("Leave axe in log", 82, CAT);   // R
    public static final KeyMapping SETTINGS = new KeyMapping("Settings", -1, CAT);   // (none: set one in Controls; or Mods > Hands On Extras > Config)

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
        switch (c) { case 32: return "Space"; case 340: return "L-Shift"; case 341: return "L-Ctrl"; case 342: return "L-Alt"; case 258: return "Tab"; default: return "key " + c; }
    }
    /** The left mouse button is held right now. */
    public static boolean leftMouse() {
        try { return org.lwjgl.glfw.GLFW.glfwGetMouseButton(net.minecraft.client.Minecraft.getInstance().getWindow().getWindow(), 0) == 1; } catch (Throwable t) { return false; }
    }
}
