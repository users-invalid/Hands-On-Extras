package com.handsonextras;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Knives go dull. Every cut you make on the cutting board wears the knife a little (kept on the knife itself, so each
 * knife has its own edge). A dull knife glances off: a cut takes one more chop, a very dull one two more.
 * Sharpen it: right-click a grindstone with the knife (sparks, a few strokes), or hold flint in your other hand and
 * right-click (slower, and now and then the flint's used up).
 */
public final class KnifeWear {
    private KnifeWear() { }

    public static final String TAG = "hox_wear";
    /** Cuts made before the knife's dull (one extra chop a cut), then very dull (two), and as dull as it gets. */
    public static final int DULL = 30, BLUNT = 60, MAX = 80;
    private static final int GRIND = MAX, FLINT = 40;   // (a grindstone: one stroke; flint: two)

    /** A knife: named one (knife, cleaver), a knife class, or any tool a cutting board recipe cuts with where it takes a knife (any mod's, tags too). */
    public static boolean isKnife(ItemStack s) {
        // only what Farmer's Delight counts as a knife (its knives tag): not knife blocks, knife racks...
        try {
            if (s == null || s.isEmpty()) return false;
            Boolean tagged = Tags.knife(s);
            if (tagged != null) return tagged;
            return byName(s);                                      // (tags not readable: by its name)
        } catch (Throwable t) { HO.oops(t); return false; }
    }
    private static boolean byName(ItemStack s) {
        try {
            if (s == null || s.isEmpty()) return false;
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.getItem());
            return k != null && (k.getPath().contains("knife") || k.getPath().contains("cleaver")) && !k.getPath().contains("block") && !k.getPath().contains("rack");
        } catch (Throwable t) { HO.oops(t); return false; }
    }

    public static int wear(ItemStack s) {
        try { net.minecraft.nbt.CompoundTag t = s == null ? null : s.getTag(); return t == null ? 0 : Math.max(0, t.getInt(TAG)); }
        catch (Throwable t) { HO.oops(t); return 0; }
    }

    /** How many chops a cut takes beyond the one. */
    public static int extraChops(ItemStack s) {
        if (!isKnife(s)) return 0;
        int w = wear(s);
        return w >= BLUNT ? 2 : w >= DULL ? 1 : 0;
    }

    private static void setWear(ItemStack s, int w) {
        w = Math.max(0, Math.min(MAX, w));
        if (w == 0) { net.minecraft.nbt.CompoundTag t = s.getTag(); if (t != null) t.remove(TAG); }
        else s.getOrCreateTag().putInt(TAG, w);
    }

    /** (BoardLogicMixin, server) a cut on the board: the knife in hand wears. */
    public static void chopped(Player p) {
        try {
            if (p == null || p.containerMenu == null) return;
            ItemStack k = p.containerMenu.getCarried();
            if (!isKnife(k)) return;
            setWear(k, wear(k) + 1);
            try { p.containerMenu.broadcastChanges(); } catch (Throwable t) { HO.oops(t); }   // (your hand's copy updated now)
        } catch (Throwable t) { HO.oops(t); }
    }

    /** (BoardLogicMixin, server) sharpened on the flint at the board: the knife in hand is sharp again. */
    public static void sharpenCarried(Player p) {
        try {
            if (p == null || p.containerMenu == null) return;
            ItemStack k = p.containerMenu.getCarried();
            if (!isKnife(k)) { HO.debug("[HOD-KNIFE] sharpen: no knife in hand"); return; }
            setWear(k, 0);
            try { p.containerMenu.broadcastChanges(); } catch (Throwable t) { HO.oops(t); }   // (sent to you now)
            HO.debug("[HOD-KNIFE] sharpened");
        } catch (Throwable t) { HO.oops(t); }
    }

    // ------------------------------------------------------------------ sharpening
    private static final Map<Player, Long> lastStroke = new WeakHashMap<>();
    private static final java.util.Random RNG = new java.util.Random();

    public static void register() {
        try {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST, true,
                    net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class, e -> {
                        try {
                            if (e.getHand() != InteractionHand.MAIN_HAND || !isKnife(e.getItemStack())) return;
                            Level lv = e.getLevel(); BlockPos pos = e.getPos();
                            if (lv == null || pos == null) return;
                            ResourceLocation b = ForgeRegistries.BLOCKS.getKey(lv.getBlockState(pos).getBlock());
                            if (b == null || !b.toString().equals("minecraft:grindstone")) return;
                            e.setCanceled(true);
                            e.setCancellationResult(InteractionResult.SUCCESS);
                            stroke(e.getEntity(), e.getItemStack(), lv, pos, pos.getX() + 0.5, pos.getY() + 1.02, pos.getZ() + 0.5, GRIND, null);
                        } catch (Throwable t) { HO.oops(t); }
                    });
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGH, false,
                    net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem.class, e -> {
                        try {
                            Player p = e.getEntity();
                            if (p == null || e.getHand() != InteractionHand.MAIN_HAND || !isKnife(e.getItemStack())) return;
                            ItemStack off = p.getOffhandItem();
                            ResourceLocation ok = off == null || off.isEmpty() ? null : ForgeRegistries.ITEMS.getKey(off.getItem());
                            if (ok == null || !ok.toString().equals("minecraft:flint")) return;
                            e.setCanceled(true);
                            e.setCancellationResult(InteractionResult.SUCCESS);
                            double x = 0, y = 0, z = 0;
                            try {
                                net.minecraft.world.phys.Vec3 eye = p.getEyePosition();
                                x = eye.x; y = eye.y - 0.45; z = eye.z;
                                Object look = p.getClass().getMethod("m_20154_").invoke(p);    // (in front of you, where your hands are)
                                java.lang.reflect.Field fx = look.getClass().getField("f_82479_"), fz = look.getClass().getField("f_82481_");
                                x += fx.getDouble(look) * 0.55; z += fz.getDouble(look) * 0.55;
                            } catch (Throwable ignored) { }
                            stroke(p, e.getItemStack(), e.getLevel(), e.getPos(), x, y, z, FLINT, off);
                        } catch (Throwable t) { HO.oops(t); }
                    });
            if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT)
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                        net.minecraftforge.event.entity.player.ItemTooltipEvent.class, KnifeWear::tooltip);
        } catch (Throwable t) { HO.oops(t); HO.warn("knife wear: couldn't listen: " + t); }
    }

    /** One stroke along the stone: the edge comes back a bit (both sides: the server keeps the knife, you see sparks). */
    private static void stroke(Player p, ItemStack knife, Level lv, BlockPos pos, double x, double y, double z, int amount, ItemStack flint) {
        if (p == null || lv == null) return;
        long now = System.currentTimeMillis();
        Long was = lastStroke.get(p);
        if (was != null && now - was < 280L) return;                        // (holding right-click: a stroke at a time)
        lastStroke.put(p, now);
        int w = wear(knife);
        boolean grind = flint == null;
        // the sounds: played by your own game for you (so you always hear them), by the server for anyone near
        sound(lv, p, pos, grind ? "block.grindstone.use" : "item.flintandsteel.use", grind ? 0.8F : 0.8F, grind ? 1.4F : 1.3F);
        sound(lv, p, pos, "item.axe.scrape", 0.7F, grind ? 1.6F : 1.4F);
        if (grind) sound(lv, p, pos, "entity.player.attack.sweep", 0.3F, 1.9F);
        if (lv.isClientSide) {                                                  // you: sparks off the edge
            sparks(lv, x, y, z, w == 0 ? 3 : 9, flint != null);
            if (w > 0 && Math.max(0, w - amount) == 0) sound(lv, p, pos, "block.amethyst_block.chime", 1.0F, 1.6F);
            return;
        }
        if (w == 0) return;                                                 // (already sharp)
        int left = Math.max(0, w - amount);
        setWear(knife, left);
        try { if (p.containerMenu != null) p.containerMenu.broadcastChanges(); } catch (Throwable t) { HO.oops(t); }
        HO.debug("[HOD-KNIFE] stroke on the " + (flint == null ? "grindstone" : "flint") + ": wear " + w + " -> " + left);
        if (left == 0) sound(lv, p, pos, "block.amethyst_block.chime", 1.0F, 1.6F);   // sharp again: a little ring
        if (flint != null && RNG.nextFloat() < 0.15F && !p.isCreative()) flint.shrink(1);   // (flint wears too)
    }

    private static void sparks(Level lv, double x, double y, double z, int n, boolean small) {
        try {
            Object t = ForgeRegistries.PARTICLE_TYPES.getValue(new ResourceLocation("minecraft", "electric_spark"));
            Object c = ForgeRegistries.PARTICLE_TYPES.getValue(new ResourceLocation("minecraft", "crit"));
            java.util.Random r = new java.util.Random();
            for (int i = 0; i < n; i++) {
                double vx = (r.nextDouble() - 0.5) * 0.35, vy = 0.08 + r.nextDouble() * 0.22, vz = (r.nextDouble() - 0.5) * 0.35;
                Object o = (i % 3 == 2 && c != null) ? c : t;
                if (o instanceof net.minecraft.core.particles.ParticleOptions po)
                    lv.addParticle(po, x + (r.nextDouble() - 0.5) * (small ? 0.1 : 0.3), y, z + (r.nextDouble() - 0.5) * (small ? 0.1 : 0.3), vx, vy, vz);
            }
        } catch (Throwable t) { HO.oops(t); }
    }

    private static void sound(Level lv, Player p, BlockPos pos, String id, float vol, float pitch) {
        try { lv.playSound(p, pos, SoundEvent.createVariableRangeEvent(new ResourceLocation("minecraft", id)), SoundSource.PLAYERS, vol, pitch); }
        catch (Throwable t) { HO.oops(t); }
    }

    /** "Sharp" / "Getting dull" / "Dull" on any knife, and how to fix it. */
    private static void tooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent e) {
        try {
            ItemStack s = e.getItemStack();
            if (!isKnife(s) || e.getToolTip() == null) return;
            int w = wear(s);
            String line = w >= BLUNT ? "§c" + com.handsonextras.client.Tr.t("tip.very_dull") : w >= DULL ? "§6" + com.handsonextras.client.Tr.t("tip.dull")
                    : w >= DULL / 2 ? "§e" + com.handsonextras.client.Tr.t("tip.getting_dull") : "§a" + com.handsonextras.client.Tr.t("tip.sharp");
            e.getToolTip().add(Component.literal(line));
            if (w >= DULL / 2) e.getToolTip().add(Component.literal("§8" + com.handsonextras.client.Tr.t("tip.sharpen")));
        } catch (Throwable t) { HO.oops(t); }
    }
}
