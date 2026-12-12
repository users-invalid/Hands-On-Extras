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
        double x = e.getX(), y = e.getY(), z = e.getZ();
        return x >= p.getX() && x < p.getX() + 1 && z >= p.getZ() - 0.5 && z < p.getZ() + 1.5 && y >= p.getY() + 0.5 && y < p.getY() + 3.5;
    }
}
