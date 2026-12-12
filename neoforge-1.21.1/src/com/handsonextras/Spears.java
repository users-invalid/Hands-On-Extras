package com.handsonextras;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Spearfishing. Hit a fish with anything that's a spear (a trident, or any mod's spear, harpoon or javelin) and it's
 * skewered: the fish is gone from the water and sits on your spear's point (kept on the spear itself, so it shows in
 * your hand, on your back, in your inventory). Press G with the spear in hand to pull it off: the fish goes into your
 * inventory. One fish to a spear: with one already on it, the spear hits as usual.
 */
public final class Spears {
    private Spears() { }

    public static final String TAG = "hox_fish", TAG_E = "hox_fish_e", TAG_D = "hox_fish_d";   // the fish's item (what you get), and what it was (drawn on the spear)

    public static boolean isSpear(ItemStack s) {
        try {
            if (s == null || s.isEmpty()) return false;
            ResourceLocation k = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (k == null || k.getNamespace().contains("fishing")) return false;   // (Hands On Fishing's spears and harpoons: theirs, not ours)
            String p = k.getPath();
            if (p.contains("spear") || p.contains("trident") || p.contains("harpoon") || p.contains("javelin") || p.contains("lance") || p.contains("pike") || p.contains("glaive") || p.contains("partisan") || p.contains("halberd")) return true;
            for (Class<?> c = s.getItem().getClass(); c != null && c != Object.class; c = c.getSuperclass()) {   // (a spear by what it's made from: any mod's spear or trident item)
                String n = c.getSimpleName().toLowerCase();
                if (n.contains("spear") || n.contains("trident") || n.contains("harpoon") || n.contains("javelin") || n.contains("lance")) return true;
            }
            for (String[] tg : new String[][]{{"c", "tools/spears"}, {"c", "tools/spear"}, {"forge", "tools/spears"}, {"c", "tools/tridents"}, {"forge", "tools/tridents"}, {"minecraft", "spears"}})
                if (Boolean.TRUE.equals(Tags.has(s, tg[0], tg[1]))) return true;   // (or its mod tags it as one)
            return false;
        } catch (Throwable t) { HO.oops(t); return false; }
    }

    /** The fish on this spear (an item id), or null. */
    public static String fishOn(ItemStack s) {
        try {
            net.minecraft.nbt.CompoundTag t = com.handsonextras.HO.tag(s);
            if (t == null || !t.contains(TAG)) return null;
            String v = t.getString(TAG);
            return v == null || v.isEmpty() ? null : v;
        } catch (Throwable e) { HO.oops(e); return null; }
    }

    /** The kind of fish on this spear (an entity id) for drawing it: kept with it, or worked out from its item. */
    public static String fishKindOn(ItemStack s) {
        try {
            net.minecraft.nbt.CompoundTag t = com.handsonextras.HO.tag(s);
            if (t != null && t.contains(TAG_E)) { String v = t.getString(TAG_E); if (v != null && !v.isEmpty()) return v; }
            String item = fishOn(s);
            if (item == null) return null;
            ResourceLocation rl = com.handsonextras.HO.rl(item);
            String path = rl.getPath().replace("raw_", "").replace("_raw", "");
            if (BuiltInRegistries.ENTITY_TYPE.containsKey(com.handsonextras.HO.rl(rl.getNamespace(), path))) return rl.getNamespace() + ":" + path;
            return "minecraft:cod";
        } catch (Throwable e) { HO.oops(e); return null; }
    }

