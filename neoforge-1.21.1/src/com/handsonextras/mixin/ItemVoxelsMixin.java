package com.handsonextras.mixin;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The picture Hands-On reads for an item to lay it on the board (and in your hand there). Hands-On gives up on any
 * item it can't find a flat picture for, and the item is invisible. Here, every item gets one:
 *  - an item we made 3D (the buckets): its original flat model's picture;
 *  (blocks are left exactly as Hands-On does them)
 *  - any other item with a 3D model and no flat picture under the usual name (any mod's): its model's own texture.
 */
@Mixin(targets = "com.pockyl.handson_delight.client.ItemVoxels", remap = false)
public abstract class ItemVoxelsMixin {
    @Unique private static ItemStack hox$reading = ItemStack.EMPTY;
    @Unique private static BakedModel hox$model;

    @org.spongepowered.asm.mixin.Shadow(remap = false)
    private static TextureAtlasSprite flatTexture(net.minecraft.world.item.Item item) { return null; }

    @Inject(method = "read", at = @At(value = "HEAD", remap = false), remap = false, require = 0)
    private static void hox$readStart(ItemStack s, BakedModel m, CallbackInfoReturnable<?> ci) { hox$reading = s; hox$model = m; }

    /** No flat picture under the usual name: the model's own texture instead (never nothing). */
    @Redirect(method = "read", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lcom/pockyl/handson_delight/client/ItemVoxels;flatTexture(Lnet/minecraft/world/item/Item;)Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"))
    private static TextureAtlasSprite hox$flat(net.minecraft.world.item.Item item) {
        TextureAtlasSprite s = flatTexture(item);
        if (s != null) return s;
        if (item instanceof net.minecraft.world.item.BlockItem) return null;   // blocks: exactly Hands-On's own way (its block spot, cut lines and all)
        try { if (hox$model != null) return hox$model.getParticleIcon(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return null;
    }

    @Redirect(method = "read", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lnet/minecraft/client/resources/model/BakedModel;getParticleIcon()Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"))
    private static TextureAtlasSprite hox$picture(BakedModel model) {
        try {
            BakedModel was = com.handsonextras.forge.EdBuckets.original(hox$reading.getItem());
            if (was != null) return was.getParticleIcon();                         // our 3D bucket: its flat picture
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return model.getParticleIcon();
    }

    @Redirect(method = "read", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lnet/minecraft/client/resources/model/BakedModel;isGui3d()Z"))
    private static boolean hox$is3d(BakedModel model) {
        try {
            if (com.handsonextras.forge.EdBuckets.original(hox$reading.getItem()) != null) return false;   // read the flat picture
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return model.isGui3d();
    }
}
