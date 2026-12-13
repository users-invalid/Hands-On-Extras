package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.state.SlotRef;
import com.pockyl.diegesis.api.state.StationState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * At the chopping block (ChopStation): an axe waits at the side of your screen. Click it to pick it up, click its spot
 * to put it back. With a log on the block, lift the axe up high and swing it down onto the log: it splits in two, the
 * halves fall open, and it's planks (lying on the block for you to take and put in your bag).
 * Also: out in the world, R with an axe in your hand while looking at a log carves it into a chopping block.
 */
public final class ChopBlock {
    private ChopBlock() { }

    /** The chopping block's client behaviour: just marks the station as ours. */
    /** A log it can split, planks, or an axe: what the chopping block takes. */
    static boolean woodThing(ItemStack st) {
        try {
            if (st == null) return false;
            if (com.handsonextras.station.ChopStation.planksFor(st) != null || com.handsonextras.station.ChopStation.isAxeItem(st)) return true;
            net.minecraft.resources.ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem());
            return id != null && id.getPath().endsWith("planks");
        } catch (Throwable t) { return false; }
    }

    public static final class Behavior implements StationBehavior {
        /** Hands-On's own item strip (the bag off): only the wood things the block takes, logs, planks and axes. */
        @Override
        public void onOpen(StationView s) {
            try { s.setInventoryFilter(ChopBlock::woodThing); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        }
        /** (the bag asks this) what's useful here: logs to split, planks to put away. */
        boolean usable(StationView st, ItemStack s) {
            return com.handsonextras.station.ChopStation.isLog(s) || com.handsonextras.station.ChopStation.isPlank(s);
        }
    }

    private static final Random R = new Random();
    private static boolean holding, armed, rWas;
    private static float lastHy = Float.NaN, swingV, splitT = 99.0F, thudT = 99.0F, hoverGlow;
    private static long lastNs;
    private static float pitchS = Float.NaN;
    private static float[] lastCa, lastCb, lastAb, lastAt, lastBb, lastBt;
    /** How far a point is from a line on screen (a standing half, bottom to top); far away when unknown. */
    private static double segDist(double x, double y, float[] a, float[] b) {
        if (a == null || b == null) return 1e9;
        double vx = b[0] - a[0], vy = b[1] - a[1], l2 = vx * vx + vy * vy;
        double t = l2 < 1e-6 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * vx + (y - a[1]) * vy) / l2));
        return Math.hypot(x - (a[0] + vx * t), y - (a[1] + vy * t));
    }
    private static int lastStanding, aim = -1;
    private static float noT = 99.0F, noAxeT = 99.0F;
    private static boolean carryingLog() {
        try {
            ItemStack c = Minecraft.getInstance().player.containerMenu.getCarried();
            return c != null && !c.isEmpty() && com.handsonextras.station.ChopStation.isLog(c);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    /** Empty plank spots don't catch clicks (they sat over the block's top: a log couldn't be dropped onto it). */
    private static void planksClickable(StationView s) {
        try {
            StationState state = (StationState) s.state();
            for (int i = 0; i < 4; i++) {
                ItemStack it = state.getItem(SlotRef.of("planks", i));
                boolean full = it != null && !it.isEmpty();
                s.node("plank_" + i).ifPresent(n -> n.setEnabled(full));
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    private static boolean planksOn(StationView s) {
        try { return com.handsonextras.station.ChopStation.planksLeft((StationState) s.state()); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    private static int shownHalves = -1;
    private static String shownModel = "";
    private static StationView shownAt;
    private static StationView st;
    private static ItemStack axe = ItemStack.EMPTY, unusedLog = ItemStack.EMPTY;
    private static final List<float[]> chips = new ArrayList<>();          // x, y, vx, vy, age, life, size, colour, floor (where it lands; NaN: it doesn't)
    /** A bad swing: the axe's stuck in the log. Hold the mouse and pull up to wrench it out (and the log splits as it comes). */
    private static boolean stuck;
    private static float stuckPull, stuckT, yankT = 99.0F, stuckPitch, creakT;
    private static float[] stuckGrip, stuckTarget;
    private static int stuckWhich, swingsSinceStuck = 3;
    private static float[] stuckDir;                                   // the crack's line on screen {dx, dy} (the blade lies along it)
    private static int crackOn = -1;                                    // the log's crack shown: -1 none, 0 the whole log, 1 / 2 a laid half
    private static ItemStack stuckLog = ItemStack.EMPTY;
    private static final float SPLIT_T = 0.35F;

    private static java.lang.reflect.Method mBeh; private static Class<?> mBehFor;
    static boolean isChop(StationView s) {
        try {
            if (mBeh == null || mBehFor != s.getClass()) { mBeh = s.getClass().getMethod("behavior"); mBehFor = s.getClass(); }
            return mBeh.invoke(s) instanceof Behavior;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    static boolean holdingAxe() { return holding; }

    private static ItemStack logOn(StationView s) {
        try {
            StationState state = (StationState) s.state();
            ItemStack it = state.getItem(SlotRef.of("wood", 0));
            return it == null ? ItemStack.EMPTY : it;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return ItemStack.EMPTY; }
    }

    /** The axe you carry: the same one the server wears down (ChopStation.pickAxe). */
    private static ItemStack yourAxe(Minecraft mc) {
        try {
            ItemStack a = com.handsonextras.station.ChopStation.pickAxe(mc.player);
            if (a != null) return a;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return ItemStack.EMPTY;                                       // (no axe on you: none to pick up)
    }
    private static ItemStack fallback = ItemStack.EMPTY;
    private static boolean isAxe(ItemStack s) { return com.handsonextras.station.ChopStation.isAxeItem(s); }

    private static float[] restSpot(float W, float H) { return new float[]{W * 0.12F, H * 0.70F}; }

    /** (HandCursor onPress) the axe: pick up / put back. True = the click's used. */
    static boolean click(StationView s, double x, double y) {
        if (!isChop(s)) return false;
        if (stuck && !stuckHeld) {                                       // an axe left in the log: take hold of its handle
            float[] sp = stuckPose(HandCursor.guiH);
            if (sp != null && Math.hypot(x - sp[0], y - sp[1]) < HandCursor.guiH * 0.16F) {
                stuckHeld = true; holding = true; armed = false; stuckPull = 0.0F;
                sfx(s, "item.armor.equip_iron", 0.6F, 1.0F);
                return true;
            }
            return false;
        }
        if (stuck) return true;                                          // (pulling the axe out)
        float W = HandCursor.guiW, H = HandCursor.guiH;
        float[] r = restSpot(W, H);
        boolean onRest = Math.hypot(x - r[0], y - r[1]) < H * 0.18F;
        if (onRest && !holding && axe.isEmpty()) { sfx(s, "block.wood.hit", 0.5F, 1.5F); noAxeT = 0.0F; return true; }
        if (onRest) {
            holding = !holding; armed = false;
            sfx(s, holding ? "item.armor.equip_iron" : "block.wood.place", 0.6F, holding ? 1.1F : 1.3F);
            return true;
        }
        if (holding) {                                                   // axe in hand, reaching for a plank or the bag: the axe goes back
            boolean onThing = false;
            for (String id : new String[]{"plank_0", "plank_1", "plank_2", "plank_3"})
                onThing |= s.node(id).map(n -> n.isHovered()).orElse(false);
            onThing |= HandCursor.overBag2D(x, y);
            if (onThing) { holding = false; armed = false; sfx(s, "block.wood.place", 0.5F, 1.3F); return false; }
        }
        if (!holding && carryingLog() && planksOn(s) && s.node("mouth").map(n -> n.isHovered()).orElse(false)) {                // planks still on the block: put them away first
            sfx(s, "block.wood.hit", 0.6F, 1.4F); noT = 0.0F;
            return true;
        }
        if (!holding && lastStanding != 0) {                             // a standing half: click it to lay it down flat
            // anywhere on it, bottom to top (its whole height, the top face too): not just round its middle
            // the halves' own shapes first (exactly where they are, leaning apart); then near them on screen
            int pick = -1;
            boolean hA = (lastStanding & 2) != 0 && s.node("half_a").map(n -> n.isVisible() && n.isHovered()).orElse(false);
            boolean hB = (lastStanding & 1) != 0 && s.node("half_b").map(n -> n.isVisible() && n.isHovered()).orElse(false);
            if (hA) pick = 1; else if (hB) pick = 0;
            if (pick < 0) {
                double best = H * 0.13F;
                double da = segDist(x, y, lastAb, lastAt), db = segDist(x, y, lastBb, lastBt);
                if ((lastStanding & 2) != 0 && da < best) { best = da; pick = 1; }
                if ((lastStanding & 1) != 0 && db < best) pick = 0;
            }
            if (pick >= 0) {
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                t.putInt("half", pick);
                s.sendAction(com.handsonextras.station.ChopStation.LAY, t);
                sfx(s, "block.wood.place", 0.9F, 0.85F); sfx(s, "block.wood.fall", 0.6F, 0.9F);
                return true;
            }
        }
        if (!holding) {                                                  // the whole log: click it to pick it back up (its own slot is shrunk out of sight, so it can't be clicked itself)
            ItemStack log = logOn(s);
            boolean whole = !log.isEmpty() && com.handsonextras.station.ChopStation.halvesOf(log) == 0;
            boolean over = s.node("half_a").map(n -> n.isVisible() && n.isHovered()).orElse(false) || s.node("half_b").map(n -> n.isVisible() && n.isHovered()).orElse(false);
            boolean free = false;
            try { free = Minecraft.getInstance().player.containerMenu.getCarried().isEmpty(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            if (whole && over && free && takeLog(s)) return true;
        }
        return holding;                                                  // (axe in hand: swinging, not grabbing)
    }
    /** Picks the log up off the block (as clicking its slot would). */
    private static boolean takeLog(StationView s) {
        try {
            Class<?> clickC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Click");
            Class<?> stC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target$Station");
            Class<?> targetC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target");
            Class<?> kindC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$ClickKind");
            Class<?> actionC = Class.forName("com.pockyl.diegesis.impl.action.StationAction");
            Object pickup = null;
            for (Object k : kindC.getEnumConstants()) if (((Enum<?>) k).name().equals("PICKUP")) pickup = k;
            Object target = stC.getConstructor(SlotRef.class).newInstance(SlotRef.of("wood", 0));
            Object click = clickC.getConstructor(targetC, int.class, kindC).newInstance(target, 0, pickup);
            s.getClass().getMethod("perform", actionC).invoke(s, click);
            sfx(s, "block.wood.hit", 0.4F, 1.2F);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.warn("[HOD-CHOP] couldn't pick the log up: " + t); return false; }
    }

    /** (HandCursor, before your arm) the waiting axe, the axe in your fist, the split; and the swing. */
    static void draw(GuiGraphics g, Minecraft mc, StationView s, float hx, float hy) {
        st = s;
        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016F : Math.min(0.1F, (now - lastNs) / 1.0e9F);
        lastNs = now;
        float W = g.guiWidth(), H = g.guiHeight();
        axe = yourAxe(mc);
        try { ChopHide.at = s.pos(); ChopHide.seenAt = System.nanoTime(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        ItemStack log = logOn(s);

        // where the log's top is on the screen (the swing has to come down onto it)
        float[] base = HandCursor.screenOfSceneKey(s, "chopBase", 8.0F, 16.0F, 8.0F);
        float[] top = HandCursor.screenOfSceneKey(s, "chopTop", 8.0F, 32.0F, 8.0F);
        float[] ca = HandCursor.screenOfSceneKey(s, "chopHalfA", 5.5F, 24.0F, 8.0F), cb = HandCursor.screenOfSceneKey(s, "chopHalfB", 10.5F, 24.0F, 8.0F);
        float[] fa = HandCursor.screenOfSceneKey(s, "chopFlatA", 8.0F, 21.0F, 13.0F), fb = HandCursor.screenOfSceneKey(s, "chopFlatB", 8.0F, 21.0F, 3.0F);
        int halves = com.handsonextras.station.ChopStation.halvesOf(log);
        int flat = halves == 0 ? 0 : com.handsonextras.station.ChopStation.flatOf(log) & halves;
        int standing = halves & ~flat;
        lastCa = ca; lastCb = cb; lastStanding = standing;
        // (split, the halves stand apart: 2.4 out each way, leaning out a little more at the top)
        lastAb = HandCursor.screenOfSceneKey(s, "chopHalfAb2", 3.1F, 16.5F, 8.0F); lastAt = HandCursor.screenOfSceneKey(s, "chopHalfAt2", 1.4F, 32.5F, 8.0F);
        lastBb = HandCursor.screenOfSceneKey(s, "chopHalfBb2", 12.9F, 16.5F, 8.0F); lastBt = HandCursor.screenOfSceneKey(s, "chopHalfBt2", 14.6F, 32.5F, 8.0F);
        showLog(s, log, halves, flat, ca, cb, fa, fb, H);
        crackLog(s, log, halves);
        splitAnim(s);
        planksClickable(s);

        // what the swing comes down on: the whole log, or (split) the flat half you're aiming at
        float[] target = null;
        int which = 0;
        if (!log.isEmpty()) {
            if (halves == 0) target = top;
            else if (flat != 0) {
                if (!armed || aim < 0 || (flat & (aim == 1 ? 2 : 1)) == 0) {   // aim (while not lifted): the flat half nearer your hands
                    boolean a = (flat & 2) != 0, b = (flat & 1) != 0;
                    if (a && b && fa != null && fb != null) aim = Math.abs(hy - fa[1]) < Math.abs(hy - fb[1]) ? 1 : 0;
                    else aim = a ? 1 : 0;
                }
                which = aim;
                target = which == 1 ? fa : fb;
            }
        }
        float[] line = target != null ? target : top;
        if (stuck) { float[] cur = stuckWhere == 0 ? top : stuckWhere == 1 ? fa : fb; if (cur != null) stuckTarget = cur; }

        // an axe stuck in the log (kept by the station): it's the one you see, stuck there, when you come back
        int lw = lodgedWhere(s);
        boolean handing = System.nanoTime() - unlodgeAt < 1_500_000_000L;
        if (lw >= 0 && !handing) {
            axe = lastLodged;
            boolean up = false;
            try { up = s.isFocused(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            if (!stuck && !log.isEmpty() && up) {
                float[] at = lw == 0 ? top : lw == 1 ? fa : fb;
                if (at != null) {
                    stick(s, log, at, H, lw == 1 ? 1 : 0, hx, hy, false);
                    stuckHeld = false; holding = false;
                }
            }
        } else if (axe.isEmpty() && handing && !lastLodged.isEmpty()) axe = lastLodged;   // (pulled out: on its way back to you)
        // R (Hands On Extras keys): leave the axe stuck in the log; with your hands on a stuck one, let go of it
        boolean lk = Keys.down(Keys.LODGE);
        if (lk && !lodgeKeyWas) {
            if (stuck && stuckHeld) { stuckHeld = false; holding = false; sfx(s, "block.wood.place", 0.5F, 1.2F); }
            else if (!stuck && holding && target != null && !log.isEmpty() && splitT >= SPLIT_T) {
                stick(s, log, target, H, which, hx, hy, true);
                stuckHeld = false; holding = false; armed = false;
            }
        }
        lodgeKeyWas = lk;

        // the swing: up high (armed), then down fast onto it
        if (stuck) { lastHy = Float.NaN; swingV = 0.0F; armed = false; if (stuckHeld) pull(s, log, H, hx, hy, dt); }
        else if (holding && line != null) {
            if (!Float.isNaN(lastHy)) {
                float v = (hy - lastHy) / Math.max(0.001F, dt);
                swingV += (v - swingV) * Math.min(1.0F, dt * 30.0F);
            }
            lastHy = hy;
            if (hy < line[1] - H * 0.16F) armed = true;
            if (armed && hy > line[1] - H * 0.02F && swingV > H * 1.1F) {
                armed = false;
                if (Math.abs(hx - line[0]) > H * 0.18F) { sfx(s, "entity.player.attack.sweep", 0.4F, 1.4F); }   // nowhere near the log: it swings past
                else if (target != null && splitT >= SPLIT_T && swingsSinceStuck >= 3 && R.nextInt(6) == 0) { stick(s, log, target, H, which, hx, hy, true); stuckHeld = true; }
                else if (target != null && splitT >= SPLIT_T) { swingsSinceStuck++; split(s, log, target, H, which); }
                else { thudT = 0.0F; sfx(s, "block.wood.hit", 0.9F, 0.7F); sfx(s, "entity.player.attack.knockback", 0.5F, 0.8F); }
            }
        } else { lastHy = Float.NaN; swingV = 0.0F; pitchS = Float.NaN; }
        splitT += dt; thudT += dt; yankT += dt;

        // the waiting axe at the side
        float[] r = restSpot(W, H);
        double mxy = Math.hypot(HandCursor.mouseGX - r[0], HandCursor.mouseGY - r[1]);
        hoverGlow += ((mxy < H * 0.18F ? 1.0F : 0.0F) - hoverGlow) * Math.min(1.0F, dt * 10.0F);
        PoseStack ps = g.pose();
        float armW = Math.max(36.0F, H * 0.17F);
        ps.pushPose(); ps.translate(0.0F, 0.0F, 110.0F);               // the axe's spot: its ring always there (held or not)
        ring(g, r[0], r[1], H * 0.16F, holding ? 0.4F : 0.75F + 0.25F * hoverGlow);
        ps.popPose();
        if (!holding && !stuck) {                                        // waiting at the side, leaning, in 3D
            float bob = (float) Math.sin(now / 1.0e9 * 1.6) * H * 0.006F;
            Axe3D.draw(g, axe, r[0], r[1] + bob + H * 0.12F, H * 0.56F / 22.0F, 15.0F * Axe3D.side(), 8.0F, -12.0F, 120.0F);
        } else {
            // both hands on the handle: your right hand up the handle (where your mouse is), your left at its end.
            // Lift your hands and the axe comes up and back over you; bring them down and it swings forward onto the log.
            float[] sp = stuck ? stuckPose(H) : null;
            if (stuck) {                                                 // the axe itself is in the scene, in the log (ChopWorld): here your left hand on its handle
                if (sp != null && stuckHeld) try { HandCursor.leftArm(g, mc, sp[2] - armW * 0.10F, sp[3], 0.0F, 1.0F); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            } else if (holding) {
            float raise = top == null ? 0.0F : Math.max(0.0F, Math.min(1.0F, (top[1] - hy) / (H * 0.30F)));
            float pitch = 55.0F - 105.0F * raise;                        // + the head goes away (down onto the block), - up and back over you
            if (swingV > 0.0F) pitch += Math.min(45.0F, swingV / H * 20.0F);   // whipping forward as you come down
            if (splitT < 0.3F) pitch += 40.0F * (1.0F - splitT / 0.3F);        // driven into the log
            if (thudT < 0.25F) pitch -= 18.0F * (float) Math.sin(thudT / 0.25F * Math.PI);
            pitch = Math.max(-55.0F, Math.min(105.0F, pitch));
            if (yankT < 0.35F) pitch -= 30.0F * (float) Math.sin(yankT / 0.35F * Math.PI);   // wrenched free: it jumps up
            if (Float.isNaN(pitchS)) pitchS = pitch;
            pitchS += (pitch - pitchS) * Math.min(1.0F, dt * (splitT < 0.3F ? 30.0F : 12.0F)); pitch = pitchS;   // smoothed: no wobbling about
            float S = armW * 4.4F / 22.0F;                               // (a big axe: over three arm-widths long)
            float yaw = 82.0F * Axe3D.side();                            // straight: its blade facing away from you, onto the log
            float[] low = Axe3D.point(hx, hy, S, yaw, pitch, 0.0F, 0.0F, Axe3D.leftGrip(), 0.0F);   // your left hand's spot on the handle
            Axe3D.draw(g, axe, hx, hy, S, yaw, pitch, 0.0F, 150.0F);
            try { HandCursor.leftArm(g, mc, low[0] - armW * 0.10F, low[1], 0.0F, 1.0F); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
        }

        // the chips flying
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 330.0F);
        for (java.util.Iterator<float[]> it = chips.iterator(); it.hasNext(); ) {
            float[] c = it.next();
            c[4] += dt;
            if (c[4] >= c[5]) { it.remove(); continue; }
            c[3] += 620.0F * dt; c[0] += c[2] * dt; c[1] += c[3] * dt; c[2] *= 0.97F;
            float a = 1.0F - Math.max(0.0F, (c[4] - c[5] * 0.6F) / (c[5] * 0.4F));
            int col = (Math.round(a * 255.0F) << 24) | (Float.floatToRawIntBits(c[7]) & 0xFFFFFF);
            int x = Math.round(c[0]), y = Math.round(c[1]), w = Math.max(1, Math.round(c[6]));
            g.fill(x, y, x + w, y + w, col);
        }
        ps.popPose();

        // a little hint
        noT += dt; noAxeT += dt;
        if (axe.isEmpty()) { if (holding) { holding = false; armed = false; } stuck = false; }
        if (stuck) { hint(g, mc, W, H, stuckHeld ? Tr.t("chop.stuck_hold", Keys.name(Keys.LODGE)) : Tr.t("chop.stuck")); return; }
        if (axe.isEmpty() && (noAxeT < 2.0F || !log.isEmpty())) { hint(g, mc, W, H, Tr.t("chop.need_axe")); return; }
        if (log.isEmpty() && planksOn(s)) { if (!holding && (carryingLog() || noT < 1.5F)) hint(g, mc, W, H, Tr.t("chop.planks_away")); }
        else if (log.isEmpty()) { if (!holding) hint(g, mc, W, H, Tr.t("chop.put_log")); }
        else if (halves != 0 && flat == 0) hint(g, mc, W, H, holding ? Tr.t("chop.lay_flat_drop") : Tr.t("chop.lay_flat"));
        else if (!holding) hint(g, mc, W, H, standing != 0 ? Tr.t("chop.lay_other") : Tr.t("chop.grab"));
        else if (splitT >= SPLIT_T) hint(g, mc, W, H, armed ? Tr.t("chop.swing") : Tr.t(halves != 0 ? "chop.lift_half" : "chop.lift", Keys.name(Keys.LODGE)));
    }

    /** (HandCursor) the axe's stuck: your hand's held on its handle (how far to move it from the mouse, {x, y}). */
    static float[] pin(float hx, float hy, float H) {
        float[] sp = stuck && stuckHeld ? stuckPose(H) : null;
        if (sp == null) return new float[]{0.0F, 0.0F};
        return new float[]{sp[0] - hx, sp[1] - hy};
    }
    private static boolean stuckPulling;
    private static float[] stuckRot;                                     // the pose it's stuck in: {yaw, pitch, roll}

    /**
     * Stuck: where the axe is: {grip x, grip y, size, yaw, pitch, roll, buried past (local x)}, or null. The blade's
     * edge goes down into the log: the line where it goes in sits right on the spot you hit, and everything past that
     * line is in the wood (not drawn). Pulling works it up, showing more of the blade, rocking as it goes.
     */
    private static float[] stuckSpan; private static Object stuckSpanAxe;
    private static float[] stuckHand;                                    // (which way on screen the handle comes out of the cut)
    private static boolean stuckFlat;
    private static int stuckWhere;
    /** Stuck with your hands on it (pulling) vs. left there in the log (an axe someone left: click its handle to take hold). */
    private static boolean stuckHeld;
    private static long unlodgeAt;                                       // (pulled out: the server hands it back in a moment)
    private static ItemStack lastLodged = ItemStack.EMPTY;
    private static boolean lodgeKeyWas;
    /** The axe stuck in this block's log (the station keeps it, so it stays when you walk off): where (0 whole, 1 / 2 a laid half), or -1. */
    static int sceneQuad(Object st) {
        try {
            java.lang.reflect.Method m = st.getClass().getMethod("toWorld", float.class, float.class, float.class);
            Object o = m.invoke(st, 0.0F, 0.0F, 0.0F), z = m.invoke(st, 0.0F, 0.0F, 1.0F);
            double[] a = vec(o), b = vec(z);
            double ang = Math.atan2(b[0] - a[0], b[2] - a[2]);
            return ((int) Math.round(ang / (Math.PI / 2)) % 4 + 4) % 4;
        } catch (Throwable t) { return 0; }
    }
    private static java.lang.reflect.Field fx, fy, fz;
    private static double[] vec(Object v) throws Exception {
        if (fx == null) {
            Class<?> c = v.getClass();
            for (String[] n : new String[][]{{"x", "y", "z"}, {"f_82479_", "f_82480_", "f_82481_"}}) {
                try { fx = c.getField(n[0]); fy = c.getField(n[1]); fz = c.getField(n[2]); break; } catch (NoSuchFieldException ignored) { }
            }
        }
        return new double[]{fx.getDouble(v), fy.getDouble(v), fz.getDouble(v)};
    }
    /** The cut in a whole log runs across this close-up (scene x) instead of along it (scene z). */
    static boolean crossCut(Object st, int dir) { return ((dir - sceneQuad(st)) & 1) != 0; }
    /** This close-up's way round in the world (degrees: where its +z points). */
    static float sceneYaw(Object st) {
        try {
            java.lang.reflect.Method m = st.getClass().getMethod("toWorld", float.class, float.class, float.class);
            double[] a = vec(m.invoke(st, 0.0F, 0.0F, 0.0F)), b = vec(m.invoke(st, 0.0F, 0.0F, 1.0F));
            return (float) Math.toDegrees(Math.atan2(b[0] - a[0], b[2] - a[2]));
        } catch (Throwable t) { return 0.0F; }
    }
    /** How far a whole log's cut is turned in this close-up (degrees round y), so it runs the way it does in the world. */
    static float cutTurn(Object st, ItemStack log, int dir) {
        int cy = com.handsonextras.station.ChopStation.cutYawOf(log);
        float w = cy == Integer.MIN_VALUE ? dir * 90.0F : cy;
        float t = w - sceneYaw(st);
        t = ((t % 360.0F) + 360.0F) % 360.0F;
        return (Math.round(t / 90.0F) % 4) * 90.0F;                           // (locked to the four sides: as it went in, turned with you)
    }
    private static int lodgedDir;                                       // which way its cut runs, out in the world (0..3)
    private static int lodgedWhere(StationView s) {
        try {
            StationState state = (StationState) s.state();
            for (int i = 0; i < 12; i++) {
                ItemStack a = state.getItem(SlotRef.of(com.handsonextras.station.ChopStation.AXE, i));
                if (a != null && !a.isEmpty()) { lastLodged = a.copy(); lodgedDir = i & 3; return i / 4; }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        return -1;
    }
    private static float[] stuckPose(float H) {
        float[] w = stuck ? worldAxeNow() : null;
        if (w == null || st == null || axe.isEmpty()) return null;
        float[] r = Axe3D.scenePoint(axe, w[0], w[1], w[2], w[3], 0.8F, 40.0F, w[5], 0.0F, 0.0F, 0.0F);
        float[] l = Axe3D.scenePoint(axe, w[0], w[1], w[2], w[3], 0.8F, 40.0F, w[5], 0.0F, Axe3D.leftGrip(), 0.0F);
        if (r == null || l == null) return null;
        turnAbout(r, w[4]); turnAbout(l, w[4]);
        float[] rs = HandCursor.screenOfSceneKey(st, "axGripR", r[0], r[1], r[2]), ls = HandCursor.screenOfSceneKey(st, "axGripL", l[0], l[1], l[2]);
        if (rs == null || ls == null) return null;
        return new float[]{rs[0], rs[1], ls[0], ls[1]};
    }
    private static void turnAbout(float[] p, float deg) {               // turned round the log's middle (as its cut is)
        if (deg == 0.0F) return;
        double t = Math.toRadians(deg);
        float dx = p[0] - 8.0F, dz = p[2] - 8.0F;
        p[0] = 8.0F + (float) (dx * Math.cos(t) + dz * Math.sin(t));
        p[2] = 8.0F + (float) (-dx * Math.sin(t) + dz * Math.cos(t));
    }
    /** The stuck axe, as it sits in the scene: {x, y, z (the cut's middle, on top), how deep, turned (deg), rocking (deg)}. */
    /** A stuck axe leans over to one side in its cut (so you see it side on, not edge on). */
    public static final float LEAN = 0.0F;
    private static float[] worldAxeNow() {
        int w = stuckWhere;
        float pull = Math.min(1.0F, stuckPull);
        float deep = (w == 0 ? 3.0F : 1.5F) - (w == 0 ? 2.2F : 1.0F) * pull;
        float rock = LEAN + (stuckPulling ? (float) Math.sin(stuckT * 26.0F) * 6.0F * Math.min(1.0F, 0.3F + pull) : 0.0F);
        return new float[]{8.0F, w == 0 ? 32.0F : 21.0F, w == 0 ? 8.0F : (w == 1 ? 13.0F : 3.0F), deep, w == 0 ? turnDeg : 0.0F, rock};
    }
    /** (ChopWorld) the stuck axe at the block you're at, to draw in the scene; or null. */
    public static float[] worldAxe() { return stuck ? worldAxeNow() : null; }
    public static ItemStack stuckAxe() { return axe; }

    /** The cut in the wood the blade's in: a dark slit, a pale fresh edge beside it. */
    private static void slit(GuiGraphics g, float[] a, float[] b, float S) { slit(g, a, b, S, false); }
    /** front = only the near half of the gap and the near lip (drawn over the axe: the blade goes down into it). */
    private static void slit(GuiGraphics g, float[] a, float[] b, float S, boolean front) {
        // a cut in the log's top where the blade goes in, drawn over the axe: past both ends of the blade, a dark gap
        // with a light split-wood lip on each side (so the blade reads as going into it, not sitting in front of it)
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 20.0F);
        g.flush();                                              // the axe down first
        depthTest(false);                                       // (the axe's 3D head reaches nearer than any depth we'd give it)
        try {
        float dx = b[0] - a[0], dy = b[1] - a[1], len = (float) Math.hypot(dx, dy);
        if (len < 0.5F) { dx = 1.0F; dy = 0.0F; len = 1.0F; }
        float ux = dx / len, uy = dy / len;
        float ext = Math.max(1.0F, S * 0.6F);                       // past the blade's corners
        float ax = a[0] - ux * ext, ay = a[1] - uy * ext, bx = b[0] + ux * ext, by = b[1] + uy * ext;
        float full = len + 2.0F * ext;
        int n = Math.max(2, Math.round(full));
        int gap = Math.max(1, Math.round(S * 0.4F));                // the dark gap's thickness
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            float edge = ext <= 0.0F ? 1.0F : Math.min(t, 1.0F - t) * full / ext;          // (tapering at the two ends)
            int th = Math.max(1, Math.round(gap * Math.min(1.0F, 0.35F + edge)));
            int x = Math.round(ax + (bx - ax) * t), y = Math.round(ay + (by - ay) * t);
            if (!front) g.fill(x - 1, y - th / 2 - 1, x + 1, y - th / 2, 0x80C9A26A);          // the lip above
            g.fill(x - 1, front ? y : y - th / 2, x + 1, y - th / 2 + th, 0xF01A0E05);        // the gap
            g.fill(x - 1, y - th / 2 + th, x + 1, y - th / 2 + th + 1, 0x80D8B47A);   // the lip below
        }
        g.flush();
        } finally { depthTest(true); }
        ps.popPose();
    }

    /**
     * The cut the stuck axe made, in the log's own model: a short, dark cut down into its top (a whole log: where its
     * halves meet, front to back; a laid half: straight across it). It stays after you wrench the axe out, a mark on
     * the log, until the log's split (or taken off).
     */
    private static int markKind = -1, markHalves;
    private static Object markItem;
    private static void crackLog(StationView s, ItemStack log, int halves) {
        try {
            if (stuck && !log.isEmpty()) { markKind = halves == 0 ? 0 : stuckWhich == 1 ? 1 : 2; markHalves = halves; markItem = log.getItem(); }
            boolean still = !log.isEmpty() && log.getItem() == markItem && halves == markHalves;
            if (!still) markKind = -1;
            int want = markKind;
            int cut = com.handsonextras.station.ChopStation.cutOf(log);      // the cut kept on the log itself (it stays when you leave)
            if (cut >= 0) {
                int cw = com.handsonextras.station.ChopStation.whereOf(cut);
                if (cw == 0 ? halves == 0 : (halves & (cw == 1 ? 2 : 1)) != 0) { want = cw; turnDeg = cw == 0 ? cutTurn(s, log, com.handsonextras.station.ChopStation.dirOf(cut)) : 0.0F; }
            }
            com.pockyl.diegesis.api.client.NodeView a = s.node("half_a").orElse(null), b = s.node("half_b").orElse(null);
            com.pockyl.diegesis.api.client.NodeView la = s.node("flat_a").orElse(null), lb = s.node("flat_b").orElse(null);
            if (a == null || b == null || la == null || lb == null) return;
            if (want == crackOn && crackModel.equals(shownModel) && Math.abs(turnDeg - crackTurn) < 0.5F) return;
            crackTurn = turnDeg;
            String m = shownModel.isEmpty() ? modelOf(log.isEmpty() ? stuckLog : log) : shownModel;
            String was = crackModel.isEmpty() ? m : crackModel;
            if (crackOn == 0) { piece(a, was + "_a", (log.isEmpty() ? stuckLog : log)); piece(b, was + "_b", (log.isEmpty() ? stuckLog : log)); }
            if (crackOn == 1 || crackOn == 2) piece((crackOn == 1 ? la : lb), was + "_flat", (log.isEmpty() ? stuckLog : log));
            if (want == 0) { piece(a, m + "_a_crack", (log.isEmpty() ? stuckLog : log)); piece(b, m + "_b_crack", (log.isEmpty() ? stuckLog : log)); }
            float turn = want == 0 ? turnDeg : 0.0F;
            if (halves == 0) { a.rotateTo(0.0F, turn, 0.0F, 0.0F); b.rotateTo(0.0F, turn, 0.0F, 0.0F); }
            if (want == 1 || want == 2) piece((want == 1 ? la : lb), m + "_flat_crack", (log.isEmpty() ? stuckLog : log));
            crackOn = want; crackModel = m;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static String crackModel = "";
    private static float crackTurn;
    private static com.pockyl.diegesis.api.scene.Visual model(String name) {
        return com.pockyl.diegesis.api.scene.Visual.ofModel(com.handsonextras.HO.rl("handson_delight", "diegesis/chop/" + name));
    }

    /**
     * The split, as it really goes: the halves burst apart off the wedge of the blade (a little hop), tip outward,
     * gathering speed as they fall, knock back off the block and settle leaning apart.
     */
    private static long splitAnimAt;
    private static void splitAnim(StationView s) {
        if (splitAnimAt == 0L) return;
        float t = (System.nanoTime() - splitAnimAt) / 1.0e9F;
        com.pockyl.diegesis.api.client.NodeView a = s.node("half_a").orElse(null), b = s.node("half_b").orElse(null);
        if (a == null || b == null) { splitAnimAt = 0L; return; }
        if (t >= 0.6F) { splitAnimAt = 0L; t = 0.6F; }
        float out = 2.4F * (1.0F - (float) Math.pow(1.0F - Math.min(1.0F, t / 0.16F), 3));   // flung apart, fast then easing
        float hop = t < 0.2F ? 0.9F * (float) Math.sin(Math.PI * t / 0.2F) : 0.0F;               // jumping off the block a little
        float ang;
        if (t < 0.28F) { float k = t / 0.28F; ang = 11.0F * k * k; }                             // tipping over, faster and faster
        else if (t < 0.4F) ang = 11.0F - 5.5F * ((t - 0.28F) / 0.12F);                           // knocked back off the block
        else if (t < 0.52F) ang = 5.5F + 2.0F * ((t - 0.4F) / 0.12F);
        else ang = 7.5F - 0.5F * Math.min(1.0F, (t - 0.52F) / 0.08F);                            // settling
        a.moveTo(-out, hop, 0.0F, 0.0F); a.rotateTo(0.0F, 0.0F, ang, 0.0F);
        b.moveTo(out, hop * 0.85F, 0.0F, 0.0F); b.rotateTo(0.0F, 0.0F, -ang * 0.95F, 0.0F);
    }

    private static java.lang.reflect.Method mDepthOff, mDepthOn;
    /** RenderSystem.disableDepthTest / enableDepthTest (looked up once, by either name). */
    private static void depthTest(boolean on) {
        try {
            if (mDepthOff == null) {
                Class<?> rs = Class.forName("com.mojang.blaze3d.systems.RenderSystem");
                for (String n : new String[]{"disableDepthTest", "m_69465_"}) try { mDepthOff = rs.getMethod(n); break; } catch (NoSuchMethodException ignored) { }
                for (String n : new String[]{"enableDepthTest", "m_69482_"}) try { mDepthOn = rs.getMethod(n); break; } catch (NoSuchMethodException ignored) { }
            }
            java.lang.reflect.Method m = on ? mDepthOn : mDepthOff;
            if (m != null) m.invoke(null);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** A bad swing: the axe bites and sticks. */
    private static float turnDeg;                                        // (how far the stuck axe's cut is turned in the close-up, degrees)
    private static void stick(StationView s, ItemStack log, float[] target, float H, int which, float hx, float hy, boolean fresh) {
        boolean wholeLog = com.handsonextras.station.ChopStation.halvesOf(log) == 0;
        turnDeg = fresh ? 0.0F : cutTurn(s, log, lodgedDir);           // (the way you swung it: the cut running away from you, the handle back toward you)
        stuck = true; stuckPull = 0.0F; stuckT = 0.0F; creakT = 0.0F; stuckPulling = false;
        stuckRot = null; stuckGrip = new float[]{hx, hy}; stuckTarget = target; stuckWhich = which; stuckLog = log; swingsSinceStuck = 0;
        stuckWhere = com.handsonextras.station.ChopStation.halvesOf(log) == 0 ? 0 : which == 1 ? 1 : 2;
        stuckDir = null;                                                 // the crack runs: whole log, front to back across its top; a laid half, along its length
        try {
            float[] p0, p1;
            if (com.handsonextras.station.ChopStation.halvesOf(log) == 0 && turnDeg != 0.0F) {
                float sx = 5.0F * (float) Math.sin(Math.toRadians(turnDeg)), sz = 5.0F * (float) Math.cos(Math.toRadians(turnDeg));
                p0 = HandCursor.screenOfSceneKey(s, "chopCrkT0", 8.0F - sx, 32.0F, 8.0F - sz); p1 = HandCursor.screenOfSceneKey(s, "chopCrkT1", 8.0F + sx, 32.0F, 8.0F + sz);
            } else if (com.handsonextras.station.ChopStation.halvesOf(log) == 0) {
                p0 = HandCursor.screenOfSceneKey(s, "chopCrk0", 8.0F, 32.0F, 3.0F); p1 = HandCursor.screenOfSceneKey(s, "chopCrk1", 8.0F, 32.0F, 13.0F);
            } else {
                float z = which == 1 ? 13.0F : 3.0F;
                p0 = HandCursor.screenOfSceneKey(s, "chopCrk2" + which, 8.0F, 21.0F, z - 3.5F); p1 = HandCursor.screenOfSceneKey(s, "chopCrk3" + which, 8.0F, 21.0F, z + 3.5F);
            }
            if (p0 != null && p1 != null) {
                float dx = p1[0] - p0[0], dy = p1[1] - p0[1], l = (float) Math.hypot(dx, dy);
                if (l > 0.5F) stuckDir = new float[]{dx / l, dy / l};
            }
            stuckHand = null;                                            // (toward you when it went in: turned as the log's turned since)
            boolean whole = com.handsonextras.station.ChopStation.halvesOf(log) == 0;
            float hs = whole ? (float) -Math.sin(Math.toRadians(turnDeg)) : 0.0F, hc = whole ? (float) -Math.cos(Math.toRadians(turnDeg)) : -1.0F;
            float cx0 = 8.0F, cy0 = whole ? 32.0F : 21.0F, cz0 = whole ? 8.0F : (which == 1 ? 13.0F : 3.0F);
            float[] h0 = HandCursor.screenOfSceneKey(s, "chopHnd0", cx0, cy0, cz0), h1 = HandCursor.screenOfSceneKey(s, "chopHnd1", cx0 + 5.0F * hs, cy0, cz0 + 5.0F * hc);
            if (h0 != null && h1 != null) {
                float dx = h1[0] - h0[0], dy = h1[1] - h0[1], l = (float) Math.hypot(dx, dy);
                if (l > 0.5F) stuckHand = new float[]{dx / l, dy / l};
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        stuckFlat = com.handsonextras.station.ChopStation.halvesOf(log) != 0;
        if (!fresh) return;                                              // (one already there: no swing, no sound)
        try {                                                            // the station keeps it: it's out of your hands, stuck there
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putInt("where", stuckFlat ? (which == 1 ? 1 : 2) : 0);
            t.putInt("dir", sceneQuad(s));
            t.putInt("yaw", (Math.round(sceneYaw(s) / 90.0F) % 4 + 4) % 4 * 90);
            s.sendAction(com.handsonextras.station.ChopStation.LODGE, t);
        } catch (Throwable e) { com.handsonextras.HO.oops(e); }
        thudT = 99.0F;
        sfx(s, "block.wood.hit", 1.0F, 0.55F); sfx(s, "item.axe.strip", 0.6F, 0.6F); sfx(s, "entity.player.attack.strong", 0.5F, 0.7F);
        int[] cols = {0x8B6A3E, 0x6E5230, 0xB08A55};
        for (int k = 0; k < 10; k++) {
            double a = -Math.PI * R.nextDouble();
            float sp = 40.0F + R.nextFloat() * 120.0F;
            chips.add(new float[]{target[0], target[1], (float) Math.cos(a) * sp, (float) Math.sin(a) * sp - 40.0F,
                    0.0F, 0.35F + R.nextFloat() * 0.3F, 1.0F + R.nextFloat() * 1.5F, Float.intBitsToFloat(cols[R.nextInt(cols.length)]), landing(H)});
        }
        com.handsonextras.HO.debug("[HOD-CHOP] the axe stuck");
    }

    /** Wrenching it out: hold the mouse and pull up (and keep at it); let go and it settles back a little. */
    private static void pull(StationView s, ItemStack log, float H, float hx, float hy, float dt) {
        if (stuckGrip == null) { stuck = false; return; }
        stuckT += dt; creakT += dt;
        boolean down = false;
        try { down = GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), 0) == 1; } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        float[] sp = stuckPose(H);
        if (sp != null) { stuckGrip[0] = sp[0]; stuckGrip[1] = sp[1]; }
        float up = stuckGrip[1] - HandCursor.mouseGY;                     // how far above the handle you're pulling
        boolean handsFull = false;                                        // (a log or anything else on your cursor: your hand's full, the axe can't be grabbed)
        try { handsFull = Minecraft.getInstance().player != null && !Minecraft.getInstance().player.containerMenu.getCarried().isEmpty(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        stuckPulling = down && !handsFull && up > H * 0.04F;
        if (stuckPulling) {
            stuckPull += dt * (0.45F + 0.65F * Math.min(1.0F, up / (H * 0.25F)));
            if (creakT > 0.2F) { creakT = 0.0F; sfx(s, "block.wood.hit", 0.35F, 0.55F + 0.6F * stuckPull); if (R.nextInt(3) == 0) sfx(s, "block.ladder.step", 0.5F, 0.7F + 0.5F * stuckPull); }
        } else stuckPull = Math.max(0.0F, stuckPull - dt * 0.3F);
        if (stuckPull < 1.0F) return;
        stuck = false; yankT = 0.0F; armed = false; lastHy = Float.NaN;    // free!
        sfx(s, "entity.player.attack.knockback", 0.6F, 1.2F);
        com.handsonextras.HO.debug("[HOD-CHOP] wrenched the axe out");
        sfx(s, "block.wood.break", 0.5F, 1.3F);                          // (the log stays whole: the cut it made stays in it)
        try { s.sendAction(com.handsonextras.station.ChopStation.UNLODGE, new net.minecraft.nbt.CompoundTag()); } catch (Throwable e) { com.handsonextras.HO.oops(e); }
        unlodgeAt = System.nanoTime(); stuckHeld = false;                // (back in your hands)
        stuckGrip = null;
    }

    /** (chips don't stay about) */
    private static float landing(float H) { return Float.NaN; }

    /** (HandCursor) how far your hand jolts on a hit (screen px, + down). */
    static float armDY(float H) {
        if (yankT < 0.3F) return -H * 0.05F * (float) Math.sin(yankT / 0.3F * Math.PI);   // wrenched free: your hands fly up
        if (splitT < 0.25F) return H * 0.03F * (float) Math.sin(splitT / 0.25F * Math.PI);
        if (thudT < 0.2F) return -H * 0.025F * (float) Math.sin(thudT / 0.2F * Math.PI);
        return 0.0F;
    }

    private static void split(StationView s, ItemStack log, float[] top, float H, int which) {
        splitT = 0.0F;
        sfx(s, "item.axe.strip", 1.0F, 0.8F);
        sfx(s, "block.wood.break", 1.0F, 0.7F);
        sfx(s, "entity.player.attack.crit", 0.6F, 0.9F);
        int[] cols = {0x8B6A3E, 0x6E5230, 0xB08A55, 0xC9A56E, 0x5A4126};
        for (int k = 0; k < 50; k++) {
            double a = -Math.PI * R.nextDouble();
            float sp = 60.0F + R.nextFloat() * 220.0F;
            chips.add(new float[]{top[0] + (R.nextFloat() - 0.5F) * 8.0F, top[1], (float) Math.cos(a) * sp * 1.4F, (float) Math.sin(a) * sp - 60.0F,
                    0.0F, 0.45F + R.nextFloat() * 0.5F, 1.0F + R.nextFloat() * 2.5F, Float.intBitsToFloat(cols[R.nextInt(cols.length)]), landing(H)});
        }
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putInt("half", which);
        s.sendAction(com.handsonextras.station.ChopStation.ACTION_SPLIT, t);
    }

    private static void ring(GuiGraphics g, float cx, float cy, float r, float a) {
        for (int i = 0; i < 48; i++) {
            double t = i / 48.0 * Math.PI * 2;
            int x = Math.round(cx + (float) Math.cos(t) * r), y = Math.round(cy + (float) Math.sin(t) * r * 0.8F);
            int al = Math.round(170 + 85 * a);
            g.fill(x - 1, y - 1, x + 1, y + 1, (Math.max(0, Math.min(255, al)) << 24) | 0xFFE9A8);
        }
    }

    static void hint(GuiGraphics g, Minecraft mc, float W, float H, String text) {
        int w = mc.font.width(text);
        final float SC = 0.7F;                                   // smaller, and low on the screen
        if (com.handsonextras.client.MsgLift.stripShown(mc)) H -= 72.0F;   // (bag off: Hands-On's own item strip is down there, so above it)
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(W / 2.0F, H - 22.0F, 700.0F);
        ps.scale(SC, SC, 1.0F);
        int x = Math.round(-w / 2.0F), y = 0;
        g.fill(x - 6, y - 4, x + w + 6, y + 11, 0x96140C06);
        g.fill(x - 6, y - 4, x + w + 6, y - 3, 0xDCE8B84A);
        g.fill(x - 6, y + 10, x + w + 6, y + 11, 0xDCE8B84A);
        g.drawString(mc.font, text, x, y, 0xFFF2D18A, true);
        ps.popPose();
    }


    static void sfx(StationView s, String id, float vol, float pitch) {
        if (s == null) return;
        try {
            net.minecraft.sounds.SoundEvent e = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(com.handsonextras.HO.rl("minecraft", id));
            s.playSound(e, null, vol, pitch * (0.95F + R.nextFloat() * 0.1F));
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    /** The log on the block, as our own 3D halves (whole: the two together; split: apart, each to be split again). */
    private static void showLog(StationView s, ItemStack log, int halves, int flat, float[] ca, float[] cb, float[] fa, float[] fb, float H) {
        try {
            if (shownAt != s) { shownAt = s; shownHalves = -1; shownModel = ""; }
            s.node("log").ifPresent(n -> { n.setVisible(true); n.scaleTo(0.001F, 0.0F); });   // (shrunk to nothing, not hidden: a block showing no item isn't drawn at all away from it)
            com.pockyl.diegesis.api.client.NodeView a = s.node("half_a").orElse(null), b = s.node("half_b").orElse(null);
            com.pockyl.diegesis.api.client.NodeView la = s.node("flat_a").orElse(null), lb = s.node("flat_b").orElse(null);
            if (a == null || b == null || la == null || lb == null) { s.node("log").ifPresent(n -> { n.setVisible(true); n.scaleTo(1.0F, 0.0F); }); return; }
            if (log.isEmpty()) { a.setVisible(false); b.setVisible(false); la.setVisible(false); lb.setVisible(false); shownHalves = -1; return; }
            String m = modelOf(log);
            String itemNow = String.valueOf(log.getItem());
            if (!m.equals(shownModel) || !itemNow.equals(shownItem)) {
                shownModel = m; shownItem = itemNow;
                piece(a, m + "_a", log);
                piece(b, m + "_b", log);
                piece(la, m + "_flat", log);
                piece(lb, m + "_flat", log);
            }
            int state = halves == 0 ? 0 : (halves | (flat << 2));
            if (state != shownHalves) {
                boolean whole = halves == 0, fresh = shownHalves == -1;
                int was = shownHalves < 0 ? 0 : shownHalves, wasHalves = was & 3, wasFlat = (was >> 2) & 3;
                float t = fresh ? 0.0F : 0.22F;
                // a flat half that just went (split into planks): chips where it lay
                if (!fresh && wasHalves != 0) {
                    if ((wasHalves & 2) != 0 && (halves & 2) == 0) { float[] p = (wasFlat & 2) != 0 ? fa : ca; if (p != null) burst(p[0], p[1], H); }
                    if ((wasHalves & 1) != 0 && (halves & 1) == 0) { float[] p = (wasFlat & 1) != 0 ? fb : cb; if (p != null) burst(p[0], p[1], H); }
                }
                boolean upA = whole || ((halves & 2) != 0 && (flat & 2) == 0), upB = whole || ((halves & 1) != 0 && (flat & 1) == 0);
                boolean dnA = !whole && (flat & 2) != 0, dnB = !whole && (flat & 1) != 0;
                a.setEnabled(true); b.setEnabled(true); la.setEnabled(true); lb.setEnabled(true);
                a.setVisible(upA); b.setVisible(upB);
                a.setEnabled(upA); b.setEnabled(upB);   // (clickable: a split half standing, to lay it flat; the whole log, to pick it back up)   // (a split half standing: clickable anywhere on it; whole: the log itself is what you click)
                if (dnA && (wasFlat & 2) == 0) { la.moveTo(0.0F, 5.0F, 0.0F, 0.0F); la.moveTo(0.0F, 0.0F, 0.0F, fresh ? 0.0F : 0.18F); }
                if (dnB && (wasFlat & 1) == 0) { lb.moveTo(0.0F, 5.0F, 0.0F, 0.0F); lb.moveTo(0.0F, 0.0F, 0.0F, fresh ? 0.0F : 0.18F); }
                la.setVisible(dnA); lb.setVisible(dnB);
                if (whole) {
                    a.moveTo(0.0F, 0.0F, 0.0F, t); a.rotateTo(0.0F, 0.0F, 0.0F, t);
                    b.moveTo(0.0F, 0.0F, 0.0F, t); b.rotateTo(0.0F, 0.0F, 0.0F, t);
                } else if (wasHalves == 0) {                              // just split: the two halves fall apart a little
                    splitAnimAt = System.nanoTime();                     // (splitAnim: burst apart, tip over, knock back, settle)
                }
                shownHalves = state;
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    private static String shownItem = "";
    /** Another mod's wood: [bark, end, inner] pictures to draw our split-log models in; null for Minecraft's own woods. */
    /** Wood that has bark on all six sides (oak wood, crimson hyphae...): no end grain to show. */
    static boolean barkAllRound(ItemStack log) {
        try {
            String n = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(log.getItem()));
            return n.endsWith("_wood") || n.endsWith("_hyphae") || n.endsWith(":wood") || n.endsWith("_bark");
        } catch (Throwable t) { return false; }
    }
    static Object[] skinOf(ItemStack log) {
        try {
            if (log == null || log.isEmpty()) return null;
            net.minecraft.world.item.Item pl = com.handsonextras.station.ChopStation.planksFor(log);
            if (pl == null) return null;
            ResourceLocation k = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(pl);
            if (k == null) return null;
            boolean barkAllRound = barkAllRound(log);                  // (wood / hyphae: bark on every side, no rings anywhere)
            if (!barkAllRound && k.getNamespace().equals("minecraft") && WOODS.contains(k.getPath().replace("_planks", ""))) return null;
            return ChopSkin.of(log.getItem(), pl);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    /** A split-log piece on its node: our model, or (another mod's wood) drawn by a painter in that wood's pictures. */
    private static void piece(com.pockyl.diegesis.api.client.NodeView n, String name, ItemStack log) {
        if (n == null) return;
        Object[] sk = skinOf(log);
        if (sk == null || EMPTY == null) {
            try { n.setPainter(null); } catch (Throwable ignored) { }
            n.setVisual(model(name));
            return;
        }
        n.setVisual(EMPTY);
        n.setPainter(new WoodPainter(name, sk));
    }
    private static final class WoodPainter implements com.pockyl.diegesis.api.client.NodePainter {
        final String name; final Object[] sk;
        WoodPainter(String name, Object[] sk) { this.name = name; this.sk = sk; }
        @Override public void paint(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buf, int light) { ChopOut.paintChop(ps, buf, light, name, sk); }
    }
    /** A visual that draws nothing (the painter draws instead). */
    private static final com.pockyl.diegesis.api.scene.Visual EMPTY = emptyVisual();
    private static com.pockyl.diegesis.api.scene.Visual emptyVisual() {
        // (an item visual of nothing: Diegesis draws an empty item as nothing; a visual with no model at all throws
        // before the painter is reached, which left the log invisible)
        try { return com.pockyl.diegesis.api.scene.Visual.ofItem(net.minecraft.world.item.ItemStack.EMPTY.getItem()); } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    private static final java.util.Set<String> WOODS = java.util.Set.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "crimson", "warped");
    /**
     * (ChopWorld, while you're not at it) what's on a chopping block, as it is: the whole log or its halves (standing
     * apart / laid flat), with the cut in it where an axe is stuck. Set again whenever that changes (or you left it).
     */
    private static final java.util.Map<Object, String> idleShown = new java.util.WeakHashMap<>();
    public static void idleForget(Object s) { idleShown.remove(s); }
    public static void idleLook(StationView s) {
        try {
            ItemStack log = logOn(s);
            int halves = log.isEmpty() ? 0 : com.handsonextras.station.ChopStation.halvesOf(log);
            int flat = halves == 0 ? 0 : com.handsonextras.station.ChopStation.flatOf(log) & halves;
            int slot = com.handsonextras.station.ChopStation.lodgedAt((StationState) s.state());
            int lw = com.handsonextras.station.ChopStation.whereOf(slot);
            float xc = lw == 0 ? cutTurn(s, log, com.handsonextras.station.ChopStation.dirOf(slot)) : 0.0F;
            String m = log.isEmpty() ? "" : modelOf(log);
            String key = m + "|" + (log.isEmpty() ? "" : String.valueOf(log.getItem())) + "|" + halves + "|" + flat + "|" + lw + "|" + Math.round(xc);
            if (key.equals(idleShown.get(s))) return;
            com.pockyl.diegesis.api.client.NodeView a = s.node("half_a").orElse(null), b = s.node("half_b").orElse(null);
            com.pockyl.diegesis.api.client.NodeView la = s.node("flat_a").orElse(null), lb = s.node("flat_b").orElse(null);
            if (a == null || b == null || la == null || lb == null) return;
            idleShown.put(s, key);
            if (log.isEmpty()) { a.setVisible(false); b.setVisible(false); la.setVisible(false); lb.setVisible(false); return; }
            s.node("log").ifPresent(n -> { n.setVisible(true); n.scaleTo(0.001F, 0.0F); });   // (shrunk to nothing, not hidden: a block showing no item isn't drawn at all away from it)
            boolean whole = halves == 0;
            piece(a, m + (whole && lw == 0 ? "_a_crack" : "_a"), log); piece(b, m + (whole && lw == 0 ? "_b_crack" : "_b"), log);
            piece(la, m + (lw == 1 ? "_flat_crack" : "_flat"), log); piece(lb, m + (lw == 2 ? "_flat_crack" : "_flat"), log);
            boolean upA = whole || ((halves & 2) != 0 && (flat & 2) == 0), upB = whole || ((halves & 1) != 0 && (flat & 1) == 0);
            a.setVisible(upA); b.setVisible(upB);
            la.setVisible(!whole && (flat & 2) != 0); lb.setVisible(!whole && (flat & 1) != 0);
            la.moveTo(0.0F, 0.0F, 0.0F, 0.0F); lb.moveTo(0.0F, 0.0F, 0.0F, 0.0F);
            if (whole) { a.moveTo(0.0F, 0.0F, 0.0F, 0.0F); a.rotateTo(0.0F, xc, 0.0F, 0.0F); b.moveTo(0.0F, 0.0F, 0.0F, 0.0F); b.rotateTo(0.0F, xc, 0.0F, 0.0F); }
            else { a.moveTo(-2.4F, 0.0F, 0.0F, 0.0F); a.rotateTo(0.0F, 0.0F, 7.0F, 0.0F); b.moveTo(2.4F, 0.0F, 0.0F, 0.0F); b.rotateTo(0.0F, 0.0F, -7.0F, 0.0F); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    static String modelOf(ItemStack log) {
        try {
            String path = BuiltInRegistries.ITEM.getKey(log.getItem()).getPath();
            net.minecraft.world.item.Item pl = com.handsonextras.station.ChopStation.planksFor(log);
            String w = pl == null ? "oak" : BuiltInRegistries.ITEM.getKey(pl).getPath().replace("_planks", "");
            if (!WOODS.contains(w)) w = "oak";
            return (path.startsWith("stripped_") ? "stripped_" : "") + w;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return "oak"; }
    }
    private static void burst(float x, float y, float H) {
        int[] cols = {0x8B6A3E, 0x6E5230, 0xB08A55, 0xC9A56E, 0x5A4126};
        for (int k = 0; k < 30; k++) {
            double an = -Math.PI * R.nextDouble();
            float sp = 50.0F + R.nextFloat() * 180.0F;
            chips.add(new float[]{x + (R.nextFloat() - 0.5F) * 8.0F, y, (float) Math.cos(an) * sp * 1.3F, (float) Math.sin(an) * sp - 60.0F,
                    0.0F, 0.4F + R.nextFloat() * 0.45F, 1.0F + R.nextFloat() * 2.5F, Float.intBitsToFloat(cols[R.nextInt(cols.length)]), landing(H)});
        }
    }

    static void away() {
        ChopHide.at = null;
        if (stuck) { stuck = false; stuckHeld = false; stuckGrip = null; }   // (walked off: the axe stays in the log, the station keeps it)
        crackOn = -1; crackModel = "";                                 // (shown again from scratch when you're back)
        shownHalves = -1; shownModel = ""; shownAt = null; pitchS = Float.NaN; holding = false; armed = false; splitT = 99.0F; chips.clear(); }

    // ------------------------------------------------------------------ out in the world: R with an axe at a log
    private static boolean gWas;
    static void clientTick(Minecraft mc) {
        try {
            Mastery.tick(mc);
            boolean g = mc.screen == null && Keys.down(Keys.FISH);   // G: the fish off your spear
            boolean gPressed = g && !gWas;
            gWas = g;
            long win = mc.getWindow().getWindow();
            if (gPressed && mc.player != null) {
                ItemStack sp = mc.player.getMainHandItem();
                if (com.handsonextras.Spears.isSpear(sp) && com.handsonextras.Spears.fishOn(sp) != null) SpearLook.startTakeOff();   // (slides down your hand; your other hand takes it)
            }
            boolean r = mc.screen == null && Keys.down(Keys.CARVE);
            boolean pressed = r && !rWas;
            rWas = r;
            if (!pressed || mc.player == null) return;
            ItemStack held = mc.player.getMainHandItem();
            ResourceLocation hk = held == null || held.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(held.getItem());
            if (hk == null || !hk.getPath().endsWith("_axe") || hk.getPath().endsWith("pickaxe")) return;
            Object hit = Minecraft.class.getField("hitResult").get(mc);
            if (hit == null || !String.valueOf(hit.getClass().getMethod("getType").invoke(hit)).equals("BLOCK")) return;
            Object pos = hit.getClass().getMethod("getBlockPos").invoke(hit);
            int x = (Integer) pos.getClass().getMethod("getX").invoke(pos), y = (Integer) pos.getClass().getMethod("getY").invoke(pos), z = (Integer) pos.getClass().getMethod("getZ").invoke(pos);
            Object level = mc.level;
            Object state = null;
            for (java.lang.reflect.Method m : level.getClass().getMethods()) if (m.getName().equals("getBlockState") && m.getParameterCount() == 1) { state = m.invoke(level, pos); break; }
            Object block = state.getClass().getMethod("getBlock").invoke(state);
            ResourceLocation bk = BuiltInRegistries.BLOCK.getKey((net.minecraft.world.level.block.Block) block);
            if (bk == null) return;                                       // (any mod's wood: the server checks it has planks)
            String p = bk.getPath();
            if (!(p.contains("log") || p.contains("stem") || p.contains("wood") || p.contains("hyphae") || p.contains("trunk"))) return;   // (the server checks it really makes planks)
            com.handsonextras.forge.PackReach.carve(x, y, z);
            // swing your arm
            try {
                Class<?> hand = Class.forName("net.minecraft.world.InteractionHand");
                Object main = hand.getField("MAIN_HAND").get(null);
                mc.player.getClass().getMethod("swing", hand).invoke(mc.player, main);
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
}
