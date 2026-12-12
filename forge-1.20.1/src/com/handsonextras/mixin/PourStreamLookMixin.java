package com.handsonextras.mixin;

import com.pockyl.diegesis.api.client.LiquidLook;
import com.handsonextras.client.StreamLook;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The bucket's pour stream only. Diegesis draws streams with a liquid texture full of little light dashes that scroll
 * down it; on dark syrup those read as lines across the pour. Ours uses a smooth texture whose streaks run along the
 * stream, and it holds through very short breaks instead of ending and restarting from the top.
 * (Which stream it is: read from the stream itself, no shadow fields.)
 */
@Mixin(targets = "com.pockyl.diegesis.impl.client.fx.PourStreams$Stream", remap = false)
public abstract class PourStreamLookMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/pockyl/diegesis/api/client/LiquidLook;sprite()Lnet/minecraft/resources/ResourceLocation;", remap = false),
            remap = false, require = 0)
    private ResourceLocation hod$sprite(LiquidLook look) { com.handsonextras.HO.live("PourStreamLookMixin.hod$sprite");
        if (StreamLook.ours(this)) { StreamLook.drawn(); return StreamLook.SPRITE; }
        StreamLook.other(this);
        return look.sprite();
    }

    @ModifyConstant(method = "update", constant = @Constant(floatValue = 0.2F), remap = false, require = 0)
    private float hod$stale(float stale) { com.handsonextras.HO.live("PourStreamLookMixin.hod$stale");
        return StreamLook.ours(this) ? StreamLook.stale(stale) : stale;
    }
}
