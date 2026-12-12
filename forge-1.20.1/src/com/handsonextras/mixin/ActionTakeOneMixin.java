package com.handsonextras.mixin;

import com.pockyl.diegesis.api.station.StationContext;
import com.pockyl.diegesis.api.station.StationLogic;
import com.pockyl.diegesis.impl.action.StationAction;
import com.handsonextras.station.TakeOne;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The food bag's "take one" click (see TakeOne): handled here, on the server and in your client's prediction alike. */
@Mixin(targets = "com.pockyl.diegesis.impl.action.ActionHandler", remap = false)
public abstract class ActionTakeOneMixin {
    @Inject(method = "click", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hod$takeOne(StationContext ctx, StationLogic logic, Player player, StationAction.Click click,
                                    CallbackInfoReturnable<Boolean> cir) { com.handsonextras.HO.live("ActionTakeOneMixin.hod$takeOne");
        if (click.button() != TakeOne.BUTTON) return;
        cir.setReturnValue(TakeOne.take(player, click.target()));
    }
}
