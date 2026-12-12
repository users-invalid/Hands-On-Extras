package com.handsonextras.mixin;

import com.handsonextras.client.BowlLook;
import com.handsonextras.client.HandCursor;
import com.pockyl.diegesis.api.client.Floater;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.Optional;

/** The pots: the ladle follows the mouse, pours from bottles, the pot's chunks remembered for the bowl. */
@Mixin(targets = "com.pockyl.handson_delight.client.PotBehavior", remap = false)
public abstract class PotBehaviorMixin {
    @Redirect(method = "pieces", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/CookedPieces;of(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;I)Ljava/util/List;"))
    private List<Floater> hox$pieces(Level level, ItemStack stack, int color) { com.handsonextras.HO.live("PotBehaviorMixin.hox$pieces");
        return BowlLook.pieces(level, stack, color);
    }

    @Redirect(method = "moveSpoon", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lcom/pockyl/diegesis/api/client/StationView;cursorOn(F)Ljava/util/Optional;"))
    private Optional<Vector3f> hox$spoon(StationView st, float y) { com.handsonextras.HO.live("PotBehaviorMixin.hox$spoon");
        if (!com.handsonextras.HO.onScreen(st)) return st.cursorOn(y);
        return HandCursor.spoonCursor(st, y);
    }

    @Redirect(method = "drift", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/KitchenMotions$Motion;frame(Lcom/pockyl/diegesis/api/client/StationView;F)Z"))
    private boolean hox$motion(@org.spongepowered.asm.mixin.injection.Coerce Object m, StationView st, float dt) { com.handsonextras.HO.live("PotBehaviorMixin.hox$motion");
        if (!com.handsonextras.HO.onScreen(st)) {
            com.handsonextras.HO.foreign = true;
            try { return com.handsonextras.HO.motionFrame(m, st, dt); } finally { com.handsonextras.HO.foreign = false; }
        }
        return HandCursor.motionFrame(m, st, dt);
    }

    @ModifyConstant(method = "onEvent", remap = false, require = 0, constant = @Constant(floatValue = 0.3F))
    private float hox$strokeHold(float was) { com.handsonextras.HO.live("PotBehaviorMixin.hox$strokeHold"); return 0.0F; }
}
