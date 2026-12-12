package com.handsonextras.mixin;

import com.handsonextras.client.HandCursor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Food that goes back into your inventory (shift-click, put back) flies into the food bag, not to where the old
 *  item bar used to be. Only the flying-item animation (Diegesis "Gains") is redirected; slot hit-testing is not. */
@Mixin(targets = "com.pockyl.diegesis.impl.client.focus.FocusScreen", remap = false)
public abstract class FocusScreenBagMixin {

    @Inject(method = "slotCenter", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hod$bagCenter(int slot, CallbackInfoReturnable<int[]> cir) { com.handsonextras.HO.live("FocusScreenBagMixin.hod$bagCenter");
        try {
            if (!com.handsonextras.Config.useBag()) return;                // (bag off: Diegesis' own strip, its own way)
            int[] p = HandCursor.bagTarget();
            if (p != null && HandCursor.fromGains()) cir.setReturnValue(p);
        } catch (Throwable ignored) { }
    }

    @Inject(method = "isSlotShown", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hod$bagShown(int slot, CallbackInfoReturnable<Boolean> cir) { com.handsonextras.HO.live("FocusScreenBagMixin.hod$bagShown");
        try {
            if (com.handsonextras.Config.useBag() && HandCursor.bagTarget() != null && HandCursor.fromGains()) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable ignored) { }
    }
}
