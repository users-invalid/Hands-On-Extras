package com.handsonextras.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A chopping block's marker (ChopShow): drawn as what lies on the block, with the close-up's models (ChopOut). */
@Mixin(targets = "net.minecraft.client.renderer.entity.EntityRenderDispatcher", remap = false)
public abstract class ChopOutMixin {
    @Inject(method = {"render", "m_114384_"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hox$chopOut(net.minecraft.world.entity.Entity e, double x, double y, double z, float yaw, float pt,
                             com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, int light, CallbackInfo ci) {
        if (com.handsonextras.client.ChopOut.draw(e, x, y, z, ps, buf, light)) ci.cancel();
    }
}
