package com.handsonextras.mixin;

import com.handsonextras.client.BoardBowl;
import com.handsonextras.client.HandCursor;
import com.pockyl.diegesis.api.client.StationView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The cutting board: the hand's motions (pours from bottles and buckets), the bowl/dish on the board, the knife stroke. */
@Mixin(targets = "com.pockyl.handson_delight.client.BoardBehavior", remap = false)
public abstract class BoardBehaviorMixin {
    @Shadow(remap = false) private float strokeAge;
    @org.spongepowered.asm.mixin.Unique private StationView hox$toolAt;

    @org.spongepowered.asm.mixin.injection.Inject(method = "moveTool", at = @At(value = "HEAD", remap = false), remap = false, require = 0)
    private void hox$toolStart(StationView st, float dt, java.util.Optional<?> cur, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { hox$toolAt = st; }

    @Redirect(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/KitchenMotions$Motion;frame(Lcom/pockyl/diegesis/api/client/StationView;F)Z"))
    private boolean hox$motion(@org.spongepowered.asm.mixin.injection.Coerce Object m, StationView st, float dt) { com.handsonextras.HO.live("BoardBehaviorMixin.hox$motion");
        if (!com.handsonextras.HO.onScreen(st)) {
            com.handsonextras.HO.foreign = true;
            try { return com.handsonextras.HO.motionFrame(m, st, dt); } finally { com.handsonextras.HO.foreign = false; }
        }     // a board nearby, not yours: as it was
        return HandCursor.motionFrame(m, st, dt);
    }

    @Redirect(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/BoardBehavior;keepOnPile(Lcom/pockyl/diegesis/api/client/StationView;)V"))
    private void hox$pile(com.pockyl.handson_delight.client.BoardBehavior self, StationView st) { com.handsonextras.HO.live("BoardBehaviorMixin.hox$pile");
        BoardBowl.pile(self, st);
    }

    @Redirect(method = "moveTool", remap = false, require = 0,
            at = @At(value = "FIELD", opcode = 181, ordinal = 0, remap = false,
                    target = "Lcom/pockyl/handson_delight/client/BoardBehavior;strokeAge:F"))
    private void hox$stroke(com.pockyl.handson_delight.client.BoardBehavior self, float value) { com.handsonextras.HO.live("BoardBehaviorMixin.hox$stroke");
        if (!com.handsonextras.HO.onScreen(hox$toolAt)) { this.strokeAge = value; return; }     // not your board
        float dt = value - this.strokeAge;                        // (the board was adding dt)
        this.strokeAge = HandCursor.strokeStep(self, dt);
    }
}
