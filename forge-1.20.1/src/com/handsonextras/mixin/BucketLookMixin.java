package com.handsonextras.mixin;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 3D buckets off (config): outside the stations a bucket is drawn with its normal flat model; at a station it stays 3D. */
@Mixin(targets = "net.minecraft.client.renderer.entity.ItemRenderer", remap = false)
public abstract class BucketLookMixin {
    @Inject(method = {"getModel", "m_174264_"}, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void hox$flat(ItemStack s, net.minecraft.world.level.Level l, net.minecraft.world.entity.LivingEntity e, int seed, CallbackInfoReturnable<BakedModel> cir) {
        BakedModel f = com.handsonextras.forge.EdBuckets.flatOutside(s);
        if (f != null) cir.setReturnValue(f);
    }
}
