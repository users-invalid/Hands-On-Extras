package com.handsonextras.mixin;

import com.handsonextras.client.HandCursor;
import com.pockyl.diegesis.api.client.StationView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The other stations that pour (the mixing bowl, Cuisine's board, Extra Delight's vat, the grill): a bottle in the
 *  recipe is uncorked and poured by you there too, the same as on the cutting board and the pot. */
@Mixin(targets = {"com.pockyl.handson_delight.client.BowlBehavior", "com.pockyl.handson_delight.client.CuisineBehavior", "com.pockyl.handson_delight.client.EdVatBehavior", "com.pockyl.handson_delight.client.GrillBehavior"}, remap = false)
public abstract class OtherPoursMixin {
    @Redirect(method = {"frame", "pours"}, remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/KitchenMotions$Motion;frame(Lcom/pockyl/diegesis/api/client/StationView;F)Z"))
    private boolean hox$motion(@org.spongepowered.asm.mixin.injection.Coerce Object m, StationView st, float dt) { com.handsonextras.HO.live("OtherPoursMixin.hox$motion");
        if (!com.handsonextras.HO.onScreen(st)) {
            com.handsonextras.HO.foreign = true;
            try { return com.handsonextras.HO.motionFrame(m, st, dt); } finally { com.handsonextras.HO.foreign = false; }
        }
        return HandCursor.motionFrame(m, st, dt);
    }
}
