package com.handsonextras.client;

/**
 * Out in the world (not at the block): an axe left stuck in a chopping block's log is drawn there, in its log, by
 * the scene renderer (SceneRenderer.renderStation, see ChopWorldMixin). At the block itself ChopBlock draws it.
 */
public final class ChopWorld {
    private ChopWorld() { }
    private static java.lang.reflect.Method mType, mState, mFocused, mToWorld, mPos;

    public static void render(Object station, com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.world.phys.Vec3 cam,
                              net.minecraft.client.renderer.MultiBufferSource buf, net.minecraft.client.multiplayer.ClientLevel level) {
        try {
            if (station == null) return;
            Class<?> c = station.getClass();
            if (mType == null) {
                mType = c.getMethod("type"); mState = c.getMethod("state"); mFocused = c.getMethod("isFocused");
                mToWorld = c.getMethod("toWorld", float.class, float.class, float.class); mPos = c.getMethod("pos");
            }
            Boolean chop = IS_CHOP.get(station);                         // (asked once per station: every station drawn comes through here)
            if (chop == null) { Object type = mType.invoke(station); chop = type != null && idOf(type).equals(com.handsonextras.station.ChopStation.ID.toString()); IS_CHOP.put(station, chop); }
            if (!chop) return;
            boolean focused = Boolean.TRUE.equals(mFocused.invoke(station));
            if (focused) ChopBlock.idleForget(station);
            else if (station instanceof com.pockyl.diegesis.api.client.StationView sv0) ChopBlock.idleLook(sv0);
            com.pockyl.diegesis.api.state.StationState st = (com.pockyl.diegesis.api.state.StationState) mState.invoke(station);
            float[] wa = focused ? ChopBlock.worldAxe() : null;
            if (focused && wa == null) return;
            int slot = focused ? 0 : com.handsonextras.station.ChopStation.lodgedAt(st);
            if (slot < 0) return;
            int where = com.handsonextras.station.ChopStation.whereOf(slot);
            net.minecraft.world.item.ItemStack axe = focused ? ChopBlock.stuckAxe() : st.getItem(com.pockyl.diegesis.api.state.SlotRef.of(com.handsonextras.station.ChopStation.AXE, slot));
            net.minecraft.world.item.ItemStack log0 = st.getItem(com.pockyl.diegesis.api.state.SlotRef.of(com.handsonextras.station.ChopStation.WOOD, 0));
            float xc = where == 0 && log0 != null ? ChopBlock.cutTurn(station, log0, com.handsonextras.station.ChopStation.dirOf(slot)) : 0.0F;
            if (focused) xc = wa[4];
            net.minecraft.world.phys.Vec3 o = (net.minecraft.world.phys.Vec3) mToWorld.invoke(station, 0.0F, 0.0F, 0.0F);
            double[] ax = sub((net.minecraft.world.phys.Vec3) mToWorld.invoke(station, 1.0F, 0.0F, 0.0F), o);
            double[] ay = sub((net.minecraft.world.phys.Vec3) mToWorld.invoke(station, 0.0F, 1.0F, 0.0F), o);
            double[] az = sub((net.minecraft.world.phys.Vec3) mToWorld.invoke(station, 0.0F, 0.0F, 1.0F), o);
            org.joml.Matrix4f m = new org.joml.Matrix4f(
                    (float) ax[0], (float) ax[1], (float) ax[2], 0.0F,
                    (float) ay[0], (float) ay[1], (float) ay[2], 0.0F,
                    (float) az[0], (float) az[1], (float) az[2], 0.0F,
                    (float) (o.f_82479_ - cam.f_82479_), (float) (o.f_82480_ - cam.f_82480_), (float) (o.f_82481_ - cam.f_82481_), 1.0F);
            int light = 0xF000F0;
            try {
                net.minecraft.core.BlockPos bp = (net.minecraft.core.BlockPos) mPos.invoke(station);
                int a = net.minecraft.client.renderer.LevelRenderer.m_109541_((net.minecraft.world.level.BlockAndTintGetter) (Object) level, bp);
                int b = net.minecraft.client.renderer.LevelRenderer.m_109541_((net.minecraft.world.level.BlockAndTintGetter) (Object) level, bp.m_7494_());
                light = Math.max(a & 0xFFFF, b & 0xFFFF) | (Math.max(a >>> 16, b >>> 16) << 16);
            } catch (Throwable ignored) { }
            ps.m_85836_();
            ps.m_85850_().m_252922_().mul(m);
            try {
                if (xc != 0.0F) { float rc = (float) Math.cos(Math.toRadians(xc)), sn = (float) Math.sin(Math.toRadians(xc)); m2(ps).translate(8.0F, 0.0F, 8.0F).mul(new org.joml.Matrix4f(rc, 0.0F, -sn, 0.0F, 0.0F, 1.0F, 0.0F, 0.0F, sn, 0.0F, rc, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F)).translate(-8.0F, 0.0F, -8.0F); }   // (the cut runs its own way)
                if (focused) Axe3D.drawWorld(ps, buf, axe, wa[0], wa[1], wa[2], wa[3], 0.8F, light, 40.0F, wa[5]);
                else if (where == 0) Axe3D.drawWorld(ps, buf, axe, 8.0F, 32.0F, 8.0F, 3.0F, 0.8F, light);
                else Axe3D.drawWorld(ps, buf, axe, 8.0F, 21.0F, where == 1 ? 13.0F : 3.0F, 1.5F, 0.8F, light);
            } finally { ps.m_85849_(); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static double[] sub(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        return new double[]{a.f_82479_ - b.f_82479_, a.f_82480_ - b.f_82480_, a.f_82481_ - b.f_82481_};
    }
    private static org.joml.Matrix4f m2(com.mojang.blaze3d.vertex.PoseStack ps) { return ps.m_85850_().m_252922_(); }
    private static final java.util.Map<Object, Boolean> IS_CHOP = new java.util.WeakHashMap<>();
    private static java.lang.reflect.Method mId;
    private static String idOf(Object type) {
        try { if (mId == null) mId = type.getClass().getMethod("id"); return String.valueOf(mId.invoke(type)); } catch (Throwable t) { return ""; }
    }
}
