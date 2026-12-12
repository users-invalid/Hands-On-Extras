package com.handsonextras.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands On Vanilla's anvil: a click on the result no longer brings its hammer in by itself (AnvilHammer: you use it). */
@Mixin(targets = "com.pockyl.handson_vanilla.client.AnvilBehavior", remap = false)
public abstract class AnvilEventMixin {
    @Inject(method = "onEvent", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hox$byHand(com.pockyl.diegesis.api.client.StationView view, com.pockyl.diegesis.api.event.SceneEvent event, CallbackInfo ci) {
        if (com.handsonextras.client.AnvilHammer.resultClick(view, event)) ci.cancel();
    }
}
