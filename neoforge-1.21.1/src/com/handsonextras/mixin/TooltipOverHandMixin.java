package com.handsonextras.mixin;

import com.handsonextras.client.HandCursor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/**
 * The name that pops up when you hover something in a station (the recipe book's items, ...): Diegesis draws it
 * before your hand, so the hand covered it. While the hand is drawn, the tip is held back and drawn after the hand.
 */
@Mixin(targets = "com.pockyl.diegesis.impl.client.focus.FocusScreen", remap = false)
public abstract class TooltipOverHandMixin {
    @Redirect(method = "renderScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;renderTooltip(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;II)V", remap = false),
            remap = false, require = 0)
    private void hod$tip(GuiGraphics g, Font font, Component c, int x, int y) { com.handsonextras.HO.live("TooltipOverHandMixin.hod$tip");
        if (!HandCursor.holdTooltip(font, c, null, x, y)) g.renderTooltip(font, c, x, y);
    }

    @Redirect(method = "renderScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;renderComponentTooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;II)V", remap = false),
            remap = false, require = 0)
    private void hod$tips(GuiGraphics g, Font font, List<Component> l, int x, int y) { com.handsonextras.HO.live("TooltipOverHandMixin.hod$tips");
        if (!HandCursor.holdTooltip(font, null, l, x, y)) g.renderComponentTooltip(font, l, x, y);
    }

    @Redirect(method = "renderScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;renderTooltip(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;II)V", remap = false),
            remap = false, require = 0)
    private void hod$tipItem(GuiGraphics g, Font font, net.minecraft.world.item.ItemStack s, int x, int y) { com.handsonextras.HO.live("TooltipOverHandMixin.hod$tipItem");
        if (!HandCursor.holdTooltipItem(font, s, x, y)) g.renderTooltip(font, s, x, y);
    }

    @Redirect(method = "renderScreen", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;renderTooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;II)V", remap = false),
            remap = false, require = 0)
    private void hod$tipLines(GuiGraphics g, Font font, List<? extends net.minecraft.util.FormattedCharSequence> l, int x, int y) { com.handsonextras.HO.live("TooltipOverHandMixin.hod$tipLines");
        if (!HandCursor.holdTooltipLines(font, l, x, y)) g.renderTooltip(font, l, x, y);
    }
}
