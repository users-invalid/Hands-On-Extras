package com.handsonextras.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** At a chopping block: its world displays (ChopShow) aren't drawn over the close-up. */
@Mixin(targets = "net.minecraft.client.renderer.entity.EntityRenderDispatcher", remap = false)
public abstract class ChopHideMixin {
    @Inject(method = {"shouldRender", "m_114397_"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hox$hide(net.minecraft.world.entity.Entity e, net.minecraft.client.renderer.culling.Frustum f, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (com.handsonextras.client.ChopHide.hide(e)) cir.setReturnValue(false);
    }
}
