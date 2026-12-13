package com.handsonextras.forge;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A chopping block for every wood: "<wood>_chopping_block", a copy of that wood's log (its look, its toughness, its
 * sound), standing upright. In the creative tab with the functional blocks.
 */
public final class ChoppingBlocks {
    private ChoppingBlocks() {}

    private static final String MOD = "handsonextras";
    /** wood name, the log it copies */
    static final String[][] WOODS = {
            {"oak", "oak_log"}, {"spruce", "spruce_log"}, {"birch", "birch_log"}, {"jungle", "jungle_log"},
            {"acacia", "acacia_log"}, {"dark_oak", "dark_oak_log"}, {"mangrove", "mangrove_log"}, {"cherry", "cherry_log"},
            {"crimson", "crimson_stem"}, {"warped", "warped_stem"}
    };
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, MOD);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MOD);
    static final List<RegistryObject<Item>> ITEM_LIST = new ArrayList<>();
    static final List<RegistryObject<Block>> BLOCK_LIST = new ArrayList<>();
    /** The chopping block a log (or stem) carves into, or null. */
    public static Block forLog(ResourceLocation log) {
        if (!log.getNamespace().equals("minecraft")) return null;
        for (int i = 0; i < WOODS.length; i++) if (WOODS[i][1].equals(log.getPath())) return BLOCK_LIST.get(i).get();
        return null;
    }
    /** The log a chopping block was carved from (what it drops when broken), or the block's own item. */
    public static Item logOf(Block b) {
        for (int i = 0; i < BLOCK_LIST.size(); i++)
            if (BLOCK_LIST.get(i).get() == b) {
                Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", WOODS[i][1]));
                if (it != null) return it;
            }
        return b.asItem();
    }
    /** All the chopping blocks (once registered). */
    public static List<Block> blocks() {
        List<Block> l = new ArrayList<>();
        for (RegistryObject<Block> b : BLOCK_LIST) l.add(b.get());
        return l;
    }

    public static void register() {
        try {
            for (String[] w : WOODS) {
                String name = w[0] + "_chopping_block", log = w[1];
                // (not a copy of the log's settings: the log's map colour asks for its axis, and a chopping block has none)
                RegistryObject<Block> b = BLOCKS.register(name, () -> new Block(BlockBehaviour.Properties.of()
                        .strength(2.0F)                                              // as tough as a log
                        .sound(net.minecraft.world.level.block.SoundType.WOOD)));  // and sounds like wood
                BLOCK_LIST.add(b);
                ITEM_LIST.add(ITEMS.register(name, () -> new BlockItem(b.get(), new Item.Properties())));
            }
            var bus = FMLJavaModLoadingContext.get().getModEventBus();
            BLOCKS.register(bus);
            ITEMS.register(bus);
            tab(bus);
            com.handsonextras.HO.debug("[HOD-CHOP] " + WOODS.length + " chopping blocks registered");
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-CHOP] couldn't register the chopping blocks: " + t);
        }
    }

    /** Our own creative tab, "Hands On Extras", with a chopping block for its picture. (Built by finding the game's
     *  tab builder methods by their shapes, so no names to get wrong.) */
    private static final DeferredRegister<Object> TABS = DeferredRegister.create(new ResourceLocation("minecraft", "creative_mode_tab"), MOD);
    private static void tab(net.minecraftforge.eventbus.api.IEventBus bus) throws Exception {
        TABS.register("hands_on_extras", () -> {
            try {
                Class<?> tabC = Class.forName("net.minecraft.world.item.CreativeModeTab");
                java.lang.reflect.Method mk = null;
                for (java.lang.reflect.Method m : tabC.getMethods())
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0 && m.getReturnType().getName().endsWith("$Builder")) mk = m;
                Object b = mk.invoke(null);
                Class<?> bc = b.getClass();
                Class<?> comp = Class.forName("net.minecraft.network.chat.Component");
                Class<?> gen = null;
                for (Class<?> k : tabC.getDeclaredClasses()) if (k.isInterface() && k.getName().endsWith("DisplayItemsGenerator")) gen = k;
                Class<?> outC = null;
                for (Class<?> k : tabC.getDeclaredClasses()) if (k.isInterface() && k.getName().endsWith("$Output")) outC = k;
                final Class<?> fOut = outC;
                Object title = comp.getMethod("m_237113_", String.class).invoke(null, "Hands On Extras");   // Component.literal
                Object gener = java.lang.reflect.Proxy.newProxyInstance(gen.getClassLoader(), new Class<?>[]{gen}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) return method.getName().equals("hashCode") ? 0 : method.getName().equals("equals") ? proxy == args[0] : "hands_on_extras";
                    Object out = args[args.length - 1];
                    java.lang.reflect.Method acc = null;
                    for (java.lang.reflect.Method m : fOut.getMethods())
                        if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getName().equals("net.minecraft.world.level.ItemLike")) acc = m;
                    for (RegistryObject<Item> it : ITEM_LIST) acc.invoke(out, it.get());
                    return null;
                });
                for (java.lang.reflect.Method m : bc.getMethods()) {
                    if (m.getParameterCount() != 1) continue;
                    Class<?> p = m.getParameterTypes()[0];
                    if (p == comp) b = m.invoke(b, title);
                    else if (p == java.util.function.Supplier.class)
                        b = m.invoke(b, (java.util.function.Supplier<Object>) () -> new net.minecraft.world.item.ItemStack(ITEM_LIST.get(0).get()));
                    else if (p == gen) b = m.invoke(b, gener);
                }
                for (java.lang.reflect.Method m : bc.getMethods())
                    if (m.getParameterCount() == 0 && m.getReturnType() == tabC) return m.invoke(b);
                throw new IllegalStateException("no build()");
            } catch (Throwable t) { com.handsonextras.HO.oops(t);
                com.handsonextras.HO.warn("[HOD-CHOP] creative tab failed: " + t);
                throw new RuntimeException(t);
            }
        });
        TABS.register(bus);
    }
}