    /** A fish: anything that swims as one (a vanilla or modded AbstractFish), or whose name says it's a fish. */
    static boolean isFish(Entity e) {
        for (Class<?> c = e.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getSimpleName();
            if (n.equals("AbstractFish") || n.equals("AbstractSchoolingFish")) return true;
        }
        boolean water = false, bucket = false;
        for (Class<?> c = e.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getSimpleName().equals("WaterAnimal")) water = true;
            for (Class<?> i : c.getInterfaces()) if (i.getSimpleName().equals("Bucketable")) bucket = true;
        }
        if (water && bucket) return true;                                  // (anything that swims and goes in a bucket: Starcatcher's, Upgrade Aquatic's...)
        String k = typeKey(e);
        if (k != null && k.startsWith("starcatcher:")) return true;
        return k != null && (k.contains("fish") || k.endsWith(":cod") || k.endsWith(":salmon") || k.contains("trout") || k.contains("tuna")
                || k.contains("bass") || k.contains("carp") || k.contains("perch") || k.contains("pike") || k.contains("eel"));
    }

    private static String typeKey(Entity e) {
        try {
            for (java.lang.reflect.Method m : Entity.class.getMethods()) {    // (its type, without knowing the method's name)
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("EntityType")) {
                    ResourceLocation k = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
                    return k == null ? null : k.toString();
                }
            }
        } catch (Throwable t) { HO.oops(t); }
        return null;
    }

    /** What you get off the spear: the fish's own item (cod for a cod, ...), else a raw cod. */
    private static String fishItem(Entity e) {
        String k = typeKey(e);
        if (k != null) {
            ResourceLocation rl = com.handsonextras.HO.rl(k);
            for (String path : new String[]{rl.getPath(), "raw_" + rl.getPath(), rl.getPath().replace("_fish", ""), rl.getPath() + "_raw"}) {
                Item it = BuiltInRegistries.ITEM.get(com.handsonextras.HO.rl(rl.getNamespace(), path));
                ResourceLocation got = it == null ? null : BuiltInRegistries.ITEM.getKey(it);
                if (got != null && !got.getPath().equals("air") && !got.getPath().contains("bucket") && !got.getPath().contains("spawn_egg"))
                    return got.toString();
            }
        }
        try {                                                              // (one entity for many fish (Starcatcher): which fish it is, from its own data)
            Object d = FishData.save(e);
            String id = d == null ? null : FishData.itemIn(d, x -> { try { return BuiltInRegistries.ITEM.containsKey(com.handsonextras.HO.rl(x)) && !x.contains("bucket") && !x.contains("spawn_egg") && !x.endsWith(":air"); } catch (Throwable t) { return false; } });
            if (id != null) return id;
        } catch (Throwable ignored) { }
        return "minecraft:cod";
    }

    /** The fish's own data kept on the spear (to draw that very fish), or null. */
    public static Object fishDataOn(ItemStack s) {
        try {
            net.minecraft.nbt.CompoundTag t = com.handsonextras.HO.tag(s);
            if (t == null || !t.contains(TAG_D)) return null;
            return t.getCompound(TAG_D);
        } catch (Throwable e) { return null; }
    }

    public static void register() {
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH, false,
                    net.neoforged.neoforge.event.entity.player.AttackEntityEvent.class, Spears::onAttack);
        } catch (Throwable t) { HO.oops(t); HO.warn("spears: couldn't listen: " + t); }
    }

    private static void onAttack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent e) {
        try {
            Player p = e.getEntity(); Entity fish = e.getTarget();
            if (p == null || fish == null) return;
            ItemStack spear = p.getMainHandItem();
            if (!isSpear(spear) || fishOn(spear) != null || !isFish(fish)) return;
            e.setCanceled(true);                                           // (not a hit: skewered)
            Object level = p.getClass().getMethod("level").invoke(p);
            if (Boolean.TRUE.equals(level.getClass().getField("isClientSide").get(level))) return;   // the server does it
            { String fi = fishItem(fish); com.handsonextras.HO.editTag(spear, t -> t.putString(TAG, fi)); }
            String tk = typeKey(fish);
            if (tk != null) { String tkf = tk; com.handsonextras.HO.editTag(spear, t -> t.putString(TAG_E, tkf)); }
            { Object d = FishData.save(fish); if (d instanceof net.minecraft.nbt.CompoundTag ct) com.handsonextras.HO.editTag(spear, t -> t.put(TAG_D, ct)); }   // (that very fish: its species, size, colours)
            gone(fish);
            sound(level, p, "item.trident.hit", 0.9F, 1.3F);
            sound(level, p, "entity.fish.swim", 0.6F, 1.6F);
            try { p.containerMenu.broadcastChanges(); } catch (Throwable t) { HO.oops(t); }
            HO.warn("[HOD-SPEAR] skewered a " + typeKey(fish) + " (" + fish.getClass().getSimpleName() + ") with " + spear + ": you get " + fishItem(fish));
        } catch (Throwable t) { HO.oops(t); }
    }

    /** The fish leaves the water (whatever this game calls taking an entity away). */
    private static void gone(Entity e) {
        for (String m : new String[]{"discard", "discard", "kill", "kill"}) {
            try { e.getClass().getMethod(m).invoke(e); return; } catch (NoSuchMethodException ignored) { } catch (Throwable t) { HO.oops(t); return; }
        }
    }

    private static void sound(Object level, Player p, String id, float vol, float pitch) {
        try {
            Object pos = p.getClass().getMethod("blockPosition").invoke(p);
            ((net.minecraft.world.level.Level) level).playSound(null, (net.minecraft.core.BlockPos) pos,
                    SoundEvent.createVariableRangeEvent(com.handsonextras.HO.rl("minecraft", id)), SoundSource.PLAYERS, vol, pitch);
        } catch (Throwable t) { HO.oops(t); }
    }

    /** (the network, from the G key) the fish off the spear in your hand, into your inventory. */
    public static void takeOff(Player p) {
        try {
            ItemStack spear = p.getMainHandItem();
            String f = fishOn(spear);
            if (!isSpear(spear) || f == null) return;
            com.handsonextras.HO.editTag(spear, t -> { t.remove(TAG); t.remove(TAG_E); t.remove(TAG_D); });
            Item it = BuiltInRegistries.ITEM.get(com.handsonextras.HO.rl(f));
            if (it != null) net.neoforged.neoforge.items.ItemHandlerHelper.giveItemToPlayer(p, new ItemStack(it));
            Object level = p.getClass().getMethod("level").invoke(p);
            sound(level, p, "entity.item.pickup", 0.6F, 1.0F);
            sound(level, p, "item.trident.return", 0.4F, 1.6F);
            try { p.containerMenu.broadcastChanges(); } catch (Throwable t) { HO.oops(t); }
        } catch (Throwable t) { HO.oops(t); }
    }
}
