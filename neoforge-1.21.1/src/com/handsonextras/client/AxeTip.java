package com.handsonextras.client;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/** Under any axe (like the knife's edge line): which key turns a log into a chopping block. */
public final class AxeTip {
    private AxeTip() { }
    public static void register() {
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.NORMAL, false,
                    net.neoforged.neoforge.event.entity.player.ItemTooltipEvent.class, AxeTip::tooltip);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void tooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent e) {
        try {
            ItemStack s = e.getItemStack();
            if (s == null || s.isEmpty() || e.getToolTip() == null) return;
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null || !k.getPath().endsWith("_axe") || k.getPath().endsWith("pickaxe")) return;
            e.getToolTip().add(Component.literal("§6Press §e" + Keys.name(Keys.CARVE) + "§6 at a log to make a chopping block"));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
