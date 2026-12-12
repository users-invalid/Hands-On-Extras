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
            if (c == null || c.m_41619_() || !isEgg(c)) return false;
            c.m_41774_(1);
            if (c.m_41619_()) {
                try {
                    java.lang.reflect.Method set = ah.getDeclaredMethod("setCarried", Player.class, ItemStack.class);
                    set.setAccessible(true);
                    set.invoke(null, player, ItemStack.f_41583_);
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
        if (s == null || s.m_41619_()) return false;
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null) return false;
            String p = k.m_135815_();
            if (p.equals("kelp") || p.equals("dried_kelp")) return true;
            if (!p.contains("seaweed") && !p.contains("kelp")) return false;
            for (String no : new String[]{"block", "salad", "soup", "roll", "wrap", "sushi", "bowl", "stew", "chips", "snack", "bucket"})
                if (p.contains(no)) return false;
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    public static boolean isEgg(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null) return false;
            String p = k.m_135815_();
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
            if (carried != null && !carried.m_41619_()) return false;          // already holding something
            Inventory pi = player.m_150109_();
            int idx = inv.index();
            ItemStack s = pi.m_8020_(idx);
            if (s == null || s.m_41619_()) return false;
            ItemStack one = s.m_41620_(1);                                    // one off the stack; the rest stays put
            pi.m_6836_(idx, s);
            pi.m_6596_();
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
