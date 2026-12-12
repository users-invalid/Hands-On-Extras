package com.handsonextras.client;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/** Under any axe (like the knife's edge line): which key turns a log into a chopping block. */
public final class AxeTip {
    private AxeTip() { }
    public static void register() {
        try {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                    net.minecraftforge.event.entity.player.ItemTooltipEvent.class, AxeTip::tooltip);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void tooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent e) {
        try {
            ItemStack s = e.getItemStack();
            if (s == null || s.m_41619_() || e.getToolTip() == null) return;
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null || !k.m_135815_().endsWith("_axe") || k.m_135815_().endsWith("pickaxe")) return;
            e.getToolTip().add(Component.m_237113_("§6Press §e" + Keys.name(Keys.CARVE) + "§6 at a log to make a chopping block"));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
