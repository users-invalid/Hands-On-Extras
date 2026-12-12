package com.handsonextras.station;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * What lies on a chopping block, out in the world (when nobody's at it): Diegesis only draws a station's scene
 * while you're at it (a chopping block has no block entity to keep it drawn), so the log (or its halves), the planks
 * and an axe left stuck in it are shown with item displays, kept by the world and seen by everyone. At the block,
 * ChopHide keeps them out of the way of the close-up.
 */
public final class ChopShow {
    private ChopShow() { }
    public static final String TAG = "hox_chop";

    /** Shows what's on the block at pos (a = ChopStore's slots), replacing what was shown. */
    static void show(Level level, BlockPos pos, ItemStack[] a) {
        try {
            if (level == null || level.f_46443_) return;
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(pos.m_123341_(), pos.m_123342_() + 0.5, pos.m_123343_(), pos.m_123341_() + 1, pos.m_123342_() + 3.5, pos.m_123343_() + 1);
            for (Object o : level.m_45976_(Entity.class, box)) { Entity e = (Entity) o; if (e.m_19880_().contains(TAG)) e.m_146870_(); }
            if (a == null) return;
            // one invisible marker over the block, named with what lies on it: the client draws it (ChopOut) with the
            // very models the close-up uses
            StringBuilder n = new StringBuilder("hox_chop|");
            ItemStack log = a[0];
            boolean hasLog = log != null && !log.m_41619_();
            n.append(hasLog ? idOf(log) : "-").append('|');
            n.append(hasLog ? ChopStation.halvesOf(log) : 0).append('|');
            n.append(hasLog ? ChopStation.flatOf(log) : 0).append('|');
            n.append(hasLog ? ChopStation.cutOf(log) : -1).append('|');
            int cy = hasLog ? ChopStation.cutYawOf(log) : Integer.MIN_VALUE;
            n.append(cy == Integer.MIN_VALUE ? "x" : String.valueOf(cy)).append('|');
            boolean any = hasLog;
            for (int i = 0; i < 4; i++) {
                ItemStack p = a[1 + i];
                boolean has = p != null && !p.m_41619_();
                any |= has;
                n.append(has ? idOf(p) : "-").append('|');
            }
            int axSlot = -1; ItemStack axe = null;
            for (int i = 0; i < 12; i++) { ItemStack ax = 5 + i < a.length ? a[5 + i] : null; if (ax != null && !ax.m_41619_()) { axSlot = i; axe = ax; break; } }
            n.append(axe == null ? "-" : idOf(axe)).append('|').append(axSlot);
            any |= axe != null;
            if (!any) return;
            CompoundTag t = new CompoundTag();
            t.m_128359_("id", "minecraft:item_display");
            t.m_128359_("CustomName", "{\"text\":\"" + n + "\"}");
            common(level, t, pos.m_123341_() + 0.5, pos.m_123342_() + 1.0, pos.m_123343_() + 0.5, rotY(0), new float[]{0, 0, 0}, 1.0F, 1.0F, 1.0F);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static String idOf(ItemStack s) {
        net.minecraft.resources.ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.m_41720_());
        return k == null ? "minecraft:oak_log" : k.toString();
    }

    /** A block shown at (x, y, z) + its middle's offset (dx, dy, dz), turned by q, sized sx, sy, sz (its middle stays put). */
    private static void block(Level level, double x, double y, double z, String id, String axis, double dx, double dy, double dz, float[] q, float sx, float sy, float sz) throws Exception {
        CompoundTag t = new CompoundTag();
        t.m_128359_("id", "minecraft:block_display");
        CompoundTag bs = new CompoundTag();
        bs.m_128359_("Name", id);
        if (axis != null) { CompoundTag pr = new CompoundTag(); pr.m_128359_("axis", axis); bs.m_128365_("Properties", pr); }
        t.m_128365_("block_state", bs);
        float[] c = rot(q, sx / 2.0F, sy / 2.0F, sz / 2.0F);                  // (the block's middle, turned: moved back so it sits on the offset)
        common(level, t, x, y, z, q, new float[]{(float) dx - c[0], (float) dy - c[1], (float) dz - c[2]}, sx, sy, sz);
    }
    private static float[] rot(float[] q, float vx, float vy, float vz) {
        float[] p = mul(mul(q, new float[]{vx, vy, vz, 0}), new float[]{-q[0], -q[1], -q[2], q[3]});
        return new float[]{p[0], p[1], p[2]};
    }

    private static float[] rotY(float deg) { double h = Math.toRadians(deg) / 2; return new float[]{0, (float) Math.sin(h), 0, (float) Math.cos(h)}; }
    private static float[] mul(float[] a, float[] b) {                    // quaternion a * b (x, y, z, w)
        return new float[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }
    private static java.lang.reflect.Method mAdd;
    private static void add(Level level, Entity e) throws Exception {
        if (mAdd == null) {
            for (String n : new String[]{"addFreshEntity", "m_7967_"})
                try { mAdd = level.getClass().getMethod(n, Entity.class); break; } catch (NoSuchMethodException ignored) { }
        }
        if (mAdd != null) mAdd.invoke(level, e);
    }
    private static ListTag floats(float... v) { ListTag l = new ListTag(); for (float f : v) l.add((net.minecraft.nbt.Tag) (Object) net.minecraft.nbt.FloatTag.m_128566_(f)); return l; }

    private static void common(Level level, CompoundTag t, double x, double y, double z, float[] rot, float[] tr0, float sx, float sy, float sz) throws Exception {
        ListTag p = new ListTag();
        for (double d : new double[]{x, y, z}) p.add((net.minecraft.nbt.Tag) (Object) net.minecraft.nbt.DoubleTag.m_128500_(d));
        t.m_128365_("Pos", p);
        CompoundTag tr = new CompoundTag();
        tr.m_128365_("left_rotation", floats(rot));
        tr.m_128365_("right_rotation", floats(0, 0, 0, 1));
        tr.m_128365_("translation", floats(tr0));
        tr.m_128365_("scale", floats(sx, sy, sz));
        t.m_128365_("transformation", tr);
        ListTag tags = new ListTag(); tags.add((net.minecraft.nbt.Tag) (Object) net.minecraft.nbt.StringTag.m_129297_(TAG)); t.m_128365_("Tags", tags);
        Entity e = net.minecraft.world.entity.EntityType.m_20645_(t, level, en -> en);
        if (e != null) add(level, e);
    }
}
