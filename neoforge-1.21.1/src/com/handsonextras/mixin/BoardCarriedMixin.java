package com.handsonextras.mixin;

import com.pockyl.diegesis.api.client.StationView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The board shows what you're holding (the big piece lying on it) unless its knife or tool is out; it sets that every
 * frame, after our own code has run. While the egg or kelp secret plays, what you hold stays hidden (it's in your
 * fist, small, instead).
 */
@Mixin(targets = "com.pockyl.handson_delight.client.BoardBehavior", remap = false)
public abstract class BoardCarriedMixin {
    @Redirect(method = {"moveKnife", "moveTool"}, at = @At(value = "INVOKE",
            target = "Lcom/pockyl/diegesis/api/client/StationView;setCarriedHidden(Z)V", remap = false),
            remap = false, require = 0)
    private void hod$carriedHidden(StationView view, boolean hide) { com.handsonextras.HO.live("BoardCarriedMixin.hod$carriedHidden");
        boolean secret = false;
        try { if (com.handsonextras.HO.onScreen(view)) secret = com.handsonextras.client.HandCursor.secretBusy(); } catch (Throwable ignored) { }
        view.setCarriedHidden(hide || secret);
    }
}
