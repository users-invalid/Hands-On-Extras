package com.handsonextras.forge;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.core.registries.BuiltInRegistries;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Lets the cooking bag reach into backpacks (Sophisticated Backpacks, or any item that holds items through
 *  Forge's item-handler capability) carried in the player's inventory. Their contents live on the server, so the
 *  client asks for a list, and asks the server to hand it one piece. */
public final class PackReach {
    private PackReach() { }
    private static final String MOD = "handsonextras";
    /** Entry numbers the bag uses for backpack food: BASE + inventorySlot * 10000 + slotInBackpack. */
    public static final int BASE = 100000;
    /** Client: what the server last said is in your backpacks (entry -> stack). */
    public static final Map<Integer, ItemStack> FOUND = new ConcurrentHashMap<>();
    public static volatile long foundAt;
    // (NeoForge 1.21: one payload of our own carries every message: its number and its bytes)
    public record Raw(int id, byte[] data) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        static final net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<Raw> TYPE =
                new net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<>(com.handsonextras.HO.rl(MOD, "msg"));
        static final net.minecraft.network.codec.StreamCodec<FriendlyByteBuf, Raw> CODEC = net.minecraft.network.codec.StreamCodec.of(
                (FriendlyByteBuf b, Raw r) -> { b.writeVarInt(r.id); b.writeByteArray(r.data); }, (FriendlyByteBuf b) -> new Raw(b.readVarInt(), b.readByteArray()));
        @Override public net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<? extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> type() { return TYPE; }
    }
    /** What a handler's told: who sent it (on the server). */
    public static final class Ctx {
        private final net.minecraft.world.entity.player.Player player;
        Ctx(net.minecraft.world.entity.player.Player p) { player = p; }
        public ServerPlayer getSender() { return player instanceof ServerPlayer sp ? sp : null; }
        public void setPacketHandled(boolean b) { }
    }
    private interface Writer<T> { void write(T m, FriendlyByteBuf b); }
    private interface Reader<T> { T read(FriendlyByteBuf b); }
    private interface Handler<T> { void handle(T m, Supplier<Ctx> c); }
    private record Kind<T>(Class<T> type, Writer<T> w, Reader<T> r, Handler<T> h) { }
    private static final List<Kind<?>> KINDS = new ArrayList<>();
    private static <T> void kind(Class<T> c, Writer<T> w, Reader<T> r, Handler<T> h) { KINDS.add(new Kind<>(c, w, r, h)); }
    private static boolean ready;
    /** Our messages, as a payload. */
    @SuppressWarnings("unchecked")
    private static Raw pack(Object m) {
        for (int i = 0; i < KINDS.size(); i++) {
            Kind<Object> k = (Kind<Object>) KINDS.get(i);
            if (k.type() == m.getClass()) {
                FriendlyByteBuf b = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                k.w().write(m, b);
                byte[] d = new byte[b.readableBytes()];
                b.readBytes(d);
                return new Raw(i, d);
            }
        }
        throw new IllegalArgumentException("not one of our messages: " + m);
    }
    @SuppressWarnings("unchecked")
    private static void onRaw(Raw r, net.neoforged.neoforge.network.handling.IPayloadContext c) {
        try {
            if (r.id() < 0 || r.id() >= KINDS.size()) return;
            Kind<Object> k = (Kind<Object>) KINDS.get(r.id());
            Object m = k.r().read(new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(r.data())));
            Ctx x = new Ctx(c.player());
            k.h().handle(m, () -> x);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** The client's side of it: to the server. */
    private static final class CHANNEL {
        static void sendToServer(Object m) { PacketDistributor.sendToServer(pack(m)); }
        static void sendTo(ServerPlayer p, Object m) { PacketDistributor.sendToPlayer(p, pack(m)); }
    }

    /** From Hands On Extras' constructor: the chopping blocks, their station, and this channel. */
    public static void boot() {
        try {                                                     // client: Extra Delight's buckets in 3D
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) EdBuckets.register();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-BUCKETS] " + t); }
        try { ChoppingBlocks.register(); } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-CHOP] " + t); }   // a chopping block of every wood
        try { com.handsonextras.station.ChopStation.register(); } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-CHOP] " + t); }
        try {
            kind(Ask.class, Ask::write, Ask::read, PackReach::onAsk);                 // 0 (the numbers are the order here)
            kind(Found.class, Found::write, Found::read, PackReach::onFound);         // 1
            kind(Take.class, Take::write, Take::read, PackReach::onTake);             // 2
            kind(Stock.class, Stock::write, Stock::read, PackReach::onStock);         // 3
            kind(UseEgg.class, UseEgg::write, UseEgg::read, PackReach::onUseEgg);     // 4
            kind(Carve.class, Carve::write, Carve::read, PackReach::onCarve);         // 5
            kind(UnSpear.class, UnSpear::write, UnSpear::read, PackReach::onUnSpear); // 6
            kind(MasteryAsk.class, MasteryAsk::write, MasteryAsk::read, PackReach::onMasteryAsk);   // 7
            kind(MasteryIs.class, MasteryIs::write, MasteryIs::read, PackReach::onMasteryIs);       // 8
            com.handsonextras.HandsOnExtras.modBus().addListener(net.neoforged.bus.api.EventPriority.NORMAL, false,
                    net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent.class, e -> {
                        net.neoforged.neoforge.network.registration.PayloadRegistrar reg = e.registrar("1").optional();
                        reg.playBidirectional(Raw.TYPE, Raw.CODEC, PackReach::onRaw);
                    });
            ready = true;
            com.handsonextras.HO.debug("[HOD-PACK] backpack reach ready (Hands On Extras 1.0.0)");
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-PACK] could not set up backpack reach: " + t);
        }
    }

    // ---------------------------------------------------------------- client side
    private static int saidAsk, saidReply, saidGot;
    public static void ask() {
        try {
            if (!ready) { if (saidAsk++ < 1) com.handsonextras.HO.warn("[HOD-PACK] can't ask: no channel"); return; }
            CHANNEL.sendToServer(new Ask());
            if (saidAsk++ < 1) com.handsonextras.HO.debug("[HOD-PACK] asked the server what's in your backpacks");
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (saidAsk++ < 3) com.handsonextras.HO.warn("[HOD-PACK] ask failed: " + t);
        }
    }
    public static void take(int entry) {
        int inv = (entry - BASE) / 10000, slot = (entry - BASE) % 10000;
        try { if (ready) CHANNEL.sendToServer(new Take(inv, slot)); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    public static boolean isEntry(int e) { return e >= BASE; }

    /**
     * The cutting board's secret: the egg you're holding is used up. Done on the server only, which then tells your
     * side what you're holding -- never guessed on your side first (when the two disagreed, nothing could be placed).
     */
    public static void useEgg() { useHeld(0); }
    /** What you're holding is used up: 0 an egg, 1 kelp (only if that's what it is). */
    /** R with an axe at a log in the world: carve it into that wood's chopping block (the server checks it all). */
    public static void carve(int x, int y, int z) {
        try { if (ready) CHANNEL.sendToServer(new Carve(x, y, z)); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    /** R with a fish on your spear: take it off. */
    public static final class UnSpear {
        static void write(UnSpear a, FriendlyByteBuf b) { }
        static UnSpear read(FriendlyByteBuf b) { return new UnSpear(); }
    }
    public static void unSpear() {
        try { if (ready) CHANNEL.sendToServer(new UnSpear()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void onUnSpear(UnSpear u, Supplier<Ctx> ctx) {
        Ctx nc = ctx.get();
        try { ServerPlayer p = nc.getSender(); if (p != null) com.handsonextras.Spears.takeOff(p); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); }
        finally { nc.setPacketHandled(true); }
    }

    public static final class Carve {
        final int x, y, z;
        Carve(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        static void write(Carve a, FriendlyByteBuf b) { b.writeInt(a.x); b.writeInt(a.y); b.writeInt(a.z); }
        static Carve read(FriendlyByteBuf b) { return new Carve(b.readInt(), b.readInt(), b.readInt()); }
    }
    private static void onCarve(Carve c, Supplier<Ctx> ctx) {
        Ctx nc = ctx.get();
        try {
            ServerPlayer p = nc.getSender();
            if (p == null) return;
            ItemStack held = p.getMainHandItem();
            net.minecraft.resources.ResourceLocation hk = held == null || held.isEmpty() ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem());
            if (hk == null || !hk.getPath().endsWith("_axe") || hk.getPath().endsWith("pickaxe")) return;
            Object level = p.getClass().getMethod("level").invoke(p);           // its level
            Class<?> bpC = Class.forName("net.minecraft.core.BlockPos");
            Object pos = bpC.getConstructor(int.class, int.class, int.class).newInstance(c.x, c.y, c.z);
            // close enough to reach
            double dx = c.x + 0.5 - (Double) p.getClass().getMethod("getX").invoke(p), dy = c.y + 0.5 - (Double) p.getClass().getMethod("getY").invoke(p), dz = c.z + 0.5 - (Double) p.getClass().getMethod("getZ").invoke(p);
            if (dx * dx + dy * dy + dz * dz > 49.0) return;
            Object state = level.getClass().getMethod("getBlockState", bpC).invoke(level, pos);   // getBlockState
            Object block = state.getClass().getMethod("getBlock").invoke(state);               // getBlock
            net.minecraft.resources.ResourceLocation bk = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey((net.minecraft.world.level.block.Block) block);
            if (bk == null) return;
            net.minecraft.world.level.block.Block chop = ChoppingBlocks.forLog(bk);
            if (chop == null) {                                                        // any other wood (a modded one): carved in place, marked
                if (com.handsonextras.station.ChopStation.planksFor(new ItemStack((net.minecraft.world.level.block.Block) block)) == null) { com.handsonextras.HO.warn("[HOD-CHOP] can't carve " + bk + ": no planks found for it"); return; }
                Object upright = upright(state);
                Class<?> bsC0 = Class.forName("net.minecraft.world.level.block.state.BlockState");
                if (upright != state) level.getClass().getMethod("setBlock", bpC, bsC0, int.class).invoke(level, pos, upright, 3);
                com.handsonextras.station.ChopMark.mark((net.minecraft.world.level.Level) level, (net.minecraft.core.BlockPos) pos);
                if (level instanceof net.minecraft.world.level.Level lv0 && pos instanceof net.minecraft.core.BlockPos bp0)
                    lv0.playSound(null, bp0, net.minecraft.sounds.SoundEvents.AXE_STRIP, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 0.9F);
                com.handsonextras.HO.warn("[HOD-CHOP] carved " + bk + " (another mod's wood) into a chopping block");
                return;
            }
            Object chopState = chop.getClass().getMethod("defaultBlockState").invoke(chop);            // defaultBlockState
            Class<?> bsC = Class.forName("net.minecraft.world.level.block.state.BlockState");
            level.getClass().getMethod("setBlock", bpC, bsC, int.class).invoke(level, pos, chopState, 3);   // setBlock
            // the sound of the axe carving it
            // (1.21: several 6-argument playSounds now; called directly, not looked up by name)
            if (level instanceof net.minecraft.world.level.Level lv && pos instanceof net.minecraft.core.BlockPos bp) {
                lv.playSound(null, bp, net.minecraft.sounds.SoundEvents.AXE_STRIP, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 0.9F);
                lv.playSound(null, bp, net.minecraft.sounds.SoundEvents.WOOD_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 0.7F, 0.8F);
            }
            com.handsonextras.HO.debug("[HOD-CHOP] carved " + bk + " into a chopping block");
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-CHOP] carve failed: " + e);
        } finally {
            nc.setPacketHandled(true);
        }
    }

    /** The log stood upright (its axis set to y), if it has an axis. */
    private static Object upright(Object state) {
        try {
            java.util.Collection<?> props = null;
            for (String n : new String[]{"getProperties", "m_61147_"})
                try { props = (java.util.Collection<?>) state.getClass().getMethod(n).invoke(state); break; } catch (NoSuchMethodException ignored) { }
            if (props == null) return state;
            for (Object p : props) {
                String name = null;
                for (String n : new String[]{"getName", "m_61708_"})
                    try { name = (String) p.getClass().getMethod(n).invoke(p); break; } catch (NoSuchMethodException ignored) { }
                if (!"axis".equals(name)) continue;
                Class<?> ax = Class.forName("net.minecraft.core.Direction$Axis");
                Object y = null;
                for (Object c : ax.getEnumConstants()) if (((Enum<?>) c).name().equals("Y")) y = c;
                Class<?> propC = Class.forName("net.minecraft.world.level.block.state.properties.Property");
                for (String n : new String[]{"setValue", "m_61124_"})
                    try { return state.getClass().getMethod(n, propC, Comparable.class).invoke(state, p, y); } catch (NoSuchMethodException ignored) { }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return state;
    }

    public static void useHeld(int kind) {
        try { if (ready) CHANNEL.sendToServer(new UseEgg(kind)); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    public static final class UseEgg {
        final int kind;
        UseEgg(int kind) { this.kind = kind; }
        static void write(UseEgg a, FriendlyByteBuf b) { b.writeInt(a.kind); }
        static UseEgg read(FriendlyByteBuf b) { return new UseEgg(b.readInt()); }
    }
    private static boolean isMelon(ItemStack s) {
        try {
            net.minecraft.resources.ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem());
            return k != null && k.getPath().equals("melon");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    private static void onUseEgg(UseEgg u, Supplier<Ctx> ctx) {
        Ctx c = ctx.get();
        try {
            ServerPlayer p = c.getSender();
            if (p == null) return;
            if (u.kind == 3) {                                               // a fish's bones picked up off the board: bone meal
                if (!com.handsonextras.station.OneOnBoard.takeBones(p)) return;
                net.minecraft.world.item.Item bm = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(com.handsonextras.HO.rl("minecraft", "bone_meal"));
                ItemStack give = new ItemStack(bm, 2);
                if (!p.getInventory().add(give) && !give.isEmpty()) {
                    try { p.getClass().getMethod("drop", ItemStack.class, boolean.class).invoke(p, give, false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                }
                if (p.containerMenu != null) p.containerMenu.broadcastChanges();
                return;
            }
            AbstractContainerMenu menu = p.containerMenu;
            if (menu == null) return;
            ItemStack held = menu.getCarried();
            if (held == null || held.isEmpty()) return;
            boolean ok = u.kind == 2 ? isMelon(held) : u.kind == 1 ? com.handsonextras.station.TakeOne.isKelp(held) : com.handsonextras.station.TakeOne.isEgg(held);
            if (!ok) return;
            held.shrink(1);
            if (held.isEmpty()) menu.setCarried(ItemStack.EMPTY);
            if (u.kind == 2) {                                               // karate-chopped: 3 to 7 slices, like breaking one
                net.minecraft.world.item.Item sl = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(com.handsonextras.HO.rl("minecraft", "melon_slice"));
                if (sl != null) {
                    ItemStack give = new ItemStack(sl, 3 + new java.util.Random().nextInt(5));
                    if (!p.getInventory().add(give) && !give.isEmpty()) {
                        try { p.getClass().getMethod("drop", ItemStack.class, boolean.class).invoke(p, give, false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                    }
                }
            }
            menu.broadcastChanges();                                                 // your side is told what you now hold
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-EGG] use failed: " + e);
        } finally {
            c.setPacketHandled(true);
        }
    }
    /** Moves one of a backpack entry's items into the player's own inventory (a bowl to serve with, say). */
    public static void stock(int entry) {
        int inv = (entry - BASE) / 10000, slot = (entry - BASE) % 10000;
        try { if (ready) CHANNEL.sendToServer(new Stock(inv, slot)); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    public static final class Stock {
        final int inv, slot;
        Stock(int inv, int slot) { this.inv = inv; this.slot = slot; }
        static void write(Stock t, FriendlyByteBuf b) { b.writeInt(t.inv); b.writeInt(t.slot); }
        static Stock read(FriendlyByteBuf b) { return new Stock(b.readInt(), b.readInt()); }
    }
    private static void onStock(Stock t, Supplier<Ctx> ctx) {
        Ctx c = ctx.get();
        try {
            ServerPlayer p = c.getSender();
            if (p == null || t.inv < 0) return;
            ItemStack holder = carried(p).get(t.inv);
            IItemHandler h = holder == null ? null : handlerOf(holder);
            if (h == null || t.slot < 0 || t.slot >= h.getSlots()) return;
            ItemStack one = h.extractItem(t.slot, 1, true);
            if (one == null || one.isEmpty()) return;
            ItemStack copy = one.copy();
            if (!p.getInventory().add(copy)) return;          // no room
            h.extractItem(t.slot, 1, false);
            if (p.containerMenu != null) p.containerMenu.broadcastChanges();
            reply(p);
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-PACK] stock failed: " + e);
        } finally {
            c.setPacketHandled(true);
        }
    }

    // ---------------------------------------------------------------- messages
    public static final class Ask {
        static void write(Ask a, FriendlyByteBuf b) { b.writeInt(0); }
        static Ask read(FriendlyByteBuf b) { b.readInt(); return new Ask(); }
    }

    public static final class Take {
        final int inv, slot;
        Take(int inv, int slot) { this.inv = inv; this.slot = slot; }
        static void write(Take t, FriendlyByteBuf b) { b.writeInt(t.inv); b.writeInt(t.slot); }
        static Take read(FriendlyByteBuf b) { return new Take(b.readInt(), b.readInt()); }
    }

    public static final class Found {
        final List<int[]> where = new ArrayList<>();       // inv slot, backpack slot, count
        final List<String> ids = new ArrayList<>();
        static void write(Found f, FriendlyByteBuf b) {
            b.writeInt(f.where.size());
            for (int i = 0; i < f.where.size(); i++) {
                int[] w = f.where.get(i);
                b.writeInt(w[0]); b.writeInt(w[1]); b.writeInt(w[2]);
                byte[] id = f.ids.get(i).getBytes(StandardCharsets.UTF_8);
                b.writeInt(id.length);
                b.writeCharSequence(f.ids.get(i), StandardCharsets.UTF_8);
            }
        }
        static Found read(FriendlyByteBuf b) {
            Found f = new Found();
            int n = Math.min(4096, b.readInt());
            for (int i = 0; i < n; i++) {
                int inv = b.readInt(), slot = b.readInt(), count = b.readInt(), len = b.readInt();
                f.where.add(new int[]{inv, slot, count});
                f.ids.add(b.readCharSequence(len, StandardCharsets.UTF_8).toString());
            }
            return f;
        }
    }

    // ---------------------------------------------------------------- server side
    private static IItemHandler handlerOf(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        IItemHandler h = sophisticated(s);                    // Sophisticated Backpacks: through its own wrapper
        if (h != null) return h;
        try {
            return s.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.ITEM);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return null;
        }
    }

    // Sophisticated Backpacks keeps a backpack's items behind its own capability (CapabilityBackpackWrapper);
    // the wrapper's getInventoryHandler() is the backpack's inventory. Looked up by reflection: no hard dependency.
    private static Object sbCap;
    private static boolean sbTried;
    private static java.lang.reflect.Method sbInventory;

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static IItemHandler sophisticated(ItemStack s) {
        try {
            if (!sbTried) {
                sbTried = true;
                try {
                    Class<?> c = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper");
                    sbCap = c.getMethod("getCapabilityInstance").invoke(null);
                    com.handsonextras.HO.debug("[HOD-PACK] Sophisticated Backpacks found");
                } catch (ClassNotFoundException t) {                    // (not installed: nothing to report)
                } catch (Throwable t) { com.handsonextras.HO.oops(t);
                    com.handsonextras.HO.debug("[HOD-PACK] no Sophisticated Backpacks capability: " + t);
                }
            }
            if (sbCap == null) return null;
            Object wrapper = s.getCapability((net.neoforged.neoforge.capabilities.ItemCapability) sbCap);
            if (wrapper == null) return null;
            if (sbInventory == null) sbInventory = findNoArg(wrapper.getClass(), "getInventoryHandler");
            Object inv = sbInventory.invoke(wrapper);
            return inv instanceof IItemHandler ih ? ih : null;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return null;
        }
    }

    private static java.lang.reflect.Method findNoArg(Class<?> c, String name) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (java.lang.reflect.Method m : k.getDeclaredMethods())
                if (m.getName().equals(name) && m.getParameterCount() == 0) { m.setAccessible(true); return m; }
        }
        for (Class<?> i : c.getInterfaces()) {
            for (java.lang.reflect.Method m : i.getMethods())
                if (m.getName().equals(name) && m.getParameterCount() == 0) return m;
        }
        throw new NoSuchMethodException(name);
    }

    private static void onAsk(Ask a, Supplier<Ctx> ctx) {
        Ctx c = ctx.get();
        try {
            ServerPlayer p = c.getSender();
            if (p != null) reply(p);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-PACK] list failed: " + t);
        } finally {
            c.setPacketHandled(true);
        }
    }

    /** Where an item that holds items can be: inventory slots 0..35, and worn Curios (100 + index). */
    private static java.util.Map<Integer, ItemStack> carried(ServerPlayer p) {
        java.util.Map<Integer, ItemStack> out = new java.util.LinkedHashMap<>();
        List<ItemStack> inv = p.getInventory().items;
        for (int i = 0; i < inv.size() && i < 36; i++) if (!inv.get(i).isEmpty()) out.put(i, inv.get(i));
        IItemHandler worn = curios(p);
        if (worn != null) for (int k = 0; k < worn.getSlots() && k < 200; k++) {
            ItemStack w = worn.getStackInSlot(k);
            if (w != null && !w.isEmpty()) out.put(100 + k, w);
        }
        return out;
    }

    // Curios (the back slot a backpack is worn in), by reflection: CuriosApi.getCuriosInventory(entity) ->
    // ICuriosItemHandler.getEquippedCurios(); older Curios: CuriosApi.getCuriosHelper().getEquippedCurios(entity).
    private static boolean curiosSaid;
    @SuppressWarnings("rawtypes")
    private static IItemHandler curios(ServerPlayer p) {
        try {
            Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
            Object lazy = null;
            for (java.lang.reflect.Method m : api.getMethods()) {
                if (m.getName().equals("getCuriosInventory") && m.getParameterCount() == 1) { lazy = m.invoke(null, p); break; }
            }
            if (lazy != null) {
                Object h = resolve(lazy);
                if (h != null) {
                    Object eq = findNoArg(h.getClass(), "getEquippedCurios").invoke(h);
                    if (eq instanceof IItemHandler ih) return ih;
                }
            }
            Object helper = api.getMethod("getCuriosHelper").invoke(null);
            for (java.lang.reflect.Method m : helper.getClass().getMethods()) {
                if (m.getName().equals("getEquippedCurios") && m.getParameterCount() == 1) {
                    Object eq = resolve(m.invoke(helper, p));
                    if (eq instanceof IItemHandler ih) return ih;
                }
            }
        } catch (ClassNotFoundException e) {
            if (!curiosSaid) { curiosSaid = true; com.handsonextras.HO.debug("[HOD-PACK] Curios isn't installed"); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!curiosSaid) { curiosSaid = true; com.handsonextras.HO.warn("[HOD-PACK] couldn't read worn Curios: " + t); }
        }
        return null;
    }

    private static Object resolve(Object lazyOrOptional) {
        if (lazyOrOptional == null) return null;
        if (lazyOrOptional instanceof java.util.Optional<?> o) return o.orElse(null);
        return lazyOrOptional;
    }

    private static final Map<ServerPlayer, long[]> lastSent = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static void reply(ServerPlayer p) {
        Found f = new Found();
        int packs = 0;
        StringBuilder holders = new StringBuilder();
        for (java.util.Map.Entry<Integer, ItemStack> en : carried(p).entrySet()) {
            int i = en.getKey();
            IItemHandler h = handlerOf(en.getValue());
            if (h == null) continue;
            packs++;
            if (holders.length() < 300) holders.append(' ').append(i >= 100 ? "worn:" : "").append(BuiltInRegistries.ITEM.getKey(en.getValue().getItem())).append('[').append(h.getSlots()).append(']');
            int slots = Math.min(h.getSlots(), 9999);
            for (int s = 0; s < slots && f.where.size() < 1024; s++) {
                ItemStack st = h.getStackInSlot(s);
                if (st == null || st.isEmpty()) continue;
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(st.getItem());
                if (id == null) continue;
                f.where.add(new int[]{i, s, st.getCount()});
                f.ids.add(id.toString());
            }
        }
        if (saidReply++ < 3) com.handsonextras.HO.debug("[HOD-PACK] server: " + packs + " item holders in inventory:" + holders + " -> " + f.where.size() + " stacks");
        // only when something changed (or now and then anyway): the same list every second made a hitch each time
        int hash = f.ids.hashCode();
        for (int[] w : f.where) hash = hash * 31 + java.util.Arrays.hashCode(w);
        long now = System.currentTimeMillis();
        long[] last = lastSent.get(p);
        if (last != null && last[0] == hash && now - last[1] < 15_000L) return;
        lastSent.put(p, new long[]{hash, now});
        CHANNEL.sendTo(p, f);
    }

    private static void onFound(Found f, Supplier<Ctx> ctx) {
        Ctx c = ctx.get();
        try {
            Map<Integer, ItemStack> now = new java.util.HashMap<>();
            for (int i = 0; i < f.where.size(); i++) {
                int[] w = f.where.get(i);
                Item item = BuiltInRegistries.ITEM.get(com.handsonextras.HO.rl(f.ids.get(i)));
                if (item == null) continue;
                now.put(BASE + w[0] * 10000 + w[1], new ItemStack(item, w[2]));
            }
            FOUND.keySet().retainAll(now.keySet());
            FOUND.putAll(now);
            if (saidGot++ < 3) com.handsonextras.HO.debug("[HOD-PACK] got " + now.size() + " stacks from backpacks");
            foundAt = System.nanoTime();
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-PACK] read failed: " + t);
        } finally {
            c.setPacketHandled(true);
        }
    }

    private static void onTake(Take t, Supplier<Ctx> ctx) {
        Ctx c = ctx.get();
        try {
            ServerPlayer p = c.getSender();
            if (p == null || t.inv < 0) return;
            ItemStack holder = carried(p).get(t.inv);
            IItemHandler h = holder == null ? null : handlerOf(holder);
            if (h == null || t.slot < 0 || t.slot >= h.getSlots()) return;
            AbstractContainerMenu menu = p.containerMenu;
            if (menu == null || !menu.getCarried().isEmpty()) return;       // hand must be empty
            ItemStack one = h.extractItem(t.slot, 1, false);
            if (one == null || one.isEmpty()) return;
            menu.setCarried(one);
            menu.broadcastChanges();
            reply(p);                                                        // the bag sees the new count
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            com.handsonextras.HO.warn("[HOD-PACK] take failed: " + e);
        } finally {
            c.setPacketHandled(true);
        }
    }

    // ---------------------------------------------------------------- mastery: how much you've done (for the Mastery panel)
    /** Client: halves you've split at chopping blocks, as the server last said (-1: not heard yet). */
    public static volatile int chopMastery = -1;
    public static void askMastery() {
        try { if (ready) CHANNEL.sendToServer(new MasteryAsk()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    public static final class MasteryAsk {
        static void write(MasteryAsk a, FriendlyByteBuf b) { }
        static MasteryAsk read(FriendlyByteBuf b) { return new MasteryAsk(); }
    }
    public static final class MasteryIs {
        final int chop;
        MasteryIs(int chop) { this.chop = chop; }
        static void write(MasteryIs a, FriendlyByteBuf b) { b.writeInt(a.chop); }
        static MasteryIs read(FriendlyByteBuf b) { return new MasteryIs(b.readInt()); }
    }
    private static void onMasteryAsk(MasteryAsk m, Supplier<Ctx> ctx) {
        try {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            int n = p.getPersistentData().getInt("hox_chop_mastery");
            CHANNEL.sendTo(p, new MasteryIs(n));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); } finally { ctx.get().setPacketHandled(true); }
    }
    private static void onMasteryIs(MasteryIs m, Supplier<Ctx> ctx) {
        chopMastery = m.chop;
        ctx.get().setPacketHandled(true);
    }
}
