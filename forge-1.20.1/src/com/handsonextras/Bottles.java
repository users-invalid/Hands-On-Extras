package com.handsonextras;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraftforge.registries.ForgeRegistries;

/** Anything that comes in a glass bottle, from any mod, is poured into the pot like milk or honey:
 *  potions, and any item whose leftover is an empty glass bottle. Used on both sides (the server decides
 *  that poured things sink into the broth; the client plays the pour). */
import com.pockyl.handson_delight.KitchenTags;

public final class Bottles {
    private Bottles() { }

    /** Replaces KitchenTags.is(stack, tag) where the "poured" tag is checked. */
    public static boolean is(ItemStack stack, TagKey<Item> tag) {
        if (KitchenTags.is(stack, tag)) return true;
        return tag == KitchenTags.POURED && (bottled(stack) || bucketed(stack));
    }

    private static final java.util.Map<Item, Boolean> known = new java.util.concurrent.ConcurrentHashMap<>();

    public static boolean bottled(ItemStack stack) {
        if (stack == null || stack.m_41619_()) return false;
        Item item = stack.m_41720_();
        if (item == null) return false;
        Boolean b = known.get(item);
        if (b == null) { b = check(stack, item); known.put(item, b); }
        return b;
    }

    /** A bucket of something to pour (Extra Delight's caramel, chocolate, ...): leaves an empty bucket behind. */
    public static boolean bucketed(ItemStack stack) {
        if (stack == null || stack.m_41619_()) return false;
        Item item = stack.m_41720_();
        Boolean b = knownBucket.get(item);
        if (b == null) {
            b = false;
            try {
                ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
                String k = key == null ? "" : key.toString();
                if (k.startsWith("extradelight:") && k.endsWith("_fluid_bucket")) b = true;
                else if (!"minecraft:bucket".equals(k)) {
                    ItemStack left = stack.getCraftingRemainingItem();
                    ResourceLocation lk = left == null || left.m_41619_() ? null : ForgeRegistries.ITEMS.getKey(left.m_41720_());
                    b = lk != null && "minecraft:bucket".equals(lk.toString());
                }
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            knownBucket.put(item, b);
        }
        return b;
    }
    private static final java.util.Map<Item, Boolean> knownBucket = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean check(ItemStack stack, Item item) {
        try {
            if (item instanceof PotionItem) return true;
            ItemStack left = stack.getCraftingRemainingItem();
            if (left == null || left.m_41619_()) return false;
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(left.m_41720_());
            return key != null && "minecraft:glass_bottle".equals(key.toString());
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return false;
        }
    }
}
