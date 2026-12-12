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
        return blocks.computeIfAbsent(pos.asLong(), k -> {
            ItemStack[] a = new ItemStack[SIZE];
            java.util.Arrays.fill(a, ItemStack.EMPTY);
            return a;
        });
    }

    /** From the station's logic (server): its slots read from and write to the store. */
    static void bind(StationContext ctx) {
        try {
            Level level = ctx.level();
            if (level == null || level.isClientSide) return;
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
            @Override public ItemStack get(int i) { ItemStack s = at(pos)[from + i]; return s == null ? ItemStack.EMPTY : s; }
            @Override public void set(int i, ItemStack s) {
                at(pos)[from + i] = s == null || s.isEmpty() ? ItemStack.EMPTY : s.copy();
                ChopShow.show(level, pos, at(pos));                                      // out in the world too
                tidy(pos);
                setDirty();                                                              // setDirty
            }
        };
    }

    private void tidy(BlockPos pos) {
        ItemStack[] a = blocks.get(pos.asLong());
        if (a == null) return;
        for (ItemStack s : a) if (s != null && !s.isEmpty()) return;
        blocks.remove(pos.asLong());
    }

    /** The chopping block was broken: what lay on it drops. */
    static void broken(Level level, BlockPos pos) {
        try {
            if (level == null || level.isClientSide) return;
            ChopStore store = of(level);
            ItemStack[] a = store.blocks.remove(pos.asLong());
            ChopShow.show(level, pos, null);                                             // (nothing shown there now)
            if (a == null) return;
            for (int i = 0; i < a.length; i++) { ItemStack s = a[i]; if (i >= 5 && i < 17 && s != null && s.getTag() != null && s.getTag().getBoolean("hoxPic")) continue;   // (the axe in the log is only a picture of yours)
                if (s != null && !s.isEmpty()) net.minecraft.world.level.block.Block.popResource(level, pos, s.copy()); }
            store.setDirty();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {                                            // save
        ListTag list = new ListTag();
        for (Map.Entry<Long, ItemStack[]> e : blocks.entrySet()) {
            CompoundTag b = new CompoundTag();
            b.putLong("pos", e.getKey());
            for (int i = 0; i < SIZE; i++) {
                ItemStack s = e.getValue()[i];
                if (s != null && !s.isEmpty()) b.put("s" + i, s.save(new CompoundTag()));
            }
            list.add(b);
        }
        tag.put("blocks", list);
        return tag;
    }

    static ChopStore load(CompoundTag tag) {
        ChopStore store = new ChopStore();
        try {
            ListTag list = tag.getList("blocks", 10);
            for (int n = 0; n < list.size(); n++) {
                CompoundTag b = list.getCompound(n);
                ItemStack[] a = new ItemStack[SIZE];
                for (int i = 0; i < SIZE; i++) a[i] = b.contains("s" + i) ? ItemStack.of(b.getCompound("s" + i)) : ItemStack.EMPTY;
                store.blocks.put(b.getLong("pos"), a);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return store;
    }
}
