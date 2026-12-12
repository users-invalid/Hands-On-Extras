package com.handsonextras.station;

import com.pockyl.diegesis.impl.action.StationAction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Taking exactly one piece of food out of the bag, done in one step on the server (and the same step predicted on
 * your side). Before, it was a right-click (half the stack) followed by right-clicks putting one back each; when the
 * two sides saw different counts, the put-backs ran past one and the next click picked up half the stack again.
 */
public final class TakeOne {
    /** The click "button" that means: take one. (Diegesis itself only uses 0 and 1.) */
    public static final int BUTTON = 7;

    /** The click "button" that means: the egg you're holding is used up (the cutting board's secret). */
    public static final int EGG_BUTTON = 8;

    private TakeOne() { }

    /** Uses up one of the eggs you're holding (on the server, and your side's prediction of it). */
    public static boolean useEgg(Player player) {
        try {
            Class<?> ah = Class.forName("com.pockyl.diegesis.impl.action.ActionHandler");
            java.lang.reflect.Method carriedM = ah.getMethod("carried", Player.class);
            ItemStack c = (ItemStack) carriedM.invoke(null, player);
            if (c == null || c.isEmpty() || !isEgg(c)) return false;
            c.shrink(1);
            if (c.isEmpty()) {
                try {
                    java.lang.reflect.Method set = ah.getDeclaredMethod("setCarried", Player.class, ItemStack.class);
                    set.setAccessible(true);
                    set.invoke(null, player, ItemStack.EMPTY);
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-EGG] couldn't use up the egg: " + t);
            return false;
        }
    }

    /** Kelp for the board's other secret: kelp, dried kelp, seaweed (not the blocks or dishes made from them). */
    public static boolean isKelp(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null) return false;
            String p = k.getPath();
            if (p.equals("kelp") || p.equals("dried_kelp")) return true;
            if (!p.contains("seaweed") && !p.contains("kelp")) return false;
            for (String no : new String[]{"block", "salad", "soup", "roll", "wrap", "sushi", "bowl", "stew", "chips", "snack", "bucket"})
                if (p.contains(no)) return false;
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    public static boolean isEgg(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null) return false;
            String p = k.getPath();
            if (p.equals("egg")) return true;
            if (!p.contains("egg")) return false;
            for (String no : new String[]{"spawn", "fried", "cooked", "boiled", "scrambled", "plant", "nog", "roll", "salad",
                    "sandwich", "toast", "benedict", "omelet", "omelette", "_eggs", "deviled", "poached", "custard"})
                if (p.contains(no)) return false;
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    public static boolean take(Player player, Object target) {
        try {
            if (!(target instanceof StationAction.Target.Inventory inv)) return false;
            ItemStack carried = carried(player);
            if (carried != null && !carried.isEmpty()) return false;          // already holding something
            Inventory pi = player.getInventory();
            int idx = inv.index();
            ItemStack s = pi.getItem(idx);
            if (s == null || s.isEmpty()) return false;
            ItemStack one = s.split(1);                                    // one off the stack; the rest stays put
            pi.setItem(idx, s);
            pi.setChanged();
            setCarried(player, one);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BAG] take one failed: " + t);
            return false;
        }
    }

    /** What the player holds on the cursor, the way the station sees it (a furnace holds it in its own menu). */
    private static ItemStack carried(Player player) throws Exception {
        Class<?> ah = Class.forName("com.pockyl.diegesis.impl.action.ActionHandler");
        return (ItemStack) ah.getMethod("carried", Player.class).invoke(null, player);
    }
    private static void setCarried(Player player, ItemStack s) throws Exception {
        Class<?> ah = Class.forName("com.pockyl.diegesis.impl.action.ActionHandler");
        java.lang.reflect.Method set = ah.getDeclaredMethod("setCarried", Player.class, ItemStack.class);
        set.setAccessible(true);
        set.invoke(null, player, s);
    }
}
