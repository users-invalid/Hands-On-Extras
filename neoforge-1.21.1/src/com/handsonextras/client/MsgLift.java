package com.handsonextras.client;

/**
 * With the food bag off, Hands-On's own item strip sits at the bottom of the screen, right where the game shows its
 * action-bar messages (chopping mastery, clean splits...). While a station is open with the bag off, the message is
 * taken off the action bar and shown higher up instead, in our style.
 */
public final class MsgLift {
    private MsgLift() {}
    private static java.lang.reflect.Field fGui, fMsg, fTime;
    private static boolean failed;
    private static java.lang.reflect.Method mGet, mStation;
    private static String text; private static long until;

    private static boolean stationOpen() {
        try {
            if (mGet == null) mGet = Class.forName("com.pockyl.diegesis.impl.client.focus.FocusController").getMethod("get");
            Object fc = mGet.invoke(null);
            if (fc == null) return false;
            if (mStation == null) mStation = fc.getClass().getMethod("station");
            return mStation.invoke(fc) != null;
        } catch (Throwable t) { return false; }
    }

    private static void find(Object mc) throws Exception {
        for (java.lang.reflect.Field f : mc.getClass().getDeclaredFields())
            if (f.getType().getSimpleName().equals("Gui")) { fGui = f; f.setAccessible(true); break; }
        if (fGui == null) throw new IllegalStateException("no gui");
        java.lang.reflect.Field[] fs = fGui.getType().getDeclaredFields();
        for (int i = 0; i + 1 < fs.length; i++)       // (the message, and its timer declared right after it)
            if (!java.lang.reflect.Modifier.isStatic(fs[i].getModifiers()) && net.minecraft.network.chat.Component.class.isAssignableFrom(fs[i].getType()) && fs[i + 1].getType() == int.class) {
                fMsg = fs[i]; fTime = fs[i + 1]; fMsg.setAccessible(true); fTime.setAccessible(true); return;
            }
        throw new IllegalStateException("no overlay message");
    }

    /** A station is open with the bag off: Hands-On's item strip is along the bottom of the screen. */
    public static boolean stripShown(net.minecraft.client.Minecraft mc) {
        try { return stationOpen() && !com.handsonextras.Config.useBag(); } catch (Throwable t) { return false; }
    }
    /** (each frame, on the HUD) W, H: the gui's size. */
    static void frame(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.Minecraft mc, float W, float H) {
        if (failed) return;
        try {
            if (fGui == null) find(mc);
            boolean lift = stationOpen() && !com.handsonextras.Config.useBag();
            if (lift) {
                Object gui = fGui.get(mc);
                int t = fTime.getInt(gui);
                Object m = fMsg.get(gui);
                if (t > 0 && m instanceof net.minecraft.network.chat.Component c) {
                    text = c.getString(); until = System.currentTimeMillis() + t * 50L;
                    fTime.setInt(gui, 0);                                // (taken off the action bar)
                }
            }
            if (text == null) return;
            if (!lift || System.currentTimeMillis() > until || text.isEmpty()) { text = null; return; }
            ChopBlock.hint(g, mc, W, H - 26.0F, text);   // (hint itself goes above the strip; this sits just above the hints)
        } catch (Throwable t) { failed = true; com.handsonextras.HO.warn("[HOD] can't move action-bar messages: " + t); }
    }
}
