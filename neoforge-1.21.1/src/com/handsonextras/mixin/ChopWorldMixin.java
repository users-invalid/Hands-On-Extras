package com.handsonextras.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After a station's scene is drawn in the world: an axe left stuck in a chopping block's log (ChopWorld). */
@Mixin(targets = "com.pockyl.diegesis.impl.client.render.SceneRenderer", remap = false)
public abstract class ChopWorldMixin {
    @Inject(method = "renderStation", at = @At("HEAD"), remap = false, require = 0)
    private static void hox$stuckAxe(com.pockyl.diegesis.impl.client.ClientStation station, com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.world.phys.Vec3 cam,
                                     net.minecraft.client.renderer.MultiBufferSource buf, net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        com.handsonextras.client.ChopWorld.render(station, ps, cam, buf, level);
    }
}
