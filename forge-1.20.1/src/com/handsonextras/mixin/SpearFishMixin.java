package com.handsonextras.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Spearfishing (Spears): a spear with a fish on it is drawn with the fish skewered just under its point: in your
 * hand, in third person, on the ground, in your inventory. Drawn in the spear's own space, so it stays on the point
 * whatever the spear does.
 */
@Mixin(targets = "net.minecraft.client.renderer.entity.ItemRenderer", remap = false)
public abstract class SpearFishMixin {
    /** Taking the fish off: the spear slides down through your hand (before it's drawn: its first move into place). */
    @Inject(method = "m_115143_", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false, target = "Lcom/mojang/blaze3d/vertex/PoseStack;m_252880_(FFF)V", shift = At.Shift.BEFORE))
    private void hox$slide(ItemStack stack, ItemDisplayContext ctx, boolean left, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay, BakedModel model, CallbackInfo ci) {
        try { com.handsonextras.client.SpearLook.slideSpear(stack, ctx, pose, model); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    @Inject(method = "m_115143_", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false, target = "Lcom/mojang/blaze3d/vertex/PoseStack;m_85849_()V", shift = At.Shift.BEFORE))
    private void hox$fishOnSpear(ItemStack stack, ItemDisplayContext ctx, boolean left, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay, BakedModel model, CallbackInfo ci) {
        com.handsonextras.client.SpearLook.draw(this, stack, ctx, pose, buffers, light, model);
    }
}
