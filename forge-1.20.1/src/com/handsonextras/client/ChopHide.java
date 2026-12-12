package com.handsonextras.client;

/** At a chopping block, the item displays that show what's on it out in the world (ChopShow) stay out of the close-up. */
public final class ChopHide {
    private ChopHide() { }
    static volatile net.minecraft.core.BlockPos at;                     // the chopping block you're at (ChopBlock), or null
    static volatile long seenAt;                                         // (when ChopBlock last drew it: gone a moment after you leave)
    public static boolean hide(net.minecraft.world.entity.Entity e) {
        net.minecraft.core.BlockPos p = at;
        if (System.nanoTime() - seenAt > 400_000_000L) return false;
        if (p == null || e == null || !(ChopOut.isDisplay(e.getClass()) || e.getClass().getSimpleName().equals("BlockDisplay"))) return false;
        double x = e.m_20185_(), y = e.m_20186_(), z = e.m_20189_();
        return x >= p.m_123341_() && x < p.m_123341_() + 1 && z >= p.m_123343_() - 0.5 && z < p.m_123343_() + 1.5 && y >= p.m_123342_() + 0.5 && y < p.m_123342_() + 3.5;
    }
}
