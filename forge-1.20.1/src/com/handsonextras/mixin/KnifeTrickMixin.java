package com.handsonextras.mixin;

import com.pockyl.diegesis.api.client.StationView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After the board places the knife each frame: our knife tricks on top (KnifeTricks). */
@Mixin(targets = "com.pockyl.handson_delight.client.BoardBehavior", remap = false)
public abstract class KnifeTrickMixin {
    @Inject(method = "moveKnife", at = @At(value = "RETURN"), remap = false, require = 0)
    private void hod$knifeTricks(StationView view, float dt, CallbackInfo ci) { com.handsonextras.HO.live("KnifeTrickMixin.hod$knifeTricks");
        if (!com.handsonextras.HO.onScreen(view)) return;
        try { com.handsonextras.client.KnifeTricks.after(this, view); } catch (Throwable ignored) { }
    }

    /** The board's chop: a dull knife glances off first (KnifeTricks.chopping, KnifeWear); the rhythm's counted there too. */
    @Inject(method = "chop", at = @At(value = "HEAD"), cancellable = true, remap = false, require = 0)
    private void hox$chop(StationView view, CallbackInfo ci) { com.handsonextras.HO.live("KnifeTrickMixin.hox$chop");
        if (!com.handsonextras.HO.onScreen(view)) return;
        try { if (com.handsonextras.client.KnifeTricks.chopping(this, view)) ci.cancel(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** A tool stroke landing (Hands-On sends the cut from here too): not without the knife in your hand. */
    @Inject(method = "impact", at = @At(value = "HEAD"), cancellable = true, remap = false, require = 0)
    private void hox$impact(StationView view, CallbackInfo ci) { com.handsonextras.HO.live("KnifeTrickMixin.hox$impact");
        if (!com.handsonextras.HO.onScreen(view)) return;
        try { if (com.handsonextras.client.KnifeTricks.needsKnifeInHand(this, view)) ci.cancel(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** The knife only counts as on a line when it really is (was 1.4 food px either side: it snapped on from too far). */
    @ModifyConstant(method = "moveKnife", constant = @Constant(floatValue = 1.4F), remap = false, require = 0)
    private float hod$onLine(float was) { com.handsonextras.HO.live("KnifeTrickMixin.hod$onLine"); return 0.6F; }
}
