package com.handsonextras.mixin;

import com.handsonextras.Bottles;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Anything in a glass bottle (potions, modded drinks) and modded buckets pour into the pot like milk or honey:
 *  where the pot (server) and its looks (client) ask "is this poured?". */
@Mixin(targets = {"com.pockyl.handson_delight.station.PotLogic", "com.pockyl.handson_delight.client.KitchenLooks"}, remap = false)
public abstract class PouredTagMixin {
    @Redirect(method = {"sinks", "isPoured"}, remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/KitchenTags;is(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/tags/TagKey;)Z"))
    private static boolean hox$poured(ItemStack s, TagKey<Item> tag) { com.handsonextras.HO.live("PouredTagMixin.hox$poured"); return Bottles.is(s, tag); }
}
