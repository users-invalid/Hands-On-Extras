package com.handsonextras.station;

import com.pockyl.diegesis.api.Diegesis;
import com.pockyl.diegesis.api.state.SlotRef;
import com.pockyl.diegesis.api.state.SlotRules;
import com.pockyl.diegesis.api.state.StationSchema;
import com.pockyl.diegesis.api.state.StationState;
import com.pockyl.diegesis.api.station.StationContext;
import com.pockyl.diegesis.api.station.StationLogic;
import com.pockyl.diegesis.api.station.StationType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The chopping block station: click a chopping block and you're at it (the same close-up as the board and the pots).
 * Set a log (or wood, or stem) on it; grab the axe waiting at the side; lift it and swing it down to split the log.
 * A split leaves that wood's planks (4, as the crafting grid would) lying on the block, to take by hand.
 */
public final class ChopStation {
    private ChopStation() {}

    public static final ResourceLocation ID = new ResourceLocation("handson_delight", "chopping_block");
    public static final String WOOD = "wood";
    public static final String ACTION_SPLIT = "split";
    public static final String PLANKS = "planks";
    /** On the log in the block: which halves of it are left (bit 1 the screen-left one, bit 2 the right); none = whole. */
    public static final String HALVES = "hod_halves";
    public static final String FLAT = "hod_flat", LAY = "lay";
    /** An axe left in the log: [0] in the whole log's top, [1] / [2] in a laid half (back / front). */
    public static final String AXE = "axe", LODGE = "lodge", UNLODGE = "unlodge";
    private static Class<?> axeClass;
    public static boolean isAxeItem(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        try { if (axeClass == null) axeClass = Class.forName("net.minecraft.world.item.AxeItem"); return axeClass.isInstance(s.m_41720_()); }
        catch (Throwable t) { return false; }
    }
    /** (the slot a stuck axe is in: where it is * 4 + which way the cut runs out in the world, 0..3) */
    public static int whereOf(int slot) { return slot < 0 ? -1 : slot / 4; }
    public static int dirOf(int slot) { return slot < 0 ? 0 : slot & 3; }
    public static int lodgedAt(StationState st) {
        for (int i = 0; i < 12; i++) { ItemStack a = st.getItem(SlotRef.of(AXE, i)); if (a != null && !a.m_41619_()) return i; }
        return -1;
    }
    /** Which halves have been laid down flat (ready to be split into planks). */
    public static int flatOf(ItemStack log) {
        try { net.minecraft.nbt.CompoundTag t = log.m_41783_(); return t == null ? 0 : t.m_128451_(FLAT) & 3; } catch (Throwable e) { com.handsonextras.HO.oops(e); return 0; }
    }
    public static boolean planksLeft(StationState st) {
        for (int i = 0; i < 4; i++) {
            ItemStack there = st.getItem(SlotRef.of(PLANKS, i));
            if (there != null && !there.m_41619_()) return true;
        }
        return false;
    }
    /** The cut a stuck axe made in the log (stays after it's pulled out, till the log's split): its axe slot, or -1. */
    public static final String CUT = "hod_cut", CUT_YAW = "hod_cut_yaw";
    /** Which way the cut runs out in the world (degrees), or MIN_VALUE if not known. */
    public static int cutYawOf(ItemStack log) {
        try { net.minecraft.nbt.CompoundTag t = log.m_41783_(); return t != null && t.m_128441_(CUT_YAW) ? t.m_128451_(CUT_YAW) : Integer.MIN_VALUE; } catch (Throwable e) { return Integer.MIN_VALUE; }
    }
    public static int cutOf(ItemStack log) {
        try { net.minecraft.nbt.CompoundTag t = log.m_41783_(); return t == null ? -1 : t.m_128451_(CUT) - 1; } catch (Throwable e) { return -1; }
    }
    public static int halvesOf(ItemStack log) {
        try { net.minecraft.nbt.CompoundTag t = log.m_41783_(); return t == null ? 0 : t.m_128451_(HALVES) & 3; } catch (Throwable e) { com.handsonextras.HO.oops(e); return 0; }
    }

