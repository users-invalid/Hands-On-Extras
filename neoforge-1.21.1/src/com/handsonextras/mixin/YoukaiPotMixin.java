package com.handsonextras.mixin;

import com.pockyl.diegesis.api.client.StationView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Gensokyo Delight's pots (Youkai's Homecoming: the stockpot, small and short pots): bottles and buckets poured in
 * the same way as at the cooking pot, the ladle held like the cooking pot's, and the timer where ours is; (our pour: the bucket and your arm in 3D, the cork, the stream), not the plain one.
 */
@Mixin(targets = "com.pockyl.handson_delight.client.YoukaiPotBehavior", remap = false)
public abstract class YoukaiPotMixin {
    /** The ladle: your hand stays on it and it follows how far you move the mouse, as at the cooking pot. */
    @Redirect(method = "moveSpoon", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lcom/pockyl/diegesis/api/client/StationView;cursorOn(F)Ljava/util/Optional;"))
    private java.util.Optional<org.joml.Vector3f> hox$spoon(StationView st, float y) { com.handsonextras.HO.live("YoukaiPotMixin.hox$spoon");
        if (!com.handsonextras.HO.onScreen(st)) return st.cursorOn(y);
        return com.handsonextras.client.HandCursor.spoonCursor(st, y, "body", 3.0F);
    }

    @Redirect(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/KitchenMotions$Motion;frame(Lcom/pockyl/diegesis/api/client/StationView;F)Z"))
    private boolean hox$motion(@org.spongepowered.asm.mixin.injection.Coerce Object m, StationView st, float dt) { com.handsonextras.HO.live("YoukaiPotMixin.hox$motion");
        if (!com.handsonextras.HO.onScreen(st)) {
            com.handsonextras.HO.foreign = true;
            try { return com.handsonextras.HO.motionFrame(m, st, dt); } finally { com.handsonextras.HO.foreign = false; }
        }
        return com.handsonextras.client.HandCursor.motionFrame(m, st, dt);
    }
}
