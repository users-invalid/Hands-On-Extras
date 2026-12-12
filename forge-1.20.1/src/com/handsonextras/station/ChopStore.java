package com.handsonextras.station;

import com.pockyl.diegesis.api.state.SlotStorage;
import com.pockyl.diegesis.api.state.StationState;
import com.pockyl.diegesis.api.station.StationContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/**
 * What lies on each chopping block (the log or its halves, and the planks), kept with the world. A chopping block is
 * a plain block with no block entity of its own, so without this Diegesis would throw its items away when you walk off.
 */
public final class ChopStore extends SavedData {
    static final int SIZE = 17;                         // 0: the log (or its halves), 1..4: the planks, 5..16: an axe left stuck in it
    private static final String NAME = "handsonextras_chopping_blocks";
    private final Map<Long, ItemStack[]> blocks = new HashMap<>();
    private Level level;                               // (whose blocks: for showing them out in the world)

    /** (if the world's own storage can't be reached: still kept while the game runs) */
    private static final Map<Object, ChopStore> FALLBACK = new java.util.WeakHashMap<>();

    public ChopStore() { }

    static ChopStore of(Level level) {
        try {
            Object storage = level.getClass().getMethod("m_8895_").invoke(level);               // ServerLevel.getDataStorage()
            java.lang.reflect.Method m = storage.getClass().getMethod("m_164861_",             // computeIfAbsent(load, new, name)
                    java.util.function.Function.class, java.util.function.Supplier.class, String.class);
            java.util.function.Function<CompoundTag, ChopStore> load = ChopStore::load;
            java.util.function.Supplier<ChopStore> fresh = ChopStore::new;
            ChopStore cs = (ChopStore) m.invoke(storage, load, fresh, NAME);
            cs.level = level;
            return cs;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            synchronized (FALLBACK) { ChopStore cs = FALLBACK.computeIfAbsent(level, k -> new ChopStore()); cs.level = level; return cs; }
        }
    }

    private ItemStack[] at(BlockPos pos) {
        return blocks.computeIfAbsent(pos.m_121878_(), k -> {
            ItemStack[] a = new ItemStack[SIZE];
            java.util.Arrays.fill(a, ItemStack.f_41583_);
            return a;
        });
    }

    /** From the station's logic (server): its slots read from and write to the store. */
    static void bind(StationContext ctx) {
        try {
            Level level = ctx.level();
            if (level == null || level.f_46443_) return;
            ChopStore store = of(level);
            BlockPos pos = ctx.pos();
            StationState st = ctx.state();
            st.bindSlots(ChopStation.WOOD, store.slots(pos, 0, 1));
            st.bindSlots(ChopStation.PLANKS, store.slots(pos, 1, 4));
            st.bindSlots(ChopStation.AXE, store.slots(pos, 5, 12));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private SlotStorage slots(BlockPos pos, int from, int count) {
        return new SlotStorage() {
            @Override public int size() { return count; }
            @Override public ItemStack get(int i) { ItemStack s = at(pos)[from + i]; return s == null ? ItemStack.f_41583_ : s; }
            @Override public void set(int i, ItemStack s) {
                at(pos)[from + i] = s == null || s.m_41619_() ? ItemStack.f_41583_ : s.m_41777_();
                ChopShow.show(level, pos, at(pos));                                      // out in the world too
                tidy(pos);
                m_77762_();                                                              // setDirty
            }
        };
    }

    private void tidy(BlockPos pos) {
        ItemStack[] a = blocks.get(pos.m_121878_());
        if (a == null) return;
        for (ItemStack s : a) if (s != null && !s.m_41619_()) return;
        blocks.remove(pos.m_121878_());
    }

    /** The chopping block was broken: what lay on it drops. */
    static void broken(Level level, BlockPos pos) {
        try {
            if (level == null || level.f_46443_) return;
            ChopStore store = of(level);
            ItemStack[] a = store.blocks.remove(pos.m_121878_());
            ChopShow.show(level, pos, null);                                             // (nothing shown there now)
            if (a == null) return;
            for (int i = 0; i < a.length; i++) { ItemStack s = a[i]; if (i >= 5 && i < 17 && s != null && s.m_41783_() != null && s.m_41783_().m_128471_("hoxPic")) continue;   // (the axe in the log is only a picture of yours)
                if (s != null && !s.m_41619_()) net.minecraft.world.level.block.Block.m_49840_(level, pos, s.m_41777_()); }
            store.m_77762_();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    @Override
    public CompoundTag m_7176_(CompoundTag tag) {                                            // save
        ListTag list = new ListTag();
        for (Map.Entry<Long, ItemStack[]> e : blocks.entrySet()) {
            CompoundTag b = new CompoundTag();
            b.m_128356_("pos", e.getKey());
            for (int i = 0; i < SIZE; i++) {
                ItemStack s = e.getValue()[i];
                if (s != null && !s.m_41619_()) b.m_128365_("s" + i, s.m_41739_(new CompoundTag()));
            }
            list.add(b);
        }
        tag.m_128365_("blocks", list);
        return tag;
    }

    static ChopStore load(CompoundTag tag) {
        ChopStore store = new ChopStore();
        try {
            ListTag list = tag.m_128437_("blocks", 10);
            for (int n = 0; n < list.size(); n++) {
                CompoundTag b = list.m_128728_(n);
                ItemStack[] a = new ItemStack[SIZE];
                for (int i = 0; i < SIZE; i++) a[i] = b.m_128441_("s" + i) ? ItemStack.m_41712_(b.m_128469_("s" + i)) : ItemStack.f_41583_;
                store.blocks.put(b.m_128454_("pos"), a);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return store;
    }
}