    /** Every log, stem or wood block of every other mod that splits into planks (worked out once, after all mods have registered). */
    private static java.util.List<net.minecraft.world.level.block.Block> moddedLogsCache;
    public static java.util.List<net.minecraft.world.level.block.Block> moddedLogs() {
        if (moddedLogsCache != null) return moddedLogsCache;
        java.util.List<net.minecraft.world.level.block.Block> l = new java.util.ArrayList<>();
        try {
            for (ResourceLocation k : net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKeys()) {
                net.minecraft.world.level.block.Block blk = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(k);
                if (k == null || k.m_135827_().equals("minecraft")) continue;
                String p = k.m_135815_();
                if (!(p.contains("log") || p.contains("stem") || p.contains("wood") || p.contains("hyphae") || p.contains("trunk"))) continue;
                try { if (blk != null && planksFor(new ItemStack(blk)) != null) l.add(blk); } catch (Throwable ignored) { }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (!l.isEmpty()) moddedLogsCache = l;   // (asked too early, before the mods registered theirs: asked again next time)
        com.handsonextras.HO.warn("[HOD-CHOP] " + l.size() + " other mods' logs can be carved into chopping blocks");
        return l;
    }

    public static boolean isPlank(ItemStack s) {
        try { ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_()); return k != null && k.m_135815_().endsWith("_planks"); } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    public static boolean isLog(ItemStack s) {
        if (s == null || s.m_41619_()) return false;
        Item planks = planksFor(s);
        return planks != null;
    }

    /** The planks a log splits into (oak_log, stripped_oak_wood, crimson_stem... -> oak_planks, crimson_planks), or null. */
    public static Item planksFor(ItemStack s) {
        try {
            Item byRecipe = com.handsonextras.Recipes.planksOf(s);          // (whatever it's called: if it crafts into planks)
            if (byRecipe != null) return byRecipe;
            ResourceLocation k = ForgeRegistries.ITEMS.getKey(s.m_41720_());
            if (k == null) return null;
            String p = k.m_135815_(), base = null;
            if (p.startsWith("stripped_")) p = p.substring(9);
            for (String end : new String[]{"_log", "_wood", "_stem", "_hyphae"}) if (p.endsWith(end)) { base = p.substring(0, p.length() - end.length()); break; }
            if (base == null) return null;
            Item pl = ForgeRegistries.ITEMS.getValue(new ResourceLocation(k.m_135827_(), base + "_planks"));
            if (pl == null || pl == ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "air"))) {
                pl = ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", base + "_planks"));
                if (pl == null || pl == ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "air"))) return null;
            }
            return pl;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    public static void register() {
        try {
            StationSchema schema = StationSchema.builder()
                    .slots(WOOD, 1, SlotRules.DEFAULT.kept().maxStack(16).accepts(ChopStation::isLog))   // (up to 16 logs at once, as the cutting board: one swing splits them all)
                    .slots(PLANKS, 4, SlotRules.DEFAULT.kept().maxStack(64).accepts(ChopStation::isPlank))
                    .slots(AXE, 12, SlotRules.DEFAULT.kept().maxStack(1).accepts(ChopStation::isAxeItem))
                    .build();
            net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> logs = ChopMark.logsTag();
            StationType.Builder tb = Diegesis.station(ID);
            if (logs != null) tb = tb.tag(logs);
            StationType t = tb
                    .blocks(com.handsonextras.forge.ChoppingBlocks::blocks)
                    .blocks(ChopStation::moddedLogs)                    // (every other mod's log: opens only once carved, see ChopMark)
                    .schema(schema)
                    .logic(ctx -> { ChopStore.bind(ctx); return new Logic(); })   // what's on it is kept with the world
                    .orientation(StationType.Orientation.PLAYER)
                    // (any wood's log carved into one: it stays that log block, marked; see ChopMark)
                    .openWhen((p, pos, bs) -> StationType.OpenCondition.DEFAULT.test(p, pos, bs)
                            && (com.handsonextras.forge.ChoppingBlocks.blocks().contains(bs.m_60734_()) || ChopMark.marked(ChopMark.levelOf(p), pos)))
                    .build();
            Diegesis.register(t);
            // a chopping block broken with a log or planks on it: they drop
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                    net.minecraftforge.event.level.BlockEvent.BreakEvent.class, e -> {
                        try {
                            if (e.getState() == null || !(e.getLevel() instanceof net.minecraft.world.level.Level lv)) return;
                            if (com.handsonextras.forge.ChoppingBlocks.blocks().contains(e.getState().m_60734_())) {
                                ChopStore.broken(lv, e.getPos());
                                if (!lv.f_46443_ && (e.getPlayer() == null || !e.getPlayer().m_7500_())) net.minecraft.world.level.block.Block.m_49840_(lv, e.getPos(), new net.minecraft.world.item.ItemStack(e.getState().m_60734_().m_5456_()));   // the chopping block itself drops (always: not left to a loot table that other mods can change)
                            }
                            else if (ChopMark.marked(lv, e.getPos())) { ChopStore.broken(lv, e.getPos()); ChopMark.unmark(lv, e.getPos()); }
                        } catch (Throwable x) { com.handsonextras.HO.oops(x); }
                    });
            com.handsonextras.HO.debug("[HOD-CHOP] chopping block station registered");
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-CHOP] station failed: " + e);
        }
    }

    static final class Logic implements StationLogic {
        /** No new log on the block until the planks lying there are put away. */
        @Override
        public boolean mayPlace(StationContext ctx, Player player, SlotRef ref, ItemStack stack) {
            try {
                if (AXE.equals(ref.group())) return false;                   // (only by sticking it in)
                if (!WOOD.equals(ref.group())) return true;
                return !planksLeft(ctx.state());
            } catch (Throwable e) { com.handsonextras.HO.oops(e); return true; }
        }
        /** The axe comes out only by pulling it; the log can't be taken with an axe stuck in it. */
        @Override
        public boolean mayTake(StationContext ctx, Player player, SlotRef ref) {
            try {
                if (AXE.equals(ref.group())) return false;
                if (WOOD.equals(ref.group())) return lodgedAt(ctx.state()) < 0;
            } catch (Throwable e) { com.handsonextras.HO.oops(e); }
            return true;
        }
        @Override
        public void onCustomAction(StationContext ctx, Player player, String action, CompoundTag tag) {
            if (LODGE.equals(action) || UNLODGE.equals(action)) { lodge(ctx, player, LODGE.equals(action), tag); return; }
            if (!ACTION_SPLIT.equals(action) && !LAY.equals(action)) return;
            try {
                StationState st = ctx.state();
                if (lodgedAt(st) >= 0) return;                               // (an axe stuck in it: pull it out first)
                SlotRef ref = SlotRef.of(WOOD, 0);
                ItemStack log = st.getItem(ref);
                if (log == null || log.m_41619_()) return;
                Item planks = planksFor(log);
                if (planks == null) return;
                int halves = halvesOf(log);
                if (halves == 0 && LAY.equals(action)) return;
                if (halves == 0) {                                       // a whole log: split it in two (both halves stay on the block)
                    ItemStack two = log.m_41777_();
                    two.m_41784_().m_128405_(HALVES, 3);
                    two.m_41784_().m_128473_(CUT); two.m_41784_().m_128473_(CUT_YAW);
                    st.setItem(ref, two);
                    wearAxe(player, Math.max(1, log.m_41613_()));   // (the axe wears once per log)
                    return;
                }
                int which = tag == null ? 0 : tag.m_128451_("half");     // a half (laid flat): split again, into two planks
                int bit = which == 1 ? 2 : 1;
                if ((halves & bit) == 0) return;
                if (LAY.equals(action)) {                                // laying a standing half down flat
                    ItemStack l2 = log.m_41777_();
                    l2.m_41784_().m_128405_(FLAT, flatOf(log) | bit);
                    st.setItem(ref, l2);
                    return;
                }
                if ((flatOf(log) & bit) == 0) return;                    // (standing: lay it down first)
                int[] order = which == 1 ? new int[]{2, 3, 0, 1} : new int[]{0, 1, 2, 3};   // where it lay (back / front)
                int[] free = new int[2]; int nf = 0;
                for (int i : order) {
                    if (nf >= 2) break;
                    ItemStack there = st.getItem(SlotRef.of(PLANKS, i));
                    if (there == null || there.m_41619_()) free[nf++] = i;
                }
                if (nf < 2) return;                                      // (take some planks off first)
                halves &= ~bit;
                if (halves == 0) st.setItem(ref, ItemStack.f_41583_);
                else {
                    ItemStack left = log.m_41777_();
                    left.m_41784_().m_128405_(HALVES, halves);
                    left.m_41784_().m_128473_(CUT); left.m_41784_().m_128473_(CUT_YAW);
                    left.m_41784_().m_128405_(FLAT, flatOf(log) & ~bit);
                    st.setItem(ref, left);
                }
                int n = Math.max(1, log.m_41613_());                    // (a stack of logs: each half gives two planks per log)
                int extra = mastery(player, n);                          // (and a clean split, now and then: one more per log at most)
                st.setItem(SlotRef.of(PLANKS, free[0]), new ItemStack(planks, n + extra));
                st.setItem(SlotRef.of(PLANKS, free[1]), new ItemStack(planks, n));
            } catch (Throwable e) { com.handsonextras.HO.oops(e);
                com.handsonextras.HO.warn("[HOD-CHOP] split failed: " + e);
            }
        }

        /** The axe in the player's hand wears down: once per log split (a stack of 16 logs: 16). Never stops the split. */
        private static void wearAxe(Player player, int logs) {
            try {
                if (player == null) return;
                net.minecraft.world.InteractionHand hand = isAxeItem(player.m_21205_()) ? net.minecraft.world.InteractionHand.MAIN_HAND
                        : isAxeItem(player.m_21206_()) ? net.minecraft.world.InteractionHand.OFF_HAND : null;
                if (hand == null) return;
                ItemStack axe = hand == net.minecraft.world.InteractionHand.MAIN_HAND ? player.m_21205_() : player.m_21206_();
                axe.m_41622_(logs, player, p -> p.m_21190_(hand));
            } catch (Throwable e) { com.handsonextras.HO.warn("[HOD-CHOP] axe wear failed: " + e); }
        }

        /**
         * Chopping mastery (as the pot's extra serving): every half split counts, and the more you've split the likelier
         * a clean split that gives one more plank (per log, per half: so up to 6 planks a log instead of 4). Starts at
         * nothing, reaches its best (1 in 2) after 400 halves.
         */
        static final String MASTERY = "hox_chop_mastery";
        private static int mastery(Player player, int n) {
            try {
                if (player == null) return 0;
                CompoundTag d = player.getPersistentData();
                int done = d.m_128451_(MASTERY);
                float chance = Math.min(0.5F, done / 800.0F);
                int extra = 0;
                java.util.Random r = new java.util.Random();
                for (int i = 0; i < n; i++) if (r.nextFloat() < chance) extra++;
                int now = Math.min(1_000_000, done + n);
                d.m_128405_(MASTERY, now);
                int was = Math.min(100, done * 100 / 400), pct = Math.min(100, now * 100 / 400);   // (of the best: 400 halves)
                boolean show = com.handsonextras.Config.showChopMastery();
                String m = extra > 0 ? "Clean split! +" + extra + (extra == 1 ? " plank" : " planks") : "";
                if (show) m = (m.isEmpty() ? "" : m + "   ") + "Chopping mastery " + pct + "%";
                if (!m.isEmpty()) player.m_5661_(net.minecraft.network.chat.Component.m_237113_(m), true);
                if (show) for (int step : new int[]{25, 50, 75, 100})
                    if (was < step && pct >= step) player.m_5661_(net.minecraft.network.chat.Component.m_237113_(step == 100 ? "Chopping mastery maxed: a clean split every other half" : "Chopping mastery " + step + "%"), false);
                return extra;
            } catch (Throwable e) { com.handsonextras.HO.oops(e); return 0; }
        }

        /** Your axe into the log (out of your inventory), or pulled back out (into it, or dropped if it's full). */
        private static void lodge(StationContext ctx, Player player, boolean in, CompoundTag tag) {
            try {
                StationState st = ctx.state();
                if (!in) {
                    for (int i = 0; i < 12; i++) {
                        SlotRef r = SlotRef.of(AXE, i);
                        ItemStack a = st.getItem(r);
                        if (a == null || a.m_41619_()) continue;
                        st.setItem(r, ItemStack.f_41583_);
                        ItemStack give = a.m_41777_();
                        { net.minecraft.nbt.CompoundTag pt = a.m_41783_(); if (pt != null && pt.m_128471_("hoxPic")) continue; }   // (a picture of your axe: yours never left your inventory)
                        if (!player.m_150109_().m_36054_(give)) player.m_36176_(give, false);
                    }
                    return;
                }
                if (lodgedAt(st) >= 0) return;
                ItemStack log = st.getItem(SlotRef.of(WOOD, 0));
                if (log == null || log.m_41619_()) return;
                int where = tag == null ? 0 : tag.m_128451_("where"), halves = halvesOf(log), flat = flatOf(log);
                if (where == 0 ? halves != 0 : where == 1 ? (halves & flat & 2) == 0 : where == 2 ? (halves & flat & 1) == 0 : true) return;
                net.minecraft.world.entity.player.Inventory inv = player.m_150109_();
                int slot = -1;
                if (isAxeItem(inv.m_36056_())) slot = inv.f_35977_;
                else for (int i = 0; i < inv.f_35974_.size(); i++) if (isAxeItem(inv.f_35974_.get(i))) { slot = i; break; }
                if (slot < 0) return;
                ItemStack one = inv.f_35974_.get(slot).m_41777_(); one.m_41764_(1); one.m_41784_().m_128379_("hoxPic", true);   // (only a picture of your axe in the log: the axe itself stays in your inventory, so pulling it out adds nothing)
                int idx = where * 4 + (tag == null ? 0 : tag.m_128451_("dir") & 3);
                st.setItem(SlotRef.of(AXE, idx), one);
                ItemStack marked = log.m_41777_(); marked.m_41784_().m_128405_(CUT, idx + 1); if (tag != null && tag.m_128441_("yaw")) marked.m_41784_().m_128405_(CUT_YAW, tag.m_128451_("yaw")); st.setItem(SlotRef.of(WOOD, 0), marked);
            } catch (Throwable e) { com.handsonextras.HO.oops(e); }
        }
    }
}
