package com.handsonextras.station;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Chopping blocks from any mod's wood: a log of a wood we have no chopping block of our own for (a modded one) is
 * carved in place: it stays that very log block (so it looks exactly like that wood's log), stood upright, and an
 * invisible marker over it (seen by everyone, kept by the world) says it's a chopping block now.
 */
public final class ChopMark {
    private ChopMark() { }
    public static final String NAME = "hox_chopblock", TAG = "hox_chopmark";

    private static net.minecraft.world.phys.AABB box(BlockPos pos) {
        return new net.minecraft.world.phys.AABB(pos.m_123341_(), pos.m_123342_(), pos.m_123343_(), pos.m_123341_() + 1, pos.m_123342_() + 1, pos.m_123343_() + 1);
    }

    /** Is the log at pos a carved chopping block? (on either side: the marker's name is sent to everyone) */
    public static boolean marked(Object level, BlockPos pos) {
        try {
            if (!(level instanceof Level lv) || pos == null) return false;
            for (Object o : lv.m_45976_(Entity.class, box(pos))) {
                Entity e = (Entity) o;
                net.minecraft.network.chat.Component n = e.m_7770_();
                if (n != null && NAME.equals(n.getString())) return true;
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return false;
    }

    /** (server) marks the log at pos as a chopping block. */
    public static void mark(Level level, BlockPos pos) {
        try {
            if (level == null || level.f_46443_ || marked(level, pos)) return;
            CompoundTag t = new CompoundTag();
            t.m_128359_("id", "minecraft:item_display");
            t.m_128359_("CustomName", "{\"text\":\"" + NAME + "\"}");
            ListTag p = new ListTag();
            for (double d : new double[]{pos.m_123341_() + 0.5, pos.m_123342_() + 0.5, pos.m_123343_() + 0.5}) p.add((net.minecraft.nbt.Tag) (Object) net.minecraft.nbt.DoubleTag.m_128500_(d));
            t.m_128365_("Pos", p);
            ListTag tags = new ListTag(); tags.add((net.minecraft.nbt.Tag) (Object) net.minecraft.nbt.StringTag.m_129297_(TAG)); t.m_128365_("Tags", tags);
            Entity e = net.minecraft.world.entity.EntityType.m_20645_(t, level, en -> en);
            if (e == null) return;
            for (String n : new String[]{"addFreshEntity", "m_7967_"})
                try { level.getClass().getMethod(n, Entity.class).invoke(level, e); break; } catch (NoSuchMethodException ignored) { }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** (server) the log was broken: no chopping block there any more. */
    public static void unmark(Level level, BlockPos pos) {
        try {
            if (level == null || level.f_46443_) return;
            for (Object o : level.m_45976_(Entity.class, box(pos))) {
                Entity e = (Entity) o;
                if (e.m_19880_().contains(TAG)) e.m_146870_();
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** The block tag minecraft:logs (found by reflection, so no names to get wrong on either loader). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> logsTag() {
        try {
            Object blockKey = null;
            for (java.lang.reflect.Field fl : Class.forName("net.minecraft.core.registries.Registries").getFields()) {
                Object v = fl.get(null);
                if (v != null && String.valueOf(v).endsWith("minecraft:block]")) { blockKey = v; break; }
            }
            Class<?> rk = Class.forName("net.minecraft.resources.ResourceKey");
            Class<?> rl = Class.forName("net.minecraft.resources.ResourceLocation");
            Object logs = null;
            for (java.lang.reflect.Constructor<?> c : rl.getDeclaredConstructors())
                if (c.getParameterCount() == 2 && c.getParameterTypes()[0] == String.class && c.getParameterTypes()[1] == String.class) { c.setAccessible(true); logs = c.newInstance("minecraft", "logs"); break; }
            if (logs == null) for (java.lang.reflect.Method m : rl.getMethods())
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == String.class && m.getParameterTypes()[1] == String.class && m.getReturnType() == rl) { logs = m.invoke(null, "minecraft", "logs"); break; }
            for (java.lang.reflect.Method m : net.minecraft.tags.TagKey.class.getMethods())
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == rk && m.getParameterTypes()[1] == rl)
                    return (net.minecraft.tags.TagKey) m.invoke(null, blockKey, logs);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return null;
    }

    /** An entity's world (either loader). */
    public static Object levelOf(Object entity) {
        for (String n : new String[]{"level", "m_9236_", "getLevel", "m_20193_"})
            try { return entity.getClass().getMethod(n).invoke(entity); } catch (Throwable ignored) { }
        return null;
    }
}
