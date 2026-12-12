package com.handsonextras.forge;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.bus.api.EventPriority;

import java.util.Map;

/**
 * 3D buckets (client only), built in so no resource pack is needed.
 *
 * The bucket models and textures come from the "Fresh Buckets" pack (credit: cyberia), bundled under
 * handson_delight:item/freshbucket/*. Two things get the 3D look:
 *  - the vanilla buckets (water, lava, milk, powder snow, empty, and the fish buckets): their model is swapped
 *    once the models are baked;
 *  - Extra Delight's buckets: each gets a model of ours parented on our bundled 3D base, with the milk swapped for
 *    a liquid of our own in the bucket's colour, then swapped in the same way.
 */
public final class EdBuckets {
    private EdBuckets() {}

    /** The vanilla buckets we make 3D (model name = item id). */
    static final String[] VANILLA = {
            "bucket", "water_bucket", "lava_bucket", "milk_bucket", "powder_snow_bucket",
            "cod_bucket", "salmon_bucket", "pufferfish_bucket", "tropical_fish_bucket", "axolotl_bucket", "tadpole_bucket"
    };

    /** Each item whose model we swapped -> the item's original (flat) model, for the board's flat picture. */
    public static final Map<ResourceLocation, BakedModel> ORIGINAL = new java.util.concurrent.ConcurrentHashMap<>();

    /** The original flat model of an item we made 3D, or null. */
    /** (BucketLookMixin) 3D buckets off in the config, and not at a station: the flat model, else null (keep the 3D one). */
    public static BakedModel flatOutside(net.minecraft.world.item.ItemStack s) {
        try {
            boolean OFF = !com.handsonextras.Config.threeDBuckets();   // (read each time: the setting changes right away)
            if (!OFF || s == null || ORIGINAL.isEmpty()) return null;
            return original(s.getItem());
        } catch (Throwable t) { return null; }
    }

    public static BakedModel original(net.minecraft.world.item.Item item) {
        try {
            ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
            return k == null ? null : ORIGINAL.get(k);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    private static ResourceLocation vanilla(String name) {
        return com.handsonextras.HO.rl("handson_delight", "item/freshbucket/" + name);
    }

    static final String[] NAMES = {
            "apple_cider_fluid_bucket",
            "bbq_fluid_bucket",
            "blood_chocolate_syrup_fluid_bucket",
            "broth_fluid_bucket",
            "cactus_juice_fluid_bucket",
            "caramel_sauce_fluid_bucket",
            "cocoa_butter_fluid_bucket",
            "cocoa_nut_butter_spread_fluid_bucket",
            "coffee_fluid_bucket",
            "dark_chocolate_syrup_fluid_bucket",
            "egg_mix_fluid_bucket",
            "egg_white_fluid_bucket",
            "glow_berry_fluid_bucket",
            "grapefruit_juice_fluid_bucket",
            "gravy_fluid_bucket",
            "hot_cocoa_fluid_bucket",
            "jam_fluid_bucket",
            "ketchup_fluid_bucket",
            "lemon_juice_fluid_bucket",
            "lime_juice_fluid_bucket",
            "marshmallow_fluff_fluid_bucket",
            "mayo_fluid_bucket",
            "melon_juice_fluid_bucket",
            "milk_chocolate_syrup_fluid_bucket",
            "milkshake_fluid_bucket",
            "oil_fluid_bucket",
            "orange_juice_fluid_bucket",
            "peanut_butter_fluid_bucket",
            "pickle_juice_fluid_bucket",
            "sweet_berry_fluid_bucket",
            "tea_fluid_bucket",
            "tomato_juice_fluid_bucket",
            "vinegar_fluid_bucket",
            "whipped_cream_fluid_bucket",
            "white_chocolate_syrup_fluid_bucket"
    };

    public static void register() {
        try {
            var bus = com.handsonextras.HandsOnExtras.modBus();
            bus.addListener(EventPriority.NORMAL, false, ModelEvent.RegisterAdditional.class, EdBuckets::additional);
            bus.addListener(EventPriority.LOW, false, ModelEvent.ModifyBakingResult.class, EdBuckets::swap);
            com.handsonextras.HO.debug("[HOD-BUCKETS] 3D buckets on (vanilla + Extra Delight)");
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BUCKETS] couldn't hook the models: " + t);
        }
    }

    /** A bucket's model that is the 3D one or the flat one, whichever the setting says right now (3D at the stations always).
     *  Every call goes to the one picked, so it works wherever the model is drawn from. */
    private static volatile String lastWhy;
    static BakedModel both(BakedModel m3d, BakedModel flat) {
        return (BakedModel) java.lang.reflect.Proxy.newProxyInstance(BakedModel.class.getClassLoader(), new Class<?>[]{BakedModel.class}, (proxy, method, args) -> {
            String n = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                if (n.equals("equals")) return proxy == args[0];
                if (n.equals("hashCode")) return System.identityHashCode(proxy);
                if (n.equals("toString")) return "HandsOnExtras bucket(" + m3d + " / " + flat + ")";
            }
            BakedModel use = m3d;
            boolean set = true, at = false;
            try { set = com.handsonextras.Config.threeDBuckets(); at = com.handsonextras.client.HandCursor.atStation(); if (!set) use = flat; } catch (Throwable ignored) { }
            String why = (use == flat ? "flat" : "3D") + " (3D buckets setting " + (set ? "on" : "off") + ", at a station " + at + ")";
            if (!why.equals(lastWhy)) { lastWhy = why; com.handsonextras.HO.warn("[HOD-BUCKETS] buckets drawn " + why); }
            try { return method.invoke(use, args); }
            catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
        });
    }

    private static ResourceLocation ours(String name) {
        return com.handsonextras.HO.rl("handson_delight", "item/edbucket/" + name);
    }

    private static void additional(ModelEvent.RegisterAdditional e) {
        for (String n : NAMES) e.register(ModelResourceLocation.standalone(ours(n)));
        for (String n : VANILLA) e.register(ModelResourceLocation.standalone(vanilla(n)));
    }

    private static void swap(ModelEvent.ModifyBakingResult e) {
        Map<ModelResourceLocation, BakedModel> models = e.getModels();
        ORIGINAL.clear();
        int ed = 0, van = 0;
        for (String n : NAMES) {
            BakedModel m = models.get(ModelResourceLocation.standalone(ours(n)));
            if (m == null) continue;
            ModelResourceLocation at = ModelResourceLocation.inventory(com.handsonextras.HO.rl("extradelight", n));
            BakedModel was = models.get(at);
            if (was != null) ORIGINAL.put(com.handsonextras.HO.rl("extradelight", n), was);
            models.put(at, was != null ? both(m, was) : m);   // (3D or flat, picked each time it's drawn: the setting changes right away)
            if (was == null) com.handsonextras.HO.warn("[HOD-BUCKETS] no flat model for " + n + ": always 3D");
            ed++;
        }
        for (String n : VANILLA) {
            BakedModel m = models.get(ModelResourceLocation.standalone(vanilla(n)));
            if (m == null) continue;
            ModelResourceLocation at = ModelResourceLocation.inventory(com.handsonextras.HO.rl("minecraft", n));
            BakedModel was = models.get(at);
            if (was != null) ORIGINAL.put(com.handsonextras.HO.rl("minecraft", n), was);
            models.put(at, was != null ? both(m, was) : m);   // (3D or flat, picked each time it's drawn: the setting changes right away)
            van++;
        }
        com.handsonextras.HO.debug("[HOD-BUCKETS] made 3D: " + van + " vanilla, " + ed + " Extra Delight");
    }
}
