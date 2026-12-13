package com.handsonextras.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.scene.Visual;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * On the Diegesis kitchen screens:
 *  - your own first-person arm reaches in from the bottom-right; while you drag the ladle or the bowl the hand
 *    stays on what it holds;
 *  - a 3D food bag in the scene (node "bag"): when the hand comes to it, it opens and a small food screen pops out
 *    beside it with six of your foods per page and arrows for the next page. Press a food to take it; press the bag
 *    (or the screen) with something on the cursor to put it back.
 */
public final class HandCursor {
    private static final String FOCUS = "com.pockyl.diegesis.impl.client.focus.FocusScreen";
    private static final ResourceLocation BAG_CLOSED = new ResourceLocation("handson_delight", "diegesis/bag/closed");
    private static final ResourceLocation BAG_OPEN = new ResourceLocation("handson_delight", "diegesis/bag/open");

    // arm
    private static float grip;
    private static String lockedTo;
    private static float handX = Float.NaN, handY = Float.NaN;
    static volatile float guiW, guiH, mouseGX, mouseGY;
    private static boolean loggedLock;

    // bag
    private static final int PER_PAGE = 8, COLS = 3, SLOT = 22;
    private static final int PW = 144, PH = 132;      // the open sack seen from above (textures/gui/bag_open.png)
    private static final int PCX = 72, PCY = 69, RING = 24, ARROW_OUT = 45;   // (8 to a page round the paper)      // paper centre, food ring, arrows
    private static final net.minecraft.resources.ResourceLocation BAG_TEX =
            new net.minecraft.resources.ResourceLocation("handson_delight", "textures/gui/bag_open.png");
    private static final float BAG_SCALE = 0.75F;
    /** Each station's scene sets its bag's size for its camera (0.45 on the pots); remembered per station before we
     *  ever rescale it, as a factor on BAG_SCALE. */
    private static final java.util.Map<StationView, Float> bagSizes = new java.util.WeakHashMap<>();
    private static float bagSize(StationView st, NodeView bag) {
        Float f = bagSizes.get(st);
        if (f == null) {
            f = 1.0F;
            try {
                Matrix4fc m = bag.sceneMatrix();
                Vector3f o = m.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F)), x = m.transformPosition(new Vector3f(1.0F, 0.0F, 0.0F));
                float len = (float) Math.sqrt((x.x - o.x) * (x.x - o.x) + (x.y - o.y) * (x.y - o.y) + (x.z - o.z) * (x.z - o.z));
                if (len > 0.05F && len < 5.0F) f = len / 0.45F;
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            bagSizes.put(st, f);
        }
        return f;
    }
    private static StationView preparedFor;          // the station whose extra nodes are already hidden
    private static boolean bagVisible;
    private static int frame;
    private static float openT, wobble, linger, clock, popT;
    private static boolean wasOpen, bagShownOpen;
    private static int bagLook = -1;
    private static int page;
    private static final List<Integer> slots = new ArrayList<>();   // inventory slots shown, in a fixed order while open
    private static long lastSpoon;
    private static float smoothX, smoothZ;
    private static long smoothAt;
    private static float spoonOffX, spoonOffZ, spoonReach = 2.0F, potX = 8.0F, potZ = 8.0F;
    private static boolean bagOpen, cursorHidden;
    private static boolean dishWasIn;
    private static java.lang.reflect.Method usable;
    private static final java.util.Random RNG = new java.util.Random();
    private static final net.minecraft.sounds.SoundEvent S_RUSTLE = sound("item.armor.equip_leather");
    private static final net.minecraft.sounds.SoundEvent S_TAKE = sound("item.bundle.remove_one");
    private static final net.minecraft.sounds.SoundEvent S_STUFF = sound("item.bundle.insert");
    private static final net.minecraft.sounds.SoundEvent S_DIG = sound("item.bundle.drop_contents");

    private static net.minecraft.sounds.SoundEvent sound(String id) {
        try {
            return net.minecraft.sounds.SoundEvent.createVariableRangeEvent(new ResourceLocation("minecraft", id));
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return null;
        }
    }

    /** Plays a sound from the bag in the scene, a little different each time. */
    private static void bagSound(StationView st, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        try {
            if (s != null) st.playSound(s, "bag", vol, pitch * (0.92F + RNG.nextFloat() * 0.16F));
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            // no sound is fine
        }
    }
    private static StationView lastStation;
    static StationView currentStation() { return lastStation; }
    private static volatile long bagSeenAt;

    /** Where food flies to when it goes back into your inventory: the bag's mouth (screen, GUI pixels), or null
     *  when there's no bag on screen. Used by FocusScreenBagMixin. */
    /** Takes ONE piece from an inventory slot (the rest stays in the slot, so the bag spot never empties and food
     *  sent back from the pot lands on the same stack). Uses the normal slot clicks: right-click picks up half,
     *  then right-clicking the same slot puts one back each time until only one is held. */
    /** The station is worked through a vanilla menu (Hands On Vanilla's furnace, crafting table...). */
    private static boolean menuStation(StationView st) {
        try { Object ty = StationView.class.getMethod("type").invoke(st); return "MENU".equals(String.valueOf(ty.getClass().getMethod("authority").invoke(ty))); } catch (Throwable t) { return false; }
    }
    /** A plain slot click (button 0 left / 1 right) on an inventory slot, through the station. */
    private static void menuClick(StationView st, int slot, int button) throws Exception {
        Class<?> clickC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Click");
        Class<?> invC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target$Inventory");
        Class<?> targetC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target");
        Class<?> kindC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$ClickKind");
        Class<?> actionC = Class.forName("com.pockyl.diegesis.impl.action.StationAction");
        Object pickup = null;
        for (Object k : kindC.getEnumConstants()) if (((Enum<?>) k).name().equals("PICKUP")) pickup = k;
        Object click = clickC.getConstructor(targetC, int.class, kindC).newInstance(invC.getConstructor(int.class).newInstance(slot), button, pickup);
        st.getClass().getMethod("perform", actionC).invoke(st, click);
    }
    private static void takeOne(StationView st, int slot, LocalPlayer player) {
        try {
            ItemStack stack = player.getInventory().items.get(slot);
            int n = stack == null ? 0 : stack.getCount();
            if (n <= 1) { st.takeFromInventory(slot); return; }
            if (menuStation(st)) {                                     // (a station run through the vanilla menu: plain clicks)
                int empty = -1;
                for (int i = 0; i < 36; i++) if (i != slot && player.getInventory().items.get(i).isEmpty()) { empty = i; break; }
                if (empty < 0) { st.takeFromInventory(slot); return; }
                menuClick(st, slot, 0); menuClick(st, empty, 1); menuClick(st, slot, 0); menuClick(st, empty, 0);
                return;
            }
            Class<?> clickC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Click");
            Class<?> invC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target$Inventory");
            Class<?> targetC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$Target");
            Class<?> kindC = Class.forName("com.pockyl.diegesis.impl.action.StationAction$ClickKind");
            Class<?> actionC = Class.forName("com.pockyl.diegesis.impl.action.StationAction");
            Object pickup = null;
            for (Object k : kindC.getEnumConstants()) if (((Enum<?>) k).name().equals("PICKUP")) pickup = k;
            Object target = invC.getConstructor(int.class).newInstance(slot);
            // one click that takes exactly one, done in a single step on the server (see TakeOne): no more
            // half-a-stack-then-put-back, which could run past one and grab half the stack again
            Object takeOneClick = clickC.getConstructor(targetC, int.class, kindC).newInstance(target, com.handsonextras.station.TakeOne.BUTTON, pickup);
            java.lang.reflect.Method perform = st.getClass().getMethod("perform", actionC);
            perform.invoke(st, takeOneClick);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BAG] take one failed, taking the stack: " + t);
            st.takeFromInventory(slot);
        }
    }

    private static long gainsFrame;
    private static int gainsCalls;
    public static boolean fromGains() {
        long f = frameNo;
        if (f != gainsFrame) { gainsFrame = f; gainsCalls = 0; }
        if (++gainsCalls > 6) return false;                 // slot hit-testing, not the flying items
        return StackWalker.getInstance().walk(fr -> fr.limit(8)
                .anyMatch(x -> "com.pockyl.diegesis.impl.client.focus.Gains".equals(x.getClassName())));
    }
    private static volatile long frameNo;

    /** A scene point on the gui (null if it can't be found). */
    static float[] screenOfScene(StationView st, float x, float y, float z) {
        try { return guiW > 0 ? toScreen(st, "scenePt", x, y, z, guiW, guiH) : null; } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    /** ... keeping its own guess under its own name (for points looked up together every frame). */
    static float[] screenOfSceneKey(StationView st, String key, float x, float y, float z) {
        try { return guiW > 0 ? toScreen(st, key, x, y, z, guiW, guiH) : null; } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    /** The mouse is over the bag (or its open food screen). */
    /** (JEI) where the bag and its open sack are on the screen, {x, y, w, h} each: JEI keeps its item list out from under them. */
    public static java.util.List<int[]> bagAreas() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        if (!bagVisible || guiH <= 0 || !com.handsonextras.Config.useBag()) return out;
        float half = Math.max(20.0F, guiH * 0.12F);
        out.add(new int[]{Math.round(bagSX - half), Math.round(bagSY - half * 0.8F), Math.round(half * 2.0F), Math.round(half * 2.2F)});
        if (openT > 0.03F && !Float.isNaN(panelX)) out.add(new int[]{Math.round(panelX), Math.round(panelY), Math.round(PW * PS), Math.round(PH * PS)});
        return out;
    }
    static boolean overBag(StationView st) {
        if (!com.handsonextras.Config.useBag()) return guiH > 0 && mouseGY > guiH * 0.84F;   // (bag off: Hands-On's item strip along the bottom is where things go)
        try { return hovered(st, "bag") || inPanel(mouseGX, mouseGY); } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    /** The soft "picked up" sound (as the soup bowl's). */
    static void playPickup(StationView st) {
        try { playAt(st, S_STUFF, 0.5F, 1.25F); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    private static StationView noBagFor;
    private static float stretchBy;   // (full arms: how much longer the upper arm is drawn)
    public static int[] bagTarget() {
        if (!com.handsonextras.Config.useBag()) return guiW > 0 ? new int[]{Math.round(guiW / 2.0F), Math.round(guiH - 18.0F)} : null;   // (bag off: into the item strip)
        if (System.nanoTime() - bagSeenAt > 300_000_000L || bagSX == 0) return null;
        return new int[]{Math.round(bagSX), Math.round(bagSY)};
    }


    private static long lockStart;

    /** A Gensokyo Delight (Youkai's Homecoming) pot: its own ladle code, not the cooking pot's. */
    static boolean youkaiPot(StationView st) {
        try { Object b = behavior(st); return b != null && b.getClass().getName().endsWith("YoukaiPotBehavior"); }
        catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** Is the ladle still grabbed? Asks the pot itself (its "stroking" flag), so a click-grab counts as much as a
     *  held button; if that can't be read, falls back to the button. */
    private static boolean ladleGrabbed(StationView st, boolean leftDown) {
        if (System.nanoTime() - lockStart < 120_000_000L) return true;   // give the pot a moment to pick it up
        try {
            Object beh = behavior(st);
            return behField(beh, "stroking").getBoolean(beh);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return leftDown;
        }
    }
    private static float panelX = Float.NaN, panelY = Float.NaN, bagSX, bagSY;
    private static long last;
    private static boolean hidden;

    private HandCursor() {}

    /** The egg or the kelp secret is playing (what you hold stays hidden on the board meanwhile: BoardCarriedMixin). */
    private static boolean panSaid;
    private static int panErr, chopErr;
    private static String panWhere = "";
    public static boolean secretBusy() {
        try { return BoardEgg.active() || BoardKelp.active(); } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    /** (Hands On Extras, client setup) the arm, the bag and the rest. */
    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ScreenEvent.Render.Post.class, HandCursor::onRender);   // (last: the bag, its setup and the rest on top of JEI and other overlays)
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ScreenEvent.MouseButtonPressed.Pre.class, HandCursor::onPress);   // (first: the bag gets your clicks before JEI)
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ScreenEvent.MouseScrolled.Pre.class, HandCursor::onScroll);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, net.minecraftforge.client.event.RenderPlayerEvent.Pre.class, HandCursor::hideSelf);   // first-person body mods: no second pair of arms at a station
        // during the egg's show nothing gets through: not a press, a let-go or a drag (the board places on those too:
        // eggs ended up on the board, hidden, while it played)
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ScreenEvent.MouseButtonReleased.Pre.class, HandCursor::eggBlockRelease);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ScreenEvent.MouseDragged.Pre.class, HandCursor::eggBlockDrag);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, HandCursor::onTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.minecraftforge.client.event.RenderHandEvent.class, SpearLook::onHand);   // spearfishing: your other hand
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, net.minecraftforge.client.event.RenderGuiEvent.Post.class, SpearLook::onGui);   // spearfishing: the hint
        try {                                                     // Hands On Extras: the chopping block's close-up
            com.pockyl.diegesis.api.client.DiegesisClient.registerBehavior(com.handsonextras.station.ChopStation.ID, v -> new ChopBlock.Behavior());
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, e -> { if (e.phase == TickEvent.Phase.END) ChopBlock.clientTick(Minecraft.getInstance()); });   // (once a tick: Forge sends it at the start and the end)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-CHOP] client: " + t); }
    }

    private static void eggBlockRelease(ScreenEvent.MouseButtonReleased.Pre e) {
        try { if (kitchen(e) && secretBusy() && e.isCancelable()) e.setCanceled(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    private static void eggBlockDrag(ScreenEvent.MouseDragged.Pre e) {
        try { if (kitchen(e) && secretBusy() && e.isCancelable()) e.setCanceled(true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    private static boolean kitchen(ScreenEvent e) {
        return e.getScreen() != null && e.getScreen().getClass().getName().equals(FOCUS);
    }

    private static java.lang.reflect.Method mFocusGet, mStation;
    /**
     * At a station your own arms are ours. Mods that draw your body in first person (First-person Model, Real Camera,
     * and the like) draw it through the game's player rendering, so while a station is open in first person your own
     * player isn't drawn: no second pair of arms, whichever mod it is. Other players are drawn as always.
     */
    private static void hideSelf(net.minecraftforge.client.event.RenderPlayerEvent.Pre e) {
        try {
            if (e.getEntity() != Minecraft.getInstance().player || !SpearLook.firstPerson()) return;
            if (station() != null) e.setCanceled(true);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static StationView station() {
        try {
            if (mFocusGet == null) mFocusGet = Class.forName("com.pockyl.diegesis.impl.client.focus.FocusController").getMethod("get");
            Object fc = mFocusGet.invoke(null);
            if (fc == null) return null;
            if (mStation == null) mStation = fc.getClass().getMethod("station");
            Object st = mStation.invoke(fc);
            if (!(st instanceof StationView sv)) return null;
            stationSeen = System.nanoTime();
            if (sv != notOursFor) { notOursFor = sv; notOurs = String.valueOf(stationKey(sv)).contains("fishing"); }
            return notOurs ? null : sv;                                   // (Hands On Fishing's stations: none of ours there)
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return null;
        }
    }
    private static volatile long stationSeen;
    /** At a station right now (its close-up on screen)? */
    public static boolean atStation() { return System.nanoTime() - stationSeen < 250_000_000L; }
    private static StationView notOursFor;
    private static boolean notOurs;

    // the pot's behaviour object and its fields, looked up once
    private static java.lang.reflect.Method mBehavior;
    private static final java.util.Map<String, java.lang.reflect.Field> behFields = new java.util.HashMap<>();
    private static Object behavior(StationView st) throws Exception {
        if (mBehavior == null) mBehavior = st.getClass().getMethod("behavior");
        return mBehavior.invoke(st);
    }
    private static java.lang.reflect.Field behField(Object beh, String name) throws Exception {
        String key = beh.getClass().getName() + "#" + name;
        java.lang.reflect.Field f = behFields.get(key);
        if (f == null) { f = beh.getClass().getDeclaredField(name); f.setAccessible(true); behFields.put(key, f); }
        return f;
    }

    private static NodeView node(StationView st, String id) {
        return st.node(id).orElse(null);
    }

    private static boolean hovered(StationView st, String id) {
        NodeView n = node(st, id);
        return n != null && n.isHovered();
    }

    // ---------------------------------------------------------------- leaving the kitchen: hide the bag in the world

    private static void onTick(TickEvent.ClientTickEvent e) {
        try { com.handsonextras.Recipes.food(null); } catch (Throwable ignored) { }   // (reads the recipes in the background as soon as you're in a world, not when you first open a station)
        try {
            if (e.phase != TickEvent.Phase.END) return;                // (once a tick: Forge sends it at the start and the end)
            if (lastStation == null) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null && mc.screen.getClass().getName().equals(FOCUS)) return;
            Pop lp = pop;
            if (lp != null) callOff(lp);                           // walked away mid-pour: it's over
            clearStreams(lastStation);                             // (and no pour left hanging in the air)
            try { BoardStick.leftBoard(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }   // and no stick left in your hand
            try { BoardBowl.notAt(null); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            heldValid = false; bPinned = false; handsBusy = false; armsOut = 0.0F; armsLean = 0.0F;
            armShX = Float.NaN; armShY = Float.NaN; corkHX = Float.NaN;
            hideNodes(lastStation, true);
            lastStation = null;
            preparedFor = null;
            bagVisible = false;
            bagOpen = false;
            openT = 0;
            bagShownOpen = false;
            lockedTo = null;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            lastStation = null;
        }
    }

    /** The old 3D food and arrow nodes stay hidden; the bag too when leaving. */
    private static void hideNodes(StationView st, boolean bagToo) {
        for (int i = 0; i < 12; i++) {
            NodeView n = node(st, "bag_item_" + i);
            if (n != null) { n.setVisible(false); n.setEnabled(false); }
        }
        for (String id : new String[]{"bag_prev", "bag_next"}) {
            NodeView n = node(st, id);
            if (n != null) { n.setVisible(false); n.setEnabled(false); }
        }
        if (bagToo) {
            NodeView b = node(st, "bag");
            if (b != null) { b.setVisible(false); b.setEnabled(false); b.setVisual(Visual.ofModel(BAG_CLOSED)); }
            bagLook = -1;
        }
    }

    // ---------------------------------------------------------------- the food screen's layout

    // the bag and its food screen: drawn flat over everything, the same place and share of the screen at every
    // station and every resolution (the 3D bag in each scene was a different size and spot at each, and went into walls)
    private static float PS = 1.0F, bagCX, bagCY, bagS, bagFit = 1.0F, bagShownScale = 0.0F;
    private static final float BAG_TALL = 0.16F;
    private static float refTall = Float.NaN;
    private static boolean refLoaded;
    private static final java.io.File REF_FILE = new java.io.File("config", "handsonextras_bag_size.txt");   // (a fresh file: an old one with other data in it is never read)
    /** The cutting board's bag size, remembered between games (so the first pot you open isn't the odd one out). */
    private static void loadRef() {
        if (refLoaded) return;
        refLoaded = true;
        try { if (REF_FILE.exists()) refTall = Float.parseFloat(java.nio.file.Files.readString(REF_FILE.toPath()).trim()); }
        catch (Throwable t) { refTall = Float.NaN; }
    }
    // files are written off the render thread, and only once things settle: the bag's height at the cutting board changes
    // every frame while the camera swings in, and writing it each time froze the game for a quarter of a second
    private static final java.util.concurrent.ScheduledExecutorService DISK = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "Hands On Extras disk"); t.setDaemon(true); return t; });
    private static java.util.concurrent.ScheduledFuture<?> refJob, fixedJob;
    private static void saveRef() {
        final float v = refTall;
        if (refJob != null) refJob.cancel(false);
        refJob = DISK.schedule(() -> {
            try { REF_FILE.getParentFile().mkdirs(); java.nio.file.Files.writeString(REF_FILE.toPath(), Float.toString(v)); }
            catch (Throwable t) { com.handsonextras.HO.oops(t); }
        }, 1500, java.util.concurrent.TimeUnit.MILLISECONDS);
    }    // (the bag's height, as a share of the screen's, at every station)
    private static double ux(double x) { return panelX + (x - panelX) / PS; }
    private static double uy(double y) { return panelY + (y - panelY) / PS; }
    /** The mouse (gui pixels) is on the bag. */
    static boolean overBag2D(double x, double y) {
        StationView st = lastStation;
        return st != null && hovered(st, "bag");
    }
    private static boolean inPanel(double x, double y) {
        if (openT <= 0.3F || Float.isNaN(panelX)) return false;
        x = ux(x); y = uy(y);
        float dx = (float) (x - (panelX + PW / 2.0F)) / (PW / 2.0F + 4), dy = (float) (y - (panelY + PH / 2.0F)) / (PH / 2.0F + 4);
        return dx * dx + dy * dy <= 1.0F;
    }
    /** Where food i sits: on a ring around the middle of the paper, starting at the top. */
    private static float slotX(int i) { return panelX + PCX + RING * (float) Math.cos(Math.toRadians(-90 + 360.0 / PER_PAGE * i)); }
    private static float slotY(int i) { return panelY + PCY + RING * (float) Math.sin(Math.toRadians(-90 + 360.0 / PER_PAGE * i)); }
    private static int slotAt(double x, double y) {
        x = ux(x); y = uy(y);
        for (int i = 0; i < PER_PAGE; i++) {
            int at = page * PER_PAGE + i;
            if (at >= slots.size()) break;
            if (Math.hypot(x - slotX(i), y - slotY(i)) <= 9.0) return i;
        }
        return -1;
    }
    private static int arrowAt(double x, double y) {
        x = ux(x); y = uy(y);
        float ay = panelY + PCY;
        if (Math.hypot(x - (panelX + PCX - ARROW_OUT), y - ay) <= 10.0) return -1;
        if (Math.hypot(x - (panelX + PCX + ARROW_OUT), y - ay) <= 10.0) return 1;
        return 0;
    }

    private static int pages() {
        return Math.max(1, (slots.size() + PER_PAGE - 1) / PER_PAGE);
    }

    // ---------------------------------------------------------------- input

    /** The slot of Hands-On's item strip (Diegesis' own screen) under the mouse, or -1. */
    private static java.lang.reflect.Method mStripSlot;
    private static int stripSlotAt(double x, double y) {
        try {
            if (mStripSlot == null) {
                mStripSlot = Class.forName("com.pockyl.diegesis.impl.client.focus.FocusScreen").getDeclaredMethod("slotAt", double.class, double.class);
                mStripSlot.setAccessible(true);
            }
            return (Integer) mStripSlot.invoke(null, x, y);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return -1; }
    }
    private static void onPress(ScreenEvent.MouseButtonPressed.Pre e) {
        try {
            if (!kitchen(e) || (e.getButton() != 0 && e.getButton() != 1)) return;
            if (secretBusy()) { e.setCanceled(true); return; }   // (busy: no clicks till it's over)
            StationView st = station();
            if (st == null) return;
            { Pop pp = pop; if (pp != null && !pp.pail && !pp.away && pp.station == st) { e.setCanceled(true); return; } }   // (a bottle being poured: no clicks on the station till it's put away)
            LocalPlayer player = Minecraft.getInstance().player;
            double x = e.getMouseX(), y = e.getMouseY();
            // the finished dish on the board: picked up and carried (like the soup bowl), not taken straight away
            if (setupFor == st && e.getButton() == 0) { setupClick(st, x, y); e.setCanceled(true); return; }   // (setting up the bag: clicks are for that)
            // the bag off: Hands-On's own item strip works like the bag (a click takes one, Shift takes the whole stack)
            if (!com.handsonextras.Config.useBag() && e.getButton() == 0 && player != null && player.containerMenu.getCarried().isEmpty()) {
                int slot = stripSlotAt(x, y);
                if (slot >= 0 && !player.getInventory().getItem(slot).isEmpty()) {
                    if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) st.takeFromInventory(slot);
                    else takeOne(st, slot, player);
                    e.setCanceled(true);
                    return;
                }
            }
            if (setupFor == st) { e.setCanceled(true); return; }
            if (ChopBlock.click(st, x, y)) { e.setCanceled(true); return; }   // the chopping block's axe
            if (AnvilHammer.click(st, x, y, e.getButton())) { e.setCanceled(true); return; }   // Hands On Vanilla's anvil: the hammer, swung by you
            if (isBoard(st) && BoardStick.click(st)) { e.setCanceled(true); return; }
            if (isBoard(st) && e.getButton() == 0 && BoardSandwich.slamClick(st)) { e.setCanceled(true); return; }   // the whole sandwich: your click makes it (the slam)
            if (isBoard(st) && BoardSandwich.grab(st)) { e.setCanceled(true); return; }   // the made sandwich: pick it up      // the dish on a stick: into the bag
            if (isBoard(st) && BoardBowl.grabDish(st)) { e.setCanceled(true); return; }   // hold (either button) and drag
            boolean onBag = hovered(st, "bag") || inPanel(x, y);

            // right-click the bag (or its open screen) to open or close it
            if (e.getButton() == 1) {
                if (onBag) {
                    bagOpen = !bagOpen;
                    if (bagOpen) { bagSound(st, S_RUSTLE, 0.9F, 1.15F); bagSound(st, S_TAKE, 0.6F, 0.85F); }
                    else { bagSound(st, S_RUSTLE, 0.7F, 0.9F); bagSound(st, S_STUFF, 0.6F, 0.75F); }
                    wobble = 1.0F;
                    popT = 0;
                    e.setCanceled(true);
                }
                return;
            }
            // the open screen comes first: arrows and slots
            if (openT > 0.7F && inPanel(x, y)) {
                int arrow = arrowAt(x, y);
                int pages = pages();
                if (arrow != 0) {
                    if (pages > 1) {
                        page = (page + arrow + pages) % pages; popT = 0;
                        bagSound(st, S_DIG, 0.45F, 1.25F);
                        bagSound(st, S_RUSTLE, 0.7F, 1.3F);
                        wobble = 0.5F;
                    }
                    com.handsonextras.HO.debug("[HOD-BAG] arrow " + arrow + " -> page " + (page + 1) + "/" + pages + " (" + slots.size() + " food stacks)");
                    e.setCanceled(true);
                    return;
                }
                int i = slotAt(x, y);
                if (i >= 0) {
                    ItemStack held = player == null ? null : player.containerMenu.getCarried();
                    boolean putting = held != null && !held.isEmpty();
                    int inv = slots.get(page * PER_PAGE + i);
                    if (com.handsonextras.forge.PackReach.isEntry(inv)) {   // food in a backpack
                        if (putting) st.putAwayCarried();          // (goes back to your inventory)
                        else { com.handsonextras.forge.PackReach.take(inv); lastAsk = 0; }
                    } else if (putting) st.takeFromInventory(inv); // holding food: it goes back into that slot
                    else if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) st.takeFromInventory(inv);   // Shift: the whole stack (batch)
                    else takeOne(st, inv, player);                 // empty hand: take just one piece
                    bagSound(st, putting ? S_STUFF : S_TAKE, 0.7F, putting ? 1.1F : 1.2F);
                    e.setCanceled(true);
                    return;
                }
                // anywhere else on the open screen: put back what you hold, and never click through to the pot
                ItemStack held2 = player == null ? null : player.containerMenu.getCarried();
                if (held2 != null && !held2.isEmpty()) { st.putAwayCarried(); bagSound(st, S_STUFF, 0.8F, 1.0F); }
                e.setCanceled(true);
                return;
            }
            // put food back: left-click the closed bag while something is on the cursor
            if (player != null && hovered(st, "bag")) {
                ItemStack carried = player.containerMenu.getCarried();
                if (carried != null && !carried.isEmpty()) {
                    st.putAwayCarried();
                    bagSound(st, S_STUFF, 0.8F, 1.0F);
                    wobble = 1.0F;
                    e.setCanceled(true);
                    return;
                }
            }
            // grab the ladle (click or hold): the hand and the dot stay on its handle while the ladle is grabbed
            try { String bc = behavior(st).getClass().getName(); if (!bc.equals(behSaid)) { behSaid = bc; com.handsonextras.HO.warn("[HOD-HAND] station " + bc + (hodStation(st) ? " (Hands-On's own)" : " (another mod's: hand takes hold of its parts)")); if (!hodStation(st)) grabsOf(st); } } catch (Throwable ignored) { }
            if (hovered(st, "ladle") && hodStation(st)) { lockedTo = "ladle"; softLock = false; lockStart = System.nanoTime(); }
            else if (!hodStation(st)) {                                   // another Hands-On mod's station (Let's Do's mincer, mixer, crafting bowl, pots...): the hand takes hold of its handle, crank, whisk or ladle
                for (String gid : grabsOf(st)) if (hovered(st, gid)) { lockedTo = gid; softLock = true; lockStart = System.nanoTime(); break; }
            }
            // (letting go is handled every frame, so the hand never jumps)
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            com.handsonextras.HO.warn("[HOD-BAG] press failed: " + t);
        }
    }

    private static void onScroll(ScreenEvent.MouseScrolled.Pre e) {
        try {
            if (!kitchen(e) || openT < 0.5F || !inPanel(e.getMouseX(), e.getMouseY())) return;
            int pages = pages();
            int step = e.getScrollDelta() > 0 ? -1 : e.getScrollDelta() < 0 ? 1 : 0;
            int np = Math.max(0, Math.min(page + step, pages - 1));
            if (np != page) {
                page = np; popT = 0;
                StationView st = station();
                if (st != null) { bagSound(st, S_DIG, 0.45F, 1.25F); bagSound(st, S_RUSTLE, 0.7F, 1.3F); }
            }
            e.setCanceled(true);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            // ignore
        }
    }

    // ---------------------------------------------------------------- frame

    private static int slowSaid, perfSaid;
    private static long lapAt;
    private static final java.util.LinkedHashMap<String, Long> laps = new java.util.LinkedHashMap<>();
    private static final java.util.LinkedHashMap<String, Long> lapSum = new java.util.LinkedHashMap<>();
    private static long sumFrames, sumNs, sumStart;
    /** (timing) how long the part of the frame since the last lap took. */
    private static void lap(String what) { long n = System.nanoTime(); laps.merge(what, n - lapAt, Long::sum); lapAt = n; }
    private static String lapList(java.util.Map<String, Long> m, long div) {
        java.util.List<java.util.Map.Entry<String, Long>> es = new java.util.ArrayList<>(m.entrySet());
        es.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(5, es.size()); i++) b.append(i == 0 ? "" : ", ").append(es.get(i).getKey()).append(' ').append(String.format("%.2f", es.get(i).getValue() / (double) div / 1.0e6)).append(" ms");
        return b.toString();
    }
    /** Our part of drawing the station screen, timed: a frame of ours that takes long is said in the log (to find hitches). */
    private static void onRender(ScreenEvent.Render.Post e) {
        long t0 = System.nanoTime();
        laps.clear(); lapAt = t0;
        onRender0(e);
        try { Mastery.drawOver(e.getGuiGraphics(), Minecraft.getInstance(), e.getScreen()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (the Mastery panel over a station's close-up too)
        long tEnd = System.nanoTime();
        if (stationSeen != 0L && tEnd - stationSeen < 250_000_000L && !laps.isEmpty()) {   // (at a station: an average every 5 s, for finding lag)
            if (sumStart == 0L) sumStart = tEnd;
            sumFrames++; sumNs += tEnd - t0;
            for (java.util.Map.Entry<String, Long> en : laps.entrySet()) lapSum.merge(en.getKey(), en.getValue(), Long::sum);
            if (tEnd - sumStart > 5_000_000_000L) {
                if (perfSaid++ < 40) com.handsonextras.HO.debug("[HOD-PERF] " + sumFrames / 5 + " fps, ours " + String.format("%.2f", sumNs / (double) sumFrames / 1.0e6) + " ms a frame on average: " + lapList(lapSum, sumFrames));
                sumStart = tEnd; sumFrames = 0; sumNs = 0; lapSum.clear();
            }
        }
        long ms = (tEnd - t0) / 1_000_000L;
        if (ms >= 30 && slowSaid < 30) {
            slowSaid++;
            String at = "?";
            try { StationView sv = station(); Object b = sv == null ? null : behavior(sv); at = b == null ? "no station" : b.getClass().getSimpleName(); } catch (Throwable ignored) { }
            com.handsonextras.HO.warn("[HOD-SLOW] our part of the frame took " + ms + " ms (at " + at + "): " + lapList(laps, 1));
        }
    }
    private static void onRender0(ScreenEvent.Render.Post e) {
        try {
            Minecraft mc = Minecraft.getInstance();
            long win = mc.getWindow().getWindow();
            pourStillHere();                                           // left the board (or moved to the pot): its pour ends now
            if (!kitchen(e)) {
                if (hidden) {
                    GLFW.glfwSetInputMode(win, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
                    hidden = false;
                }
                return;
            }
            long now = System.nanoTime();
            float dt = last == 0 ? 0.016F : Math.min(0.1F, (now - last) / 1.0e9F);
            last = now;
            clock += dt;

            GuiGraphics g = e.getGuiGraphics();
            int mx = e.getMouseX(), my = e.getMouseY();
            guiW = g.guiWidth(); guiH = g.guiHeight(); mouseGX = mx; mouseGY = my;
            frameNo++;
            StationView st = station();
            try { BoardBowl.notAt(st); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }   // (a board you've left keeps no bowl in the air)
            if (st != null) {
                if (lastStation != null && lastStation != st) {
                    { Pop lp = pop; if (lp != null && lp.station != st) callOff(lp); }   // on to another station: the board's pour is over
                    clearStreams(lastStation);
                    try { hideNodes(lastStation, true); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                    preparedFor = null; bagVisible = false; bagOpen = false; openT = 0; bagShownOpen = false;
                }
                lastStation = st;
                {   // a bottle or bucket out (our 3D one in your hand): the item under the mouse isn't drawn too (with the bag off it's picked up from the strip, count and all)
                    boolean want = pop != null && pop.station == st;
                    if (want != popHidCarried) { try { st.setCarriedHidden(want); } catch (Throwable ignored) { } popHidCarried = want; }
                }
                try {
                    if (!com.handsonextras.Config.useBag()) { if (noBagFor != st) { hideNodes(st, true); noBagFor = st; } }   // (bag off in the config: Hands-On's own item strip instead)
                    else bag(g, mc, st, dt, mx, my);
                } catch (Throwable t) { com.handsonextras.HO.oops(t);
                    // a station without a bag
                }
            }

            lap("bag");
            boolean down = GLFW.glfwGetMouseButton(win, 0) == 1 || GLFW.glfwGetMouseButton(win, 1) == 1;

            if (!hidden || GLFW.glfwGetInputMode(win, GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_NORMAL) {
                GLFW.glfwSetInputMode(win, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);   // something showed it again
                hidden = true;
            }
            grip += ((down || AnvilHammer.held() ? 1.0F : 0.0F) - grip) * Math.min(1.0F, dt * 14.0F);

            if (st != null) BowlLook.wakeIdle(st);
            // (no more moving bowls out of the backpack by itself)
            boolean leftDown = GLFW.glfwGetMouseButton(win, 0) == 1;
            boolean justLet = false;
            if (lockedTo != null && (st == null || (softLock ? (!leftDown && System.nanoTime() - lockStart > 120_000_000L) : !ladleGrabbed(st, leftDown)))) {
                // let go: put the real cursor where the hand is, so nothing jumps
                if (softLock) returning = System.nanoTime();          // (its own mod moved it: the hand eases back to the mouse)
                else if (!Float.isNaN(handX)) {
                    double scale = mc.getWindow().getGuiScale();
                    putMouse(win, handX * scale, handY * scale);
                }
                lockedTo = null;
                justLet = !Float.isNaN(handX);
            }
            float tx = justLet ? handX : mx, ty = justLet ? handY : my;
            if (lockedTo != null && st != null) {
                float[] p = softLock ? gripPoint(st, lockedTo, g) : heldPoint(st, lockedTo, g);
                if (p != null) {
                    // stay on what it holds, but give a little toward the mouse so it never feels locked
                    tx = p[0]; ty = p[1];
                }
            }
            if (Float.isNaN(handX)) { handX = tx; handY = ty; }
            float k = lockedTo != null ? Math.min(1.0F, dt * 40.0F) : 1.0F;     // the mouse: no lag at all
            if (System.nanoTime() - returning < 300_000_000L) k = Math.min(1.0F, dt * 14.0F);   // back from a bottle
            handX += (tx - handX) * k;
            handY += (ty - handY) * k;
            if (lockedTo != null && !softLock) {
                // holding the ladle: the real mouse stays right under the hand (the ladle reads how far you move)
                double scale = mc.getWindow().getGuiScale();
                putMouse(win, handX * scale, handY * scale);
            }
            lap("hand");
            if (st != null) com.handsonextras.HO.hookReport();
            if (st != null) LiquidTick.tick(mc);               // (soup and board liquids: their pictures keep moving)
            boolean atBoard = st != null && mc.screen != null && mc.screen.getClass().getName().equals(FOCUS) && focusedSafe(st) && isBoard(st);
            if (atBoard) try {                                   // the secret egg (R with an egg over the board)
                float gw = g.guiWidth(), gh = g.guiHeight();
                BoardEgg.frame(st, mc, mx, my, gw, gh);
                BoardKelp.frame(st, mc, mx, my, gw, gh);                // (and the kelp: the same, with kelp)
                boolean kelpOn = BoardKelp.active();
                float sx0 = kelpOn ? BoardKelp.startX() : BoardEgg.startX(), sy0 = kelpOn ? BoardKelp.startY() : BoardEgg.startY();
                float[] eh = kelpOn ? BoardKelp.hand(sx0, sy0, gw, gh) : BoardEgg.active() ? BoardEgg.hand(sx0, sy0, gw, gh) : null;
                if (eh != null) {
                    handX = eh[0]; handY = eh[1]; grip = eh[2];
                    double scale = mc.getWindow().getGuiScale();          // your mouse stays put till it's over (no wandering off unseen)
                    putMouse(win, sx0 * scale, sy0 * scale);
                }
                BoardEgg.drawUnder(g, handX, handY, gh);
                BoardKelp.drawUnder(g, handX, handY, gh);
            } catch (Throwable t) { com.handsonextras.HO.oops(t); } else try { BoardEgg.away(); BoardKelp.away(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            lap("liquids/egg/kelp");
            boolean atStation = st != null && mc.screen != null && mc.screen.getClass().getName().equals(FOCUS);   // (not "focused": the stove never says so)
            if (!panSaid && st != null) { panSaid = true; com.handsonextras.HO.debug("[HOD-PAN] hand drawn at a station: focus=" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + " board=" + atBoard + " focused=" + focusedSafe(st)); }
            { String ps = (st == null ? "no station" : st.getClass().getSimpleName() + "/" + (behavior(st) == null ? "null" : behavior(st).getClass().getSimpleName())) + " screen=" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + " board=" + atBoard;
              if (!ps.equals(panWhere)) { panWhere = ps; com.handsonextras.HO.debug("[HOD-PAN] now: " + ps); } }
            if (atStation && !atBoard) try { PanSalt.frame(st, behavior(st), g, mc); } catch (Throwable t) { com.handsonextras.HO.oops(t); if (panErr++ < 3) { com.handsonextras.HO.debug("[HOD-PAN] failed: " + t); t.printStackTrace(System.out); } }   // the pan: a pinch of salt on done meat
            else try { PanSalt.away(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            lap("pan salt");
            if (atBoard) try { BoardStick.drawLeft(g, mc, st, dt); BoardStick.drawHeldUnder(g, mc, st, handX, handY); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // a stick in your left hand, food in your right
            if (atBoard) try { BoardSandwich.drawCrumbs(g); BoardSandwich.drawLeft(g, mc); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // the sandwich's finishing move (left hand)
            lap("stick/sandwich");
            float chopDY = 0.0F;                                  // (at the board: the knife in your hand, chopping with you)
            float[] knifeSh = null;
            float chopDX = 0.0F;
            if (atBoard) try { chopDY = KnifeTricks.armDY(g.guiHeight()); chopDX = KnifeTricks.armDX(g.guiHeight()); knifeSh = KnifeTricks.shoulder(handX + chopDX, handY + chopDY, g.guiWidth(), g.guiHeight(), dt); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            boolean chopHere = st != null && !atBoard && ChopBlock.isChop(st);
            if (chopHere) try { chopDY += ChopBlock.armDY(g.guiHeight()); float[] pin = ChopBlock.pin(handX, handY + chopDY, g.guiHeight()); chopDX += pin[0]; chopDY += pin[1]; ChopBlock.draw(g, mc, st, handX + chopDX, handY + chopDY); } catch (Throwable t) { com.handsonextras.HO.oops(t); if (chopErr++ < 3) com.handsonextras.HO.warn("[HOD-CHOP] draw: " + t); }
            else try { ChopBlock.away(); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            if (st != null) try { float[] ap = AnvilHammer.frame(g, mc, st, handX, handY); if (ap != null) { chopDX += ap[0]; chopDY += ap[1]; } } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (the anvil's hammer: your hand on its handle)
            lap("knife/chop block");
            boolean shSet = knifeSh != null && Float.isNaN(armShX);
            if (atBoard) try { KnifeTricks.drawHeld(g, mc, handX + chopDX, handY + chopDY); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (first: your fist closes over it)
            if (shSet) { armShX = knifeSh[0]; armShY = knifeSh[1]; }    // your arm turned so the knife lies along the cut line
            try { if (!popHands(g, mc, st, mx, my) && !corkHand(g, mc, st)) arm(g, mc, handX + chopDX, handY + chopDY); }
            finally { if (shSet) { armShX = Float.NaN; armShY = Float.NaN; } }
            if (atBoard) try { BoardStick.drawHeld(g, mc, st, handX, handY); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // food in your right
            lap("arm");
            handDrawnAt = System.nanoTime();
            cutHint(g, mc, handX, handY);
            if (lockedTo != null) dot(g, Math.round(handX), Math.round(handY));   // the dot stays on what you hold
            else dot(g, Math.round(handX), Math.round(handY));
            lap("cut hint/dot");
            drawHeldTooltip(g);
            if (atBoard) try { BoardEgg.drawOver(g, g.guiWidth(), g.guiHeight()); BoardKelp.drawOver(g, g.guiWidth(), g.guiHeight()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
            if (atBoard) try { BoardSlice.drawGui(g, mc); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (your left hand taking the fillet)
            if (atBoard) try { BoardHint.draw(g, mc, secretBusy()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // "Press R ..."
            lap("tooltip/slice/hints");
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            // never let the overlay break the screen
        }
    }

    // ---------------------------------------------------------------- hover names on top of the hand
    private static volatile long handDrawnAt;
    private static net.minecraft.client.gui.Font tipFont;
    private static net.minecraft.network.chat.Component tipOne;
    private static java.util.List<net.minecraft.network.chat.Component> tipMany;
    private static int tipX, tipY;
    private static boolean tipSaid;

    /** Called (TooltipOverHandMixin) when the station screen is about to draw a hover name: while the hand is being
     *  drawn, keep it to draw after the hand (true); otherwise let it draw as usual (false). */
    public static boolean holdTooltip(net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component one,
                                      java.util.List<net.minecraft.network.chat.Component> many, int x, int y) {
        if (System.nanoTime() - handDrawnAt > 150_000_000L) return false;
        tipFont = font; tipOne = one; tipMany = many; tipStack = null; tipLines = null; tipX = x; tipY = y;
        if (!tipSaid) { tipSaid = true; com.handsonextras.HO.debug("[HOD-HAND] hover names now drawn over the hand"); }
        return true;
    }

    private static net.minecraft.world.item.ItemStack tipStack;
    private static Object tipLines;
    /** (TooltipOverHandMixin) an item's tooltip (the recipe book's items): held back, drawn over the hand. */
    public static boolean holdTooltipItem(net.minecraft.client.gui.Font font, net.minecraft.world.item.ItemStack s, int x, int y) {
        if (System.nanoTime() - handDrawnAt > 150_000_000L) return false;
        tipFont = font; tipOne = null; tipMany = null; tipLines = null; tipStack = s; tipX = x; tipY = y;
        return true;
    }
    private static void drawHeldTooltip(GuiGraphics g) {
        if (tipFont == null) return;
        try {
            PoseStack ps = g.pose();
            ps.pushPose();
            ps.translate(0.0F, 0.0F, 600.0F);          // above the arm
            if (tipOne != null) g.renderTooltip(tipFont, tipOne, tipX, tipY);
            else if (tipMany != null) g.renderComponentTooltip(tipFont, tipMany, tipX, tipY);
            else if (tipStack != null) g.renderTooltip(tipFont, tipStack, tipX, tipY);
            ps.popPose();
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored);
        } finally { tipFont = null; tipOne = null; tipMany = null; tipStack = null; tipLines = null; }
    }

    /** What the pot takes: the same test as the mod's own food list (PotBehavior.usable), else anything edible. */
    private static final java.util.Map<net.minecraft.world.item.Item, Boolean> cookableKnown = new java.util.IdentityHashMap<>();
    private static StationView cookableFor;
    private static java.lang.reflect.Method stationUsable;
    private static boolean stationUsableTried;
    private static long cookableAt, cookFrame = -1;
    private static int cookBudget;
    private static final java.util.Map<net.minecraft.world.item.Item, Long> cookableWhen = new java.util.IdentityHashMap<>();
    private static StationView bowlFor; private static boolean bowlWanted;
    /** The pot and the cutting board serve into bowls. */
    private static boolean isBoard(StationView st) {
        try { return behavior(st).getClass().getSimpleName().startsWith("Board"); } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }
    private static int newBudget; private static long newFrame = -1; private static boolean cookPending;
    /** (the bag's list) like cookable, but an item not checked yet waits its turn (a few a frame): null for now.
     *  (Checking everything you carry the moment the bag opened was a 40 ms hitch.) */
    private static Boolean cookableSoon(StationView st, ItemStack s) {
        if (st == cookableFor && !cookableKnown.containsKey(s.getItem())) {
            if (frameNo != newFrame) { newFrame = frameNo; newBudget = 8; }
            if (newBudget <= 0) { cookPending = true; return null; }
            newBudget--;
        }
        return cookable(st, s);
    }
    private static boolean cookable(StationView st, ItemStack s) {
        if (st != cookableFor) { cookableKnown.clear(); cookableWhen.clear(); cookableFor = st; stationUsable = null; stationUsableTried = false; }
        long nowC = System.nanoTime();                          // what a station takes changes (a bowl once the soup's done): rechecked, a few a frame
        if (frameNo != cookFrame) { cookFrame = frameNo; cookBudget = 3; }
        net.minecraft.world.item.Item itC = s.getItem();
        Long when = cookableWhen.get(itC);
        if (when != null && nowC - when > 1_500_000_000L && cookBudget > 0) {   // (stale: checked again, but never everything at once: that was the lag)
            cookBudget--;
            cookableKnown.put(itC, cookableNow(st, s)); cookableWhen.put(itC, nowC);
        }
        net.minecraft.world.item.Item item = s.getItem();
        Boolean known = cookableKnown.get(item);
        if (known == null) { known = cookableNow(st, s); cookableKnown.put(item, known); cookableWhen.put(item, nowC); }
        return known;
    }
    /** Food only: the station's own ingredient test (pot, board, kettle, keg, oven have one: usable(st, stack));
     *  stations without one take what the pot's recipes use, or anything you can eat. Never gear. */
    /** The station's camera has stopped moving (checked by where the middle and side of the screen look into the scene,
     *  frame to frame): only then is the bag shown, so it never zooms with the camera flying in or out. */
    private static StationView stillFor;
    private static float stillA = Float.NaN, stillB = Float.NaN, stillC = Float.NaN, stillD = Float.NaN;
    private static int stillFrames;
    // ---- this frame's camera, worked out from where the screen looks into the scene (three rays, each through two
    // heights): then any scene point's place on the screen is plain arithmetic, never a search that can fail or lag.
    private static final Vector3f camE = new Vector3f(), camF = new Vector3f(), camR = new Vector3f(), camU = new Vector3f();
    private static float rayLo = -16.0F, rayHi = 16.0F;
    private static Vector3f rayDir(StationView st, float a, float b, Vector3f from) {
        Optional<Vector3f> lo = st.screenOn(a, b, rayLo), hi = st.screenOn(a, b, rayHi);
        if (lo.isEmpty() || hi.isEmpty()) return null;
        Vector3f d = new Vector3f(hi.get()).sub(lo.get());
        if (d.lengthSquared() < 1e-6F) return null;
        from.set(lo.get());
        return d;
    }
    private static StationView camFor;
    private static boolean camHave;
    private static final float[][] PLANES = {{6.0F, 10.0F}, {4.0F, 12.0F}, {8.0F, 16.0F}, {0.0F, 8.0F}, {0.0F, 16.0F}, {12.0F, 20.0F}, {-8.0F, 24.0F}, {16.0F, 28.0F}, {-16.0F, 16.0F}};
    /** This frame's camera; if it can't be read this frame, the last one read at this station (it barely moves). */
    private static boolean camFrom(StationView st) {
        if (camFor != st) { camFor = st; camHave = false; }
        for (float[] pl : PLANES) {
            rayLo = pl[0]; rayHi = pl[1];
            if (camTry(st)) { camHave = true; return true; }
        }
        return camHave;
    }
    private static boolean camTry(StationView st) {
        try {
            Vector3f p0 = new Vector3f(), p1 = new Vector3f(), p2 = new Vector3f();
            Vector3f d0 = rayDir(st, 0.5F, 0.5F, p0), d1 = rayDir(st, 0.7F, 0.5F, p1), d2 = rayDir(st, 0.5F, 0.7F, p2);
            if (d0 == null || d1 == null || d2 == null) return false;
            // the eye: where the middle ray and the right one come closest
            Vector3f w = new Vector3f(p0).sub(p1);
            float a = d0.dot(d0), b = d0.dot(d1), c = d1.dot(d1), d = d0.dot(w), e = d1.dot(w);
            float den = a * c - b * b;
            if (Math.abs(den) < 1e-9F) return false;
            float s0 = (b * e - c * d) / den;
            camE.set(d0).mul(s0).add(p0);
            // the rays pointing away from the eye, each scaled so its step along the middle one is 1
            Vector3f f = new Vector3f(d0).normalize();
            if (new Vector3f(p0).sub(camE).dot(f) < 0.0F) { f.negate(); }
            camF.set(f);
            Vector3f r = new Vector3f(d1); if (r.dot(f) < 0.0F) r.negate(); r.div(r.dot(f)); camR.set(r).sub(f).mul(2.0F);   // (sampled at x = 0.7: x2 to stand for 0.9)
            Vector3f u = new Vector3f(d2); if (u.dot(f) < 0.0F) u.negate(); u.div(u.dot(f)); camU.set(u).sub(f).mul(2.0F);
            return camR.lengthSquared() > 1e-8F && camU.lengthSquared() > 1e-8F;
        } catch (Throwable t) { return false; }
    }
    /** Where the scene point p is on the screen (gui pixels), by this frame's camera. */
    private static float[] project(Vector3f p, float gw, float gh) {
        Vector3f d = new Vector3f(p).sub(camE);
        // d = k (F + x R + y U): solved by Cramer's rule
        float a1 = camF.x, b1 = camR.x, c1 = camU.x, a2 = camF.y, b2 = camR.y, c2 = camU.y, a3 = camF.z, b3 = camR.z, c3 = camU.z;
        float det = a1 * (b2 * c3 - b3 * c2) - b1 * (a2 * c3 - a3 * c2) + c1 * (a2 * b3 - a3 * b2);
        if (Math.abs(det) < 1e-9F) return null;
        float k  = (d.x * (b2 * c3 - b3 * c2) - b1 * (d.y * c3 - d.z * c2) + c1 * (d.y * b3 - d.z * b2)) / det;
        float kx = (a1 * (d.y * c3 - d.z * c2) - d.x * (a2 * c3 - a3 * c2) + c1 * (a2 * d.z - a3 * d.y)) / det;
        float ky = (a1 * (b2 * d.z - b3 * d.y) - b1 * (a2 * d.z - a3 * d.y) + d.x * (a2 * b3 - a3 * b2)) / det;
        if (k <= 1e-4F) return null;                      // (behind the camera)
        return new float[]{(0.5F + 0.4F * kx / k) * gw, (0.5F + 0.4F * ky / k) * gh};
    }
    /** The brewing stand turns its scene to you: its bag is held at one place on the screen (left, as elsewhere).
     *  {where it stands now x, y, z, where the scene put it x, y, z}. */
    private static float[] brewPin(StationView st, NodeView bag) {
        try {
            if (!vanilla(st) || !behavior(st).getClass().getSimpleName().contains("Brewing")) return null;
            Object tr = bag.getClass().getMethod("definition").invoke(bag);
            tr = tr.getClass().getMethod("transform").invoke(tr);
            Object p = tr.getClass().getMethod("pos").invoke(tr);
            float bx = (Float) p.getClass().getMethod("x").invoke(p), by = (Float) p.getClass().getMethod("y").invoke(p), bz = (Float) p.getClass().getMethod("z").invoke(p);
            Optional<Vector3f> q = st.screenOn(0.18F, 0.46F, by);
            if (q.isEmpty()) return null;
            return new float[]{q.get().x, by, q.get().z, bx, by, bz};
        } catch (Throwable t) { return null; }
    }
    // ---- each station's bag, set up once by you and kept for good (config/handsonextras_bag_fixed.txt: one line per
    // station: size, then where it stands). The first time you're at a station, once its camera has stopped, a small
    // panel lets you click where the bag goes and make it bigger or smaller; Done keeps it. No resizing after that.
    private static final String FRESH_VERSION = "1.0.4";   // (raise it to make everyone set their bags up again)
    private static final java.io.File FIXED_FILE = new java.io.File("config", "handsonextras_bag_fixed.txt");
    private static java.util.Map<String, float[]> fixedBags;
    private static StationView setupFor, setupWait;
    private static long setupSince;
    private static boolean resetWas, dragging;
    private static float grabDA, grabDB;   // (where on the bag you took hold of it)
    private static void writeFixed() {
        try {
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, float[]> e : fixedBags.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()[0]).append(',').append(e.getValue()[1]).append(',').append(e.getValue()[2]).append(',').append(e.getValue()[3]).append('\n');
            final String text = sb.toString();
            if (fixedJob != null) fixedJob.cancel(false);
            fixedJob = DISK.schedule(() -> {
                try { FIXED_FILE.getParentFile().mkdirs(); java.nio.file.Files.writeString(FIXED_FILE.toPath(), text); }
                catch (Throwable t) { com.handsonextras.HO.oops(t); }
            }, 300, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static float setupScale = 1.0F, setupA = Float.NaN, setupB = Float.NaN, setupDX, setupDZ;
    private static int SW = 250;
    private static final int SH = 86;
    private static final java.util.Map<StationView, String> KEYS = new java.util.WeakHashMap<>();
    private static String stationKey(StationView st) {
        String k = KEYS.get(st);
        if (k == null) { k = stationKey0(st); KEYS.put(st, k); }   // (looked up once per station: asked many times a frame)
        return k;
    }
    private static String stationKey0(StationView st) {
        try { Object ty = StationView.class.getMethod("type").invoke(st); return String.valueOf(ty.getClass().getMethod("id").invoke(ty)) + "@" + ty.getClass().getMethod("scene").invoke(ty); } catch (Throwable t) { return "?"; }
    }
    private static float[] savedBag(StationView st) {
        if (fixedBags == null) {
            fixedBags = new java.util.HashMap<>();
            try {   // a fresh install (or this version, the first time): every station's bag starts unset, to be set up once
                java.io.File fresh = new java.io.File("config", "handsonextras_bag_fresh.txt");
                String v = fresh.exists() ? java.nio.file.Files.readString(fresh.toPath()).trim() : "";
                if (!v.equals(FRESH_VERSION)) {
                    if (FIXED_FILE.exists()) FIXED_FILE.delete();
                    fresh.getParentFile().mkdirs();
                    java.nio.file.Files.writeString(fresh.toPath(), FRESH_VERSION);
                    com.handsonextras.HO.warn("[HOD-BAG] fresh start: every station's bag is set up again");
                }
            } catch (Throwable ignored) { }
            try {
                if (FIXED_FILE.exists())
                    for (String line : java.nio.file.Files.readAllLines(FIXED_FILE.toPath())) {
                        int i = line.lastIndexOf('=');
                        if (i <= 0) continue;
                        String[] w = line.substring(i + 1).trim().split(",");
                        if (w.length != 4) continue;   // (scale, screen x, screen y, distance from the camera)
                        try { fixedBags.put(line.substring(0, i), new float[]{Float.parseFloat(w[0]), Float.parseFloat(w[1]), Float.parseFloat(w[2]), Float.parseFloat(w[3])}); } catch (Throwable ignored) { }
                    }
            } catch (Throwable ignored) { }
        }
        return st == null ? null : fixedBags.get(stationKey(st));
    }
    private static boolean turns(StationView st) {
        try { return vanilla(st) && behavior(st).getClass().getSimpleName().contains("Brewing"); } catch (Throwable t) { return false; }
    }
    private static float baseY(NodeView bag) {
        try {
            Object tr = bag.getClass().getMethod("definition").invoke(bag);
            tr = tr.getClass().getMethod("transform").invoke(tr);
            Object p = tr.getClass().getMethod("pos").invoke(tr);
            return (Float) p.getClass().getMethod("y").invoke(p);
        } catch (Throwable t) { return Float.NaN; }
    }
    /** How far the bag is moved from where its scene has it: {dx, dz}. */
    private static float[] bagOffset(StationView st, NodeView bag) {
        float[] saved = savedBag(st);
        boolean turning = turns(st);
        float a = Float.NaN, b = Float.NaN;
        if (saved != null) { if (!turning) return new float[]{saved[1], saved[2]}; a = saved[1]; b = saved[2]; }
        else if (setupFor == st) { if (!turning) return new float[]{setupDX, setupDZ}; a = setupA; b = setupB; }
        if (turning) {
            // (the brewing stand turns its scene to you: its bag is kept at a place on the screen)
            float[] pin = (setupFor == st || savedBag(st) != null) ? null : brewPin(st, bag);   // (a set-up bag is where you put it: the screen goes on its real mouth)
            if (Float.isNaN(a) && pin != null) return new float[]{pin[0] - pin[3], pin[2] - pin[5]};
            if (!Float.isNaN(a)) try {
                float by = baseY(bag);
                Optional<Vector3f> q = st.screenOn(a, b, by);
                if (pin != null && q.isPresent()) return new float[]{q.get().x - pin[3], q.get().z - pin[5]};
            } catch (Throwable ignored) { }
        }
        return new float[]{0.0F, 0.0F};
    }
    // ---- the locked bag: a spot on the screen, a distance from the camera and a scale, the same at every station
    // (it moves with the camera, so it never zooms; the cutting board's, once set, is where every other one starts)
    private static float[] lockNow, lastLook;
    private static float[] basePos(NodeView bag) {
        try {
            Object tr = bag.getClass().getMethod("definition").invoke(bag);
            tr = tr.getClass().getMethod("transform").invoke(tr);
            Object p = tr.getClass().getMethod("pos").invoke(tr);
            return new float[]{(Float) p.getClass().getMethod("x").invoke(p), (Float) p.getClass().getMethod("y").invoke(p), (Float) p.getClass().getMethod("z").invoke(p)};
        } catch (Throwable t) { return null; }
    }
    private static float[] boardLock() {
        savedBag(null);
        for (java.util.Map.Entry<String, float[]> e : fixedBags.entrySet()) if (e.getKey().contains("cutting_board")) return e.getValue();
        return null;
    }
    private static float[] setupLock;                       // {scale, a, b, depth} while setting up
    private static void startSetup(StationView st) {
        setupFor = st; setupScale = 1.0F; setupA = Float.NaN; setupB = Float.NaN; setupDX = 0.0F; setupDZ = 0.0F;
        setupLock = null;
        float[] board = boardLock();
        if (board != null) setupLock = board.clone();
        else if (lastLook != null) setupLock = lastLook.clone();
        else setupLock = new float[]{0.4F, 0.2F, 0.45F, 24.0F};   // (nothing measured yet: left of the middle, a little way off)
        com.handsonextras.HO.warn("[HOD-BAG] setup panel shown for " + stationKey(st));
    }
    private static int[] setupBox(float gw) { int x = (int) (gw / 2) - SW / 2, y = 8; return new int[]{x, y}; }
    private static void setupClick(StationView st, double x, double y) { setupClick(st, x, y, false); }
    private static void setupClick(StationView st, double x, double y, boolean moving) {
        try {
            float gw = guiW, gh = guiH;
            int[] p = setupBox(gw);
            int bx = p[0], by = p[1];
            if (!moving && x >= bx && x < bx + SW && y >= by && y < by + SH) {
                int ry = by + SH - 22;
                if (y >= ry && y < ry + 16) {
                    if (x >= bx + 8 && x < bx + 38) { setupScale = Math.max(0.2F, setupScale / 1.1F); if (setupLock != null) setupLock[0] /= 1.1F; }            // -
                    else if (x >= bx + 44 && x < bx + 74) { setupScale = Math.min(5.0F, setupScale * 1.1F); if (setupLock != null) setupLock[0] *= 1.1F; }       // +
                    else if (x >= bx + 80 && x < bx + 150) { bagOpen = !bagOpen; }                              // Open / Close
                    else if (x >= bx + SW - 70 && x < bx + SW - 8) {                                            // Done
                        if (setupLock == null) return;
                        float[] keep = setupLock.clone();
                        fixedBags.put(stationKey(st), keep);
                        try {
                            FIXED_FILE.getParentFile().mkdirs();
                            StringBuilder sb = new StringBuilder();
                            for (java.util.Map.Entry<String, float[]> e : fixedBags.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()[0]).append(',').append(e.getValue()[1]).append(',').append(e.getValue()[2]).append(',').append(e.getValue()[3]).append('\n');
                            java.nio.file.Files.writeString(FIXED_FILE.toPath(), sb.toString());
                        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
                        setupFor = null;
                        bagOpen = false;   // (closed when you're done: it doesn't spill its items open)
                    }
                }
                return;
            }
            // on the bag: it's picked up where you took hold of it and follows the mouse while it's held (dragged);
            // a click anywhere else does nothing (it used to jump there)
            NodeView bag = node(st, "bag");
            if (bag == null) return;
            if (setupLock != null) {
                if (!moving) {
                    float fx = setupLock[1] * gw, fy = setupLock[2] * gh;           // its foot on the screen
                    float mx2 = bagSX, my2 = bagSY;                                   // its mouth
                    float len = (float) Math.hypot(mx2 - fx, my2 - fy);
                    float r = Math.max(24.0F, len * 0.75F);
                    float vx = mx2 - fx, vy = my2 - fy, l2 = vx * vx + vy * vy;
                    float tt = l2 < 1e-3F ? 0.0F : Math.max(0.0F, Math.min(1.0F, (float) (((x - fx) * vx + (y - fy) * vy) / l2)));
                    float d = (float) Math.hypot(x - (fx + vx * tt), y - (fy + vy * tt));
                    if (d > r) { dragging = false; return; }                          // (not on the bag)
                    grabDA = setupLock[1] - (float) (x / gw); grabDB = setupLock[2] - (float) (y / gh);
                    dragging = true;
                    return;
                }
                setupLock[1] = (float) (x / gw) + grabDA; setupLock[2] = (float) (y / gh) + grabDB;
                return;
            }
            dragging = true;
            float a = (float) (x / gw), b = (float) (y / gh);
            if (turns(st)) { setupA = a; setupB = b; return; }
            Object tr = bag.getClass().getMethod("definition").invoke(bag);
            tr = tr.getClass().getMethod("transform").invoke(tr);
            Object pos = tr.getClass().getMethod("pos").invoke(tr);
            float px = (Float) pos.getClass().getMethod("x").invoke(pos), py = (Float) pos.getClass().getMethod("y").invoke(pos), pz = (Float) pos.getClass().getMethod("z").invoke(pos);
            Optional<Vector3f> q = st.screenOn(a, b, py);
            if (q.isPresent()) { setupDX = q.get().x - px; setupDZ = q.get().z - pz; }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    private static void drawSetup(GuiGraphics g, Minecraft mc) {
        try {
            {   Font fw = mc.font;
                String k2; try { k2 = Keys.BAGSET.getTranslatedKeyMessage().getString(); } catch (Throwable ex) { k2 = "B"; }
                int w = 0;
                for (String l : new String[]{Tr.t("bag.setup"), Tr.t("bag.drag"), Tr.t("bag.size"), Tr.t("bag.done", k2)})
                    w = Math.max(w, fw.width(l));
                SW = Math.max(290, w + 16); }
            int[] p = setupBox(guiW);
            int x = p[0], y = p[1];
            g.fill(x, y, x + SW, y + SH, 0xE0201A14);
            g.fill(x, y, x + SW, y + 1, 0xFFC8A060); g.fill(x, y + SH - 1, x + SW, y + SH, 0xFFC8A060);
            g.fill(x, y, x + 1, y + SH, 0xFFC8A060); g.fill(x + SW - 1, y, x + SW, y + SH, 0xFFC8A060);
            Font font = mc.font;
            g.drawString(font, Tr.t("bag.setup"), x + 8, y + 6, 0xFFFFE0A0, false);
            String k; try { k = Keys.BAGSET.getTranslatedKeyMessage().getString(); } catch (Throwable ex) { k = "B"; }
                        g.drawString(font, Tr.t("bag.drag"), x + 8, y + 19, 0xFFE0E0E0, false);
                        g.drawString(font, Tr.t("bag.size"), x + 8, y + 31, 0xFFE0E0E0, false);
                        g.drawString(font, Tr.t("bag.done", k), x + 8, y + 43, 0xFFFFC060, false);
            g.drawString(font, Tr.t("bag.size_pct", Math.round(setupScale * 100)), x + 156, y + SH - 18, 0xFFFFE0A0, false);
            int ry = y + SH - 22;
            String[] lab = {"-", "+", bagOpen ? Tr.t("bag.close") : Tr.t("bag.open"), Tr.t("settings.done")};
            int[][] bx = {{x + 8, x + 38}, {x + 44, x + 74}, {x + 80, x + 150}, {x + SW - 70, x + SW - 8}};
            for (int i = 0; i < 4; i++) {
                g.fill(bx[i][0], ry, bx[i][1], ry + 16, 0xFF5A4630);
                g.fill(bx[i][0] + 1, ry + 1, bx[i][1] - 1, ry + 15, 0xFF8A6C48);
                int w = font.width(lab[i]);
                g.drawString(font, lab[i], (bx[i][0] + bx[i][1]) / 2 - w / 2, ry + 4, 0xFFFFFFFF, false);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** The camera has stopped: the bag's foot has stayed put on the screen for a dozen frames. */
    private static StationView settledFor;
    private static float settledX = Float.NaN, settledY = Float.NaN;
    private static int settledFrames;
    private static boolean settled(StationView st, float[] foot) {
        if (foot == null) return false;
        if (settledFor != st) { settledFor = st; settledFrames = 0; settledX = Float.NaN; }
        boolean same = !Float.isNaN(settledX) && Math.abs(foot[0] - settledX) < 0.5F && Math.abs(foot[1] - settledY) < 0.5F;
        settledX = foot[0]; settledY = foot[1];
        settledFrames = same ? settledFrames + 1 : 0;
        return settledFrames >= 12;
    }
    /** Hands On Vanilla's furnaces (furnace, smoker, blast furnace): a smaller bag, down in the corner. */
    private static float smallBag(StationView st) {
        try { return vanilla(st) && behavior(st).getClass().getSimpleName().contains("Furnace") ? 0.7F : 1.0F; } catch (Throwable t) { return 1.0F; }
    }
    /** A Hands On Vanilla station (crafting table, furnace...): the bag holds everything, not just food. */
    static boolean vanilla(StationView st) {
        try { return behavior(st).getClass().getName().startsWith("com.pockyl.handson_vanilla"); } catch (Throwable t) { return false; }
    }
    private static boolean cookableNow(StationView st, ItemStack s) {
        if (vanilla(st)) return true;
        try {                                                             // the chopping block: only logs it can split, planks and axes
            if (behavior(st) instanceof ChopBlock.Behavior) {
                if (com.handsonextras.station.ChopStation.planksFor(s) != null || com.handsonextras.station.ChopStation.isAxeItem(s)) return true;
                net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem());
                return id != null && id.getPath().endsWith("planks");
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        try {
            net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem());
            String p = id == null ? "" : id.getPath();
            if ((p.contains("knife") || p.contains("cleaver")) && !com.handsonextras.KnifeWear.isKnife(s)) return false;   // (knife blocks, racks...: only Farmer's Delight's knives)
        } catch (Throwable ignored) { }
        try {
            if (!stationUsableTried) {
                stationUsableTried = true;
                Object beh = behavior(st);
                for (Class<?> c = beh.getClass(); c != null && stationUsable == null; c = c.getSuperclass()) {
                    for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                        Class<?>[] ps = m.getParameterTypes();
                        if (m.getName().equals("usable") && ps.length == 2 && ps[0] == StationView.class && ps[1] == ItemStack.class) {
                            m.setAccessible(true); stationUsable = m; break;
                        }
                    }
                }
            }
            if (stationUsable == null) {                                     // not a kitchen station (no ingredient test of its own, not Hands-On Delight's, not the chopping block): the bag shows everything
                Object beh0 = behavior(st);
                if (beh0 != null && !(beh0 instanceof ChopBlock.Behavior) && !beh0.getClass().getName().startsWith("com.pockyl.handson_delight") && !beh0.getClass().getName().startsWith("com.pockyl.handson_letsdo")) return true;
            }
            if (stationUsable != null) {
                Object beh = java.lang.reflect.Modifier.isStatic(stationUsable.getModifiers()) ? null : behavior(st);
                if ((Boolean) stationUsable.invoke(beh, st, s)) return true;
                if (behavior(st) instanceof ChopBlock.Behavior) return false;   // the chopping block: wood only
                if (com.handsonextras.Recipes.food(s)) return true;                // (in any food mod's recipe: it's food)
                return false;                                                     // (a cooking station: only what's in a recipe)
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        try {
            if (usable == null) {
                usable = Class.forName("com.pockyl.handson_delight.client.PotBehavior")
                        .getDeclaredMethod("usable", StationView.class, ItemStack.class);
                usable.setAccessible(true);
            }
            if ((Boolean) usable.invoke(null, st, s)) return true;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (com.handsonextras.Recipes.food(s)) return true;
        return false;                                                     // (a cooking station: only what's in a recipe)
    }

    /** The real click point: a small dot at the fingertip, always on top. */
    private static void dot(GuiGraphics g, int x, int y) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 800.0F);
        g.fill(x - 2, y - 1, x + 3, y + 2, 0xCC1A1A1A);
        g.fill(x - 1, y - 2, x + 2, y + 3, 0xCC1A1A1A);
        g.fill(x - 1, y - 1, x + 2, y + 2, 0xFFFFFFFF);
        ps.popPose();
    }

    /** Replaces StationView.cursorOn(...) in PotBehavior.moveSpoon(): the ladle follows how far the mouse MOVES
     *  (not where the real mouse is), starting from where the ladle already is. Past the pot's edge it slides along
     *  the edge and comes back the moment you move back: no dead zone, no invisible wall. The real mouse is kept
     *  under your hand meanwhile (see render), so it can't wander off over the book. */
    public static Optional<Vector3f> spoonCursor(StationView st, float y) { return spoonCursor(st, y, "pot", Float.NaN); }

    /** The same for a pot whose ladle moves in another node's space with a fixed reach (Gensokyo Delight: "body", 3). */
    public static Optional<Vector3f> spoonCursor(StationView st, float y, String potNode, float fixedReach) {
        Optional<Vector3f> r = st.cursorOn(y);
        try {
            Object beh = behavior(st);
            // (only Hands-On Delight's own pots, and Gensokyo's: another mod's pot built on them (Let's Do's, say) has
            // its own pot node and ladle reach, and our follow pushed its ladle to the rim and kept it there: it moves
            // its ladle its own way)
            String bn = beh == null ? "" : beh.getClass().getName();
            if (Float.isNaN(fixedReach) && !bn.startsWith("com.pockyl.handson_delight.")) return r;
            NodeView pot = node(st, potNode);
            if (pot == null) return r;
            Matrix4fc pm = pot.sceneMatrix();
            Vector3f o = pm.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
            Vector3f ax = pm.transformPosition(new Vector3f(1.0F, 0.0F, 0.0F));
            Vector3f az = pm.transformPosition(new Vector3f(0.0F, 0.0F, 1.0F));
            {   float sx = (float) Math.hypot(ax.x - o.x, ax.z - o.z), sz = (float) Math.hypot(az.x - o.x, az.z - o.z);
                if (Math.abs(sx - 1.0F) > 0.05F || Math.abs(sz - 1.0F) > 0.05F) return r; }   // (a pot drawn bigger or smaller: its ladle's numbers aren't in our units)
            float a11 = ax.x - o.x, a12 = az.x - o.x, a21 = ax.z - o.z, a22 = az.z - o.z;
            float det = a11 * a22 - a12 * a21;
            if (Math.abs(det) < 1e-8F) return r;
            float reach = Float.isNaN(fixedReach) ? getF(beh, "spoonReach") : fixedReach;
            double[] m = rawMouse();
            long now = System.nanoTime();
            if (now - lastSpoon > 200_000_000L || m == null) {   // a new grab: start exactly where the ladle is
                vLX = getF(beh, "tipX"); vLZ = getF(beh, "tipZ");
                if (m != null) { lastRawX = m[0]; lastRawY = m[1]; }
            }
            lastSpoon = now;
            if (m != null && Math.abs(m[0] - lastRawX) < 0.75 && Math.abs(m[1] - lastRawY) < 0.75) { m[0] = lastRawX; m[1] = lastRawY; }   // less than a pixel: not a move
            if (m != null && (m[0] != lastRawX || m[1] != lastRawY) && guiW > 0 && guiH > 0) {
                double sc = Minecraft.getInstance().getWindow().getGuiScale();
                float fx0 = (float) (lastRawX / sc / guiW), fy0 = (float) (lastRawY / sc / guiH);
                float fx1 = (float) (m[0] / sc / guiW), fy1 = (float) (m[1] / sc / guiH);
                Optional<Vector3f> p0 = st.screenOn(fx0, fy0, y), p1 = st.screenOn(fx1, fy1, y);
                if (p0.isPresent() && p1.isPresent()) {
                    float sx = p1.get().x - p0.get().x, sz = p1.get().z - p0.get().z;
                    vLX += (sx * a22 - a12 * sz) / det;
                    vLZ += (a11 * sz - a21 * sx) / det;
                }
            }
            if (m != null) { lastRawX = m[0]; lastRawY = m[1]; }
            float d = (float) Math.hypot(vLX, vLZ);
            if (d > reach && d > 1e-5F) { vLX *= reach / d; vLZ *= reach / d; }   // slide along the edge
            Vector3f out = pm.transformPosition(new Vector3f(vLX, 0.0F, vLZ));
            out.y = r.isPresent() ? r.get().y : y;
            return Optional.of(out);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!loggedSpoon) { loggedSpoon = true; com.handsonextras.HO.warn("[HOD-HAND] spoon follow failed: " + t); }
            return r;
        }
    }

    private static float vLX, vLZ;
    private static double lastRawX, lastRawY;
    private static boolean loggedSpoon;

    private static float getF(Object o, String name) throws Exception {
        return behField(o, name).getFloat(o);
    }

    // ---------------------------------------------------------------- the real mouse (Minecraft's MouseHandler)
    private static java.lang.reflect.Field fMouse, fXpos, fYpos;

    private static Object mouseHandler() throws Exception {
        if (fMouse == null) fMouse = field(Minecraft.class, "f_91067_", "mouseHandler", null);
        return fMouse.get(Minecraft.getInstance());
    }

    private static java.lang.reflect.Field field(Class<?> c, String srg, String name, Class<?> type) throws Exception {
        for (String n : new String[]{srg, name}) {
            try { java.lang.reflect.Field f = c.getDeclaredField(n); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(srg);
    }

    /** The real mouse position in window pixels, straight from GLFW (always current, even right after a warp). */
    private static double[] rawMouse() {
        try {
            long win = Minecraft.getInstance().getWindow().getWindow();
            double[] x = new double[1], y = new double[1];
            GLFW.glfwGetCursorPos(win, x, y);
            return new double[]{x[0], y[0]};
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return null;
        }
    }

    private static boolean mhFields() {
        if (fXpos != null) return true;
        try {
            Object mh = mouseHandler();
            fXpos = field(mh.getClass(), "f_91507_", "xpos", null);
            fYpos = field(mh.getClass(), "f_91508_", "ypos", null);
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!loggedSpoon) { loggedSpoon = true; com.handsonextras.HO.debug("[HOD-HAND] mouse fields: " + t); }
            return false;
        }
    }

    /** Moves the real (hidden) mouse, and tells Minecraft at once so nothing reads a stale position. */
    private static void putMouse(long win, double x, double y) {
        x = Math.round(x); y = Math.round(y);           // the OS only places the mouse on whole pixels
        GLFW.glfwSetCursorPos(win, x, y);
        // where it really landed (display scaling can put it a pixel off): measure movement from THERE,
        // or that pixel counts as a move every single frame and the ladle / bottle creeps on its own
        double[] got = rawMouse();
        if (got != null) { x = got[0]; y = got[1]; }
        try {
            if (mhFields()) { Object mh = mouseHandler(); fXpos.setDouble(mh, x); fYpos.setDouble(mh, y); }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        lastRawX = x; lastRawY = y;
        placedRawX = x; placedRawY = y;
    }
    private static double placedRawX, placedRawY;

    // ---- the bag's angle, the same on every Diegesis version: a node's turn (its scene "rotation" and what we add)
    // is put together from its three angles in an order that isn't the same in every Diegesis, and with the bag
    // turned right round (about 200 degrees) one order tips it back (1.20.1: you see its side) and the other toward
    // you (1.21.1: you see into it). So the angles we give are worked out, for whichever Diegesis this is, to land
    // the bag tipped toward you as on 1.21.1.
    private static java.lang.reflect.Method mToQ;
    private static NodeView turnFor;
    private static float[] defRot, lastW;
    private static boolean solvedOnce;
    private static float[] sameTurn(NodeView bag, float tx, float ty, float tz) {
        float[] plain = {tx, ty, tz};
        try {
            if (turnFor != bag) {
                turnFor = bag; lastW = null; defRot = null; solvedOnce = false;
                Object tr = bag.getClass().getMethod("definition").invoke(bag);
                tr = tr.getClass().getMethod("transform").invoke(tr);
                Object r = tr.getClass().getMethod("rotation").invoke(tr);
                defRot = new float[]{(Float) r.getClass().getMethod("x").invoke(r), (Float) r.getClass().getMethod("y").invoke(r), (Float) r.getClass().getMethod("z").invoke(r)};
            }
            if (defRot == null) return plain;
            if (lastW != null && tx == 0.0F && ty == 0.0F && tz == 0.0F && solvedOnce) return lastW;   // (worked out once per station)
            float[] want = qmul(yxz(tx, ty, tz), xyz(defRot[0], defRot[1], defRot[2]));   // (its tip toward you, whichever way it's turned: how it looks on 1.21.1)
            float[] need = qmul(want, qinv(theirs(defRot[0], defRot[1], defRot[2])));   // what our part has to be, given theirs of the scene's
            float[] w = lastW != null ? lastW.clone() : plain.clone();
            for (int it = 0; it < 12; it++) {                                            // (a few Newton steps, from last frame's answer)
                float[] q = align(theirs(w[0], w[1], w[2]), need);
                float err = 0; for (int i = 0; i < 4; i++) err += (q[i] - need[i]) * (q[i] - need[i]);
                if (err < 1e-10F) break;
                float[][] J = new float[4][3];
                for (int k = 0; k < 3; k++) {
                    float[] w2 = w.clone(); w2[k] += 0.05F;
                    float[] q2 = align(theirs(w2[0], w2[1], w2[2]), need);
                    for (int i = 0; i < 4; i++) J[i][k] = (q2[i] - q[i]) / 0.05F;
                }
                float[][] A = new float[3][3]; float[] bb = new float[3];
                for (int r = 0; r < 3; r++) { for (int c = 0; c < 3; c++) for (int i = 0; i < 4; i++) A[r][c] += J[i][r] * J[i][c]; for (int i = 0; i < 4; i++) bb[r] += J[i][r] * (need[i] - q[i]); }
                float[] d = solve3(A, bb);
                if (d == null) break;
                for (int k = 0; k < 3; k++) w[k] += Math.max(-30.0F, Math.min(30.0F, d[k]));
            }
            lastW = w; solvedOnce = true;
            return w;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return plain; }
    }
    /** This Diegesis' own turn for (x, y, z) degrees, as a quaternion {x, y, z, w}. */
    private static float[] theirs(float x, float y, float z) throws Exception {
        if (mToQ == null) {
            Class<?> tc = Class.forName("com.pockyl.diegesis.api.scene.Transform");
            for (java.lang.reflect.Method m : tc.getMethods())
                if (m.getName().equals("toQuaternion") && m.getParameterCount() == 2) { mToQ = m; break; }
            if (mToQ == null) return yxz(x, y, z);
        }
        Object q = mToQ.invoke(null, new Vector3f(x, y, z), new org.joml.Quaternionf());
        Class<?> qc = q.getClass();
        return new float[]{qc.getField("x").getFloat(q), qc.getField("y").getFloat(q), qc.getField("z").getFloat(q), qc.getField("w").getFloat(q)};
    }
    private static float[] axis(float ax, float ay, float az, float deg) { double h = Math.toRadians(deg) / 2; float s = (float) Math.sin(h); return new float[]{ax * s, ay * s, az * s, (float) Math.cos(h)}; }
    /** X, then Y, then Z (degrees): the scene's tip (x) is toward the camera whatever the bag's turn (y). */
    private static float[] xyz(float x, float y, float z) { return qmul(qmul(axis(1, 0, 0, x), axis(0, 1, 0, y)), axis(0, 0, 1, z)); }
    /** Y, then X, then Z (degrees). */
    private static float[] yxz(float x, float y, float z) { return qmul(qmul(axis(0, 1, 0, y), axis(1, 0, 0, x)), axis(0, 0, 1, z)); }
    private static float[] qmul(float[] a, float[] b) {
        return new float[]{a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }
    private static float[] qinv(float[] q) { return new float[]{-q[0], -q[1], -q[2], q[3]}; }
    private static float[] align(float[] q, float[] ref) { float d = q[0] * ref[0] + q[1] * ref[1] + q[2] * ref[2] + q[3] * ref[3]; return d < 0 ? new float[]{-q[0], -q[1], -q[2], -q[3]} : q; }
    private static float[] solve3(float[][] A, float[] b) {
        float det = A[0][0] * (A[1][1] * A[2][2] - A[1][2] * A[2][1]) - A[0][1] * (A[1][0] * A[2][2] - A[1][2] * A[2][0]) + A[0][2] * (A[1][0] * A[2][1] - A[1][1] * A[2][0]);
        if (Math.abs(det) < 1e-12F) return null;
        float[] x = new float[3];
        for (int k = 0; k < 3; k++) {
            float[][] M = {A[0].clone(), A[1].clone(), A[2].clone()};
            for (int r = 0; r < 3; r++) M[r][k] = b[r];
            x[k] = (M[0][0] * (M[1][1] * M[2][2] - M[1][2] * M[2][1]) - M[0][1] * (M[1][0] * M[2][2] - M[1][2] * M[2][0]) + M[0][2] * (M[1][0] * M[2][1] - M[1][1] * M[2][0])) / det;
        }
        return x;
    }
    private static boolean softLock;
    private static String grabsSaid = "", behSaid = "";   // (another mod's handle: the hand sits on it, the mouse is left to that mod)
    /** Hands-On Delight's or Hands On Vanilla's own station (their handles are handled as before). */
    private static boolean hodStation(StationView st) {
        try { String n = behavior(st).getClass().getName(); return n.startsWith("com.pockyl.handson_delight.") || n.startsWith("com.pockyl.handson_vanilla.") || n.startsWith("com.handsonextras."); }
        catch (Throwable t) { return true; }
    }
    /** The station's nodes you take hold of (from its scene). */
    private static java.util.Set<String> grabsOf(StationView st) {
        try {
            Object ty = StationView.class.getMethod("type").invoke(st);
            String sc = String.valueOf(ty.getClass().getMethod("scene").invoke(ty));
            java.util.Set<String> s = com.handsonextras.ScenePatches.GRABS.get(sc);
            if (s == null) for (java.util.Map.Entry<String, java.util.Set<String>> e : com.handsonextras.ScenePatches.GRABS.entrySet())
                if (sc.endsWith(e.getKey().substring(e.getKey().indexOf(':') + 1))) { s = e.getValue(); break; }
            if (!sc.equals(grabsSaid)) { grabsSaid = sc; com.handsonextras.HO.warn("[HOD-HAND] " + sc + ": parts to take hold of " + (s == null ? "none found (scenes seen: " + com.handsonextras.ScenePatches.GRABS.size() + ")" : s)); }
            return s == null ? java.util.Set.of() : s;
        } catch (Throwable t) { return java.util.Set.of(); }
    }
    /** Where your hand holds a node: its grip if the scene gives one, else the middle of where you click it, else its middle. */
    private static float[] gripPoint(StationView st, String id, GuiGraphics g) {
        NodeView n = node(st, id);
        if (n == null) return null;
        Vector3f local = new Vector3f(0.0F, 0.0F, 0.0F);
        try {
            Object def = n.getClass().getMethod("definition").invoke(n);
            Object gr = ((Optional<?>) def.getClass().getMethod("grabbable").invoke(def)).orElse(null);
            Object grip = gr == null ? null : ((Optional<?>) gr.getClass().getMethod("grip").invoke(gr)).orElse(null);
            if (grip instanceof org.joml.Vector3fc v) local.set(v.x(), v.y(), v.z());
            else {
                Object box = ((Optional<?>) def.getClass().getMethod("collider").invoke(def)).orElse(null);
                if (box != null) {
                    Object f = box.getClass().getMethod("from").invoke(box), to = box.getClass().getMethod("to").invoke(box);
                    if (f instanceof org.joml.Vector3fc a && to instanceof org.joml.Vector3fc c) local.set((a.x() + c.x()) / 2.0F, (a.y() + c.y()) / 2.0F, (a.z() + c.z()) / 2.0F);
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        Vector3f p = n.sceneMatrix().transformPosition(local);
        return toScreen(st, "grip:" + id, p.x, p.y, p.z, g.guiWidth(), g.guiHeight());
    }

    private static float[] heldPoint(StationView st, String id, GuiGraphics g) {
        NodeView n = node(st, id);
        if (n == null) return null;
        Matrix4fc m = n.sceneMatrix();
        Vector3f p = "ladle".equals(id) ? m.transformPosition(new Vector3f(4.6F, 14.0F, 0.0F)) : m.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
        float[] s = toScreen(st, id, p.x, p.y, p.z, g.guiWidth(), g.guiHeight());
        if (!loggedLock) {
            loggedLock = true;
            com.handsonextras.HO.debug("[HOD-HAND] holding " + id + " at scene " + p.x + "," + p.y + "," + p.z + " -> screen " + (s == null ? "none" : s[0] + "," + s[1]));
        }
        return s;
    }

    /** Finds where a scene point is on screen by solving Diegesis's screen-to-scene mapping backwards. */
    private static final java.util.Map<String, float[]> guess = new java.util.HashMap<>();

    /** (BoardSlice) a scene point on the screen (GUI px), or null. */
    static float[] screenOf(StationView st, float px, float py, float pz) { return toScreen(st, "slice", px, py, pz, guiW, guiH); }
    private static float[] toScreen(StationView st, float px, float py, float pz, float gw, float gh) {
        return toScreen(st, "?", px, py, pz, gw, gh);
    }

    private static float[] toScreen(StationView st, String key, float px, float py, float pz, float gw, float gh) {
        float[] g0 = guess.computeIfAbsent(key, k -> new float[]{0.5F, 0.5F});
        float[] r = solveScreen(st, g0[0], g0[1], px, py, pz);
        if (r == null) r = solveScreen(st, 0.5F, 0.5F, px, py, pz);   // lost (or pinned at an edge): start again from the middle
        if (r == null) { g0[0] = 0.5F; g0[1] = 0.5F; return null; }    // (and next time, from the middle too: never stuck)
        g0[0] = r[0]; g0[1] = r[1];
        return new float[]{r[0] * gw, r[1] * gh};
    }

    /** Where on the screen (0..1 each way) the scene point (px, py, pz) is, found from a first guess; null if it
     *  can't be found from there (off the screen, or the search ran into an edge and stopped making sense). */
    private static float[] solveScreen(StationView st, float a, float b, float px, float py, float pz) {
        final float h = 0.01F;
        boolean settled = false;
        for (int it = 0; it < 8; it++) {
            Optional<Vector3f> q0 = st.screenOn(a, b, py), qa = st.screenOn(a + h, b, py), qb = st.screenOn(a, b + h, py);
            if (q0.isEmpty() || qa.isEmpty() || qb.isEmpty()) return null;
            Vector3f v0 = q0.get(), va = qa.get(), vb = qb.get();
            float fx = v0.x - px, fz = v0.z - pz;
            float j11 = (va.x - v0.x) / h, j12 = (vb.x - v0.x) / h, j21 = (va.z - v0.z) / h, j22 = (vb.z - v0.z) / h;
            float det = j11 * j22 - j12 * j21;
            if (Math.abs(det) < 1e-6F) return null;
            float da = (fx * j22 - fz * j12) / det, db = (j11 * fz - j21 * fx) / det;
            a = Math.max(-0.2F, Math.min(1.2F, a - da));
            b = Math.max(-0.2F, Math.min(1.2F, b - db));
            if (Math.abs(da) < 1e-4F && Math.abs(db) < 1e-4F) { settled = true; break; }
        }
        boolean pinned = a <= -0.2F || a >= 1.2F || b <= -0.2F || b >= 1.2F;
        return settled && !pinned ? new float[]{a, b} : null;
    }

    /** Your own first-person right arm, reaching in from off the bottom-right corner to the hand point. */
    private static void arm(GuiGraphics g, Minecraft mc, float mx, float my) { arm(g, mc, mx, my, false, grip); }
    /** (BoardStick) the left arm, its hand at (x, y), closed round what it holds. */
    static void leftArm(GuiGraphics g, Minecraft mc, float x, float y) { leftArm(g, mc, x, y, 0.0F); }
    /** ... with a twist of the arm (radians; the wrist flicking). */
    static void leftArm(GuiGraphics g, Minecraft mc, float x, float y, float twist) { leftArm(g, mc, x, y, twist, 1.0F); }
    /** ... and how closed the hand is (0 open, 1 closed). */
    static void leftArm(GuiGraphics g, Minecraft mc, float x, float y, float twist, float grip) {
        if (pop != null) return;                                          // (a bottle or bucket out: no other left arm, only the cork's)
        float oz = armZ, os = armZSlope, ot = leftTwist;
        armZ = 345.0F; armZSlope = 0.0F;            // behind your right arm, so the right one passes in front, never through
        leftTwist = ot + twist;
        try { arm(g, mc, x, y, true, grip); } finally { armZ = oz; armZSlope = os; leftTwist = ot; }
    }
    static boolean isBoardSt(StationView st) { return st != null && isBoard(st); }
    /** The station's screen is really up (not zooming in or out of it). */
    private static boolean focusedSafe(StationView st) { try { return st.isFocused(); } catch (Throwable t) { com.handsonextras.HO.oops(t); return true; } }

    /** When your left arm was last drawn for something other than the sandwich's waiting slice (pouring, salting...). */
    static volatile long leftOtherAt;
    static boolean sandwichLeft;
    private static boolean corkArm;
    private static void arm(GuiGraphics g, Minecraft mc, float mx, float my, boolean left, float grip) {
        if (left && pop != null && !corkArm) return;                      // (a bottle or bucket out: no other left arm (the sandwich's bread...); only the cork's)
        if (left && !sandwichLeft) leftOtherAt = System.nanoTime();   // (your left arm busy with something else: the sandwich's waiting slice steps aside)
        LocalPlayer player = mc.player;
        if (player == null) return;
        EntityRenderer<?> r = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(r instanceof PlayerRenderer pr)) return;

        float sw = g.guiWidth(), sh = g.guiHeight();
        boolean full = com.handsonextras.Config.fullArms();             // (full arms: a long, slimmer arm reaching in from the bottom corner, stretching to wherever your hand goes)
        float fullW0 = Math.max(36.0F, sh * 0.17F);                     // (as thick as your normal arm)
        float ax = full ? (left ? sw * 0.13F : sw * 0.87F) : (left ? sw * 0.08F : sw * 0.92F), ay = full ? sh + fullW0 * 0.9F : sh + 30.0F;
        if (!full && !Float.isNaN(armShX)) { ax = armShX; ay = armShY; }     // a shoulder given for this arm (full arms: always the corner, so the arm stays joined)
        if (!full && armsOut > 0.001F && Float.isNaN(armShX)) {           // holding a bucket: in from the sides, out of the way
            float rox = sw * 1.06F, roy = sh * (0.62F - 0.10F * armsLean);
            float ox = left ? 2.0F * armsMidX - rox : rox;         // the left shoulder: the right one mirrored about the bucket
            ax += (ox - ax) * armsOut; ay += (roy - ay) * armsOut;
        }
        float dx = ax - mx, dy = ay - my;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist < 1) return;
        float theta = (float) Math.atan2(-dx / dist, dy / dist) + (left ? leftTwist : armTwist);
        float width = full ? fullW0 : Float.isNaN(armWidthOverride) ? Math.max(36.0F, sh * 0.17F) : armWidthOverride;   // (full arms: always the same arm, pouring or not)   // thicker
        float fullW = full ? fullW0 : Math.max(36.0F, sh * 0.17F);
        float length = fullW * 3.0F - grip * 2.0F;                 // a real Minecraft arm: 3 times as long as wide (always full length)
        // (full arms: never stretched, a real arm's proportions; reaching far, more of the arm shows behind it, back to the shoulder off the corner)
        float segStep = Math.max(fullW, length * 0.85F);             // (each piece overlaps the next: no gap, gripping or not)
        int segs = full ? Math.max(1, Math.min(8, (int) Math.ceil((dist + fullW * 1.5F) / segStep) + 1)) : 1;   // (always past the corner: never ends on the screen)
        float segUx = (float) -Math.sin(theta), segUy = (float) Math.cos(theta);   // (along the arm itself, twists included)
        float w = width / 4.0F * 16.0F;
        float l = length / 12.0F * 16.0F;
        if (full) {                                                       // full arms: Minecraft's own arm (so skin mods like 3D skin layers work on all of it), long enough to reach back past the corner; turned and lit so it reads as solid
            // one arm at a real arm's size; only its upper part is stretched back to the shoulder just off the corner
            // (done to the arm's corners as it's drawn, ArmStretch): the hand and forearm never stretch
            segs = 1;
            float normalLen = fullW * 3.0F - grip * 2.0F;
            float reach = Math.max(fullW * 3.0F, dist + fullW * 0.6F) - grip * 2.0F;
            stretchBy = Math.max(0.0F, reach - normalLen);   // (where it bends is worked out from the arm itself, just before it's drawn)
            length = normalLen;
            l = length / 12.0F * 16.0F;
        }

        PoseStack ps = g.pose();
        for (int seg = segs - 1; seg >= 0; seg--) {                 // (the part of the arm nearest the hand last: it covers the joint)
        float offS = segStep * seg;
        float lS = l;
        ps.pushPose();
        ps.translate(mx + segUx * offS, my + segUy * offS, Float.isNaN(armZ) ? 400.0F : armZ);
        ps.mulPose(new Quaternionf().rotationZ(theta));
        if (!Float.isNaN(armZ) && armZSlope != 0.0F) {
            // the arm comes toward you along its length (nearer = higher on the screen's depth): a shear, z += slope * y
            ps.mulPose(new org.joml.Matrix4f(1, 0, 0, 0, 0, 1, armZSlope, 0, 0, 0, 1, 0, 0, 0, 0, 1));
        }
        ps.mulPose(new Quaternionf().rotateY((left ? -1.0F : 1.0F) * (grip * 0.6F + (full ? 0.6F : 0.0F)) + (left ? 0.0F : armRoll)));
        ps.scale(w, lS, -w);   // (depth mirrored: the screen's own y-flip turned the arm inside out, so its far, unlit inside showed through and it looked dark)
        ps.mulPose(new Quaternionf().rotationZ((float) Math.PI));
        boolean slim = "slim".equals(player.getSkin());
        // the middle of the fingertip edge; Minecraft tilts the arm 0.1 rad (idle sway) around its shoulder pivot (-5, 2)
        // (the left arm is the mirror image: pivot (5, 2), swayed the other way)
        float side = left ? -1.0F : 1.0F;
        float cx = (slim ? -0.5F : -1.0F) * side, cy = 10.0F, c = (float) Math.cos(0.1 * side), s = (float) Math.sin(0.1 * side);
        float hx = -(-5.0F * side + cx * c - cy * s), hy = 2.0F + cx * s + cy * c;
        ps.translate(hx / 16.0F, -hy / 16.0F, 0.0F);
        if (full) { Lighting.setupFor3DItems(); if (left) mirrorLightsOld(); } else Lighting.setupForFlatItems();   // (as it was: the left arm lit as the right arm's mirror image)
        // (the game's own item lights, the same on 1.20.1 and 1.21.1; the arm's stretch is now done the 1.20.1 way on both, which was the real difference)
        if (seg == 0 && !left && AnvilHammer.held()) AnvilHammer.inHand(ps, g.bufferSource(), slim);   // the hammer, in your own hand
        g.flush();
        if (!full) ArmStretch.off();
        else {
            // the arm's own line on the screen, from its fingertips to its shoulder, as it's actually drawn now (it swings
            // and turns in animations): the stretch follows it, so only the upper arm is ever pulled, whatever its pose
            float stxs = -5.0F * side + cx * c + 2.0F * s, stys = 2.0F + cx * s - 2.0F * c;          // (the shoulder end: 2 px above the pivot)
            float stxf = -hx, styf = hy;                                                              // (the fingertips)
            org.joml.Vector3f stTip = ps.last().pose().transformPosition(new org.joml.Vector3f(stxf / 16.0F, styf / 16.0F, 0.0F));   // (model points as the arm's model has them: the pose already holds the move that puts the fingertips at the cursor)
            org.joml.Vector3f stSh = ps.last().pose().transformPosition(new org.joml.Vector3f(stxs / 16.0F, stys / 16.0F, 0.0F));
            float sax = stSh.x - stTip.x, say = stSh.y - stTip.y, al = (float) Math.sqrt(sax * sax + say * say);
            if (al > 0.5F) ArmStretch.set(stTip.x, stTip.y, sax / al, say / al, al * 0.45F, stretchBy); else ArmStretch.off();
        }
        if (left) pr.renderLeftHand(ps, Shade.wrap(g.bufferSource()), 0xF000F0, player);   // (shaded our own way: by how each face of the arm faces you)
        else pr.renderRightHand(ps, Shade.wrap(g.bufferSource()), 0xF000F0, player);
        g.flush();
        ArmStretch.off();
        Lighting.setupFor3DItems();
        ps.popPose();
        }
    }


    private static java.lang.reflect.Method mLights;
    private static java.lang.reflect.Field fLightDirs;
    private static boolean lightsTried;
    private static float fullBaseOff, fullBaseL;
    private static boolean lightsTriedOld;
    private static java.lang.reflect.Method mLightsOld;
    /** (as before the 1.21.1 lighting work) the 3D-item lights mirrored for the left arm. */
    private static void mirrorLightsOld() {
        try {
            if (!lightsTriedOld) {
                lightsTriedOld = true;
                for (java.lang.reflect.Method m : com.mojang.blaze3d.systems.RenderSystem.class.getMethods())
                    if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2 && m.getParameterTypes()[0] == org.joml.Vector3f.class && m.getParameterTypes()[1] == org.joml.Vector3f.class) { mLightsOld = m; break; }
            }
            if (mLightsOld == null) return;
            if (fLightDirs == null)
                for (java.lang.reflect.Field fl : com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredFields())
                    if (java.lang.reflect.Modifier.isStatic(fl.getModifiers()) && fl.getType() == org.joml.Vector3f[].class) { fl.setAccessible(true); fLightDirs = fl; break; }
            org.joml.Vector3f[] cur = fLightDirs == null ? null : (org.joml.Vector3f[]) fLightDirs.get(null);   // (as the game just set them: mirrored left to right)
            if (cur != null && cur.length >= 2) mLightsOld.invoke(null, new org.joml.Vector3f(-cur[0].x, cur[0].y, cur[0].z), new org.joml.Vector3f(-cur[1].x, cur[1].y, cur[1].z));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
    /** RenderSystem's plain light setter. It has look-alikes (the GUI's flat and 3D light setups) that turn the lights
     *  before storing them; picking one of those by mistake lit the arm differently on each version and each side.
     *  So each candidate is tried: the one that stores exactly what it was given is the one. */
    private static java.lang.reflect.Method findLightSetter() {
        try {
            if (fLightDirs == null)
                for (java.lang.reflect.Field fl : com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredFields())
                    if (java.lang.reflect.Modifier.isStatic(fl.getModifiers()) && fl.getType() == org.joml.Vector3f[].class) { fl.setAccessible(true); fLightDirs = fl; break; }
            if (fLightDirs == null) return null;
            java.lang.reflect.Method found = null;
            try { found = com.mojang.blaze3d.systems.RenderSystem.class.getMethod("setShaderLights", org.joml.Vector3f.class, org.joml.Vector3f.class); } catch (Throwable ignored) { }   // (by name where the game has its real names)
            if (found == null)
            for (java.lang.reflect.Method m : com.mojang.blaze3d.systems.RenderSystem.class.getMethods()) {
                if (!java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 2 || m.getParameterTypes()[0] != org.joml.Vector3f.class || m.getParameterTypes()[1] != org.joml.Vector3f.class) continue;
                if (m.getName().startsWith("setup")) continue;   // (the light setups turn the lights by whatever is current: they only look right at the moment of the test)
                try {
                    m.invoke(null, new org.joml.Vector3f(0.3F, 0.5F, 0.7F), new org.joml.Vector3f(-0.2F, 0.4F, -0.6F));
                    org.joml.Vector3f[] cur = (org.joml.Vector3f[]) fLightDirs.get(null);
                    if (cur != null && cur.length >= 2 && Math.abs(cur[0].x - 0.3F) < 1e-4F && Math.abs(cur[0].y - 0.5F) < 1e-4F && Math.abs(cur[0].z - 0.7F) < 1e-4F
                            && Math.abs(cur[1].x + 0.2F) < 1e-4F && Math.abs(cur[1].z + 0.6F) < 1e-4F) { found = m; break; }
                } catch (Throwable ignored) { }
            }
            Lighting.setupFor3DItems();   // (the game's own lights back)
            com.handsonextras.HO.warn("[HOD-ARM] light setter: " + (found == null ? "none" : found.getName()));
            return found;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    /** The 3D-item lights, mirrored left to right (so your left arm is lit as the right one's mirror image). */
    private static void mirrorLights() {
        try {
            if (!lightsTried) {
                lightsTried = true;
                mLights = findLightSetter();
            }
            if (mLights == null) return;
            if (fLightDirs == null)
                for (java.lang.reflect.Field fl : com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredFields())
                    if (java.lang.reflect.Modifier.isStatic(fl.getModifiers()) && fl.getType() == org.joml.Vector3f[].class) { fl.setAccessible(true); fLightDirs = fl; break; }
            org.joml.Vector3f[] cur = fLightDirs == null ? null : (org.joml.Vector3f[]) fLightDirs.get(null);   // (as the game just set them: mirrored left to right)
            if (cur != null && cur.length >= 2) mLights.invoke(null, new org.joml.Vector3f(-cur[0].x, cur[0].y, cur[0].z), new org.joml.Vector3f(-cur[1].x, cur[1].y, cur[1].z));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** The light on your arm, set by us (each game version's built-in lights are different, so the arm came out darker on
     *  one): a light from in front of you and a little above to the side, so the face toward you is bright and its sides
     *  shaded; the left arm's mirrored. Full arms: a bit more side shading. */
    private static void armLights(boolean left, boolean full) {
        try {
            if (!lightsTried) {
                lightsTried = true;
                mLights = findLightSetter();
            }
            if (mLights == null) return;
            float side = (full ? 0.45F : 0.25F) * (left ? -1.0F : 1.0F);
            org.joml.Vector3f a = new org.joml.Vector3f(side, -0.35F, 1.0F), b = new org.joml.Vector3f(side, -0.35F, -1.0F);   // (one from in front, one from behind: the face toward you is lit whichever way the arm's depth runs)   // (screen space: y runs down, z toward you)
            float la = a.length(), lb = b.length();
            a.x /= la; a.y /= la; a.z /= la;
            b.x /= lb; b.y /= lb; b.z /= lb;
            mLights.invoke(null, a, b);   // (never a zero light: the shader can't normalise it and the arm went dark)
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static boolean bagOutlined;
    /** (SceneOutlineMixin) the bag wants its outline drawn right now. */
    public static boolean bagOutlineWanted() { return bagOutlined; }
    private static NodeView outlineFor;
    /** The 3D bag in the scene, and the food screen that pops out of it. */
    private static void bag(GuiGraphics g, Minecraft mc, StationView st, float dt, int mx, int my) {
        NodeView bag = node(st, "bag");
        if (bag == null) return;
        LocalPlayer player = mc.player;
        if (player == null) return;
        if (preparedFor != st) { hideNodes(st, false); preparedFor = st; bagVisible = false; bagLook = -1; bagFit = 1.0F; bagShownScale = 0.0F; }
        if (!bagVisible) { bag.setVisible(true); bag.setEnabled(true); bag.setOnTop(true); bagVisible = true; }   // (drawn over the world: never into a wall)
        boolean bagHov = hovered(st, "bag");                    // its outline when your hand is over it (as at the pan), at every station
        if (bagHov != bagOutlined || outlineFor != bag) { bag.setOutlined(bagHov); bagOutlined = bagHov; outlineFor = bag; }
        frame++;

        Inventory inv = player.getInventory();
        if (openT < 0.05F) slots.clear();                 // closed: start fresh next time
        if (openT < 0.05F) lastAsk = 0;                   // ask about backpacks as soon as it opens
        if (openT >= 0.05F && (slots.isEmpty() || frame % 6 == 0 || cookPending)) { cookPending = false; refreshSlots(st, inv); }
        int pages = pages();
        if (page >= pages) page = pages - 1;
        bagBody(g, mc, st, bag, inv, mx, my, dt, pages);
        drawPopup(g, mc);
    }

    // Food in backpacks you carry (Sophisticated Backpacks, or any item that holds items): the server tells us what's
    // in them (PackReach); those entries are numbered PackReach.BASE + inventorySlot * 10000 + slotInBackpack.
    private static long lastAsk;

    /** The food an entry shows. */
    private static ItemStack entryStack(Inventory inv, int e) {
        if (!com.handsonextras.forge.PackReach.isEntry(e)) return inv.items.get(e);
        ItemStack s = com.handsonextras.forge.PackReach.FOUND.get(e);
        return s == null ? ItemStack.EMPTY : s;
    }

    private static void refreshSlots(StationView st, Inventory inv) {
        long now = System.nanoTime();
        if (now - lastAsk > 2_000_000_000L) { lastAsk = now; com.handsonextras.forge.PackReach.ask(); }
        java.util.Map<Integer, ItemStack> packs = com.handsonextras.forge.PackReach.FOUND;
        slots.removeIf(i -> {
            if (com.handsonextras.forge.PackReach.isEntry(i)) {   // gone from the backpack: drop it
                ItemStack s = packs.get(i);
                if (s == null || s.isEmpty()) return true;
                Boolean ok = cookableSoon(st, s); return ok != null && !ok;
            }
            ItemStack s = inv.items.get(i);           // keep empty slots (you can put food back), drop non-food
            if (s == null || s.isEmpty()) return false;
            Boolean ok = cookableSoon(st, s); return ok != null && !ok;
        });
        java.util.Set<Integer> have = new java.util.HashSet<>(slots);   // (a quick "is it there": this was a search of the whole list per item)
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s != null && !s.isEmpty() && Boolean.TRUE.equals(cookableSoon(st, s)) && have.add(i)) slots.add(i);
        }
        List<Integer> fromPacks = new ArrayList<>(packs.keySet());
        java.util.Collections.sort(fromPacks);
        for (int e : fromPacks) {
            ItemStack s = packs.get(e);
            if (s != null && !s.isEmpty() && Boolean.TRUE.equals(cookableSoon(st, s)) && have.add(e)) slots.add(e);
        }
    }

    private static void bagBody(GuiGraphics g, Minecraft mc, StationView st, NodeView bag, Inventory inv, int mx, int my, float dt, int pages) {

        // where the bag is on screen; the food screen sits just left of it
        float gw = g.guiWidth(), gh = g.guiHeight();
        {   // (every frame: the camera may still be flying in even once the station is "focused", and the bag must keep its size the whole way)
            boolean camOk = camFrom(st);                       // where this station's camera is, worked out fresh this frame
            float[] pin = (setupFor == st || savedBag(st) != null) ? null : brewPin(st, bag);   // (a set-up bag is where you put it: the screen goes on its real mouth)                    // (the brewing stand turns its scene to you: its bag is held at one place on the screen)
            Vector3f foot = pin != null ? new Vector3f(pin[0], pin[1], pin[2]) : bag.sceneMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
            float upNow = pin != null ? Math.max(0.01F, bagShownScale) : 1.0F;
            Vector3f bp = pin != null ? new Vector3f(foot.x, foot.y + 9.0F * upNow, foot.z) : bag.sceneMatrix().transformPosition(new Vector3f(0.0F, 9.0F, 0.0F));   // the bag's mouth
            float[] sp = camOk ? project(bp, gw, gh) : toScreen(st, "bag", bp.x, bp.y, bp.z, gw, gh);
            if (sp == null) sp = new float[]{gw - 60.0F, 70.0F};
            bagSX = sp[0];
            bagSY = sp[1];
            // how tall the bag is on screen: every station's camera is different, so it's sized to the same share of
            // the screen everywhere (the cutting board's size)
            // (its height measured from its foot and a point 6 scene pixels straight up, x2: per unit of its scale, by the
            // camera worked out this frame, so the bag keeps one size the whole way in and every station matches the board)
            Vector3f b1 = new Vector3f(foot.x, foot.y + 6.0F, foot.z);
            float[] s0 = camOk ? project(foot, gw, gh) : null, s1 = camOk ? project(b1, gw, gh) : null;
            if (s0 != null && s1 != null) {
                float tall = 2.0F * (float) Math.hypot(s1[0] - s0[0], s1[1] - s0[1]) / gh;   // (per unit of its scale: 12 scene pixels straight up, not through its own scaled matrix)
                float natural = tall * BAG_SCALE * bagSize(st, bag);               // (how tall it'd be as the station has it)
                loadRef();
                // Each station's bag size is chosen ONCE (the first time you're there, once the camera has stopped) and kept
                // for good: from then on it's a fixed size, never resized, never zooming. (Delete the file to choose again.)
                float[] saved = savedBag(st);
                if (saved != null) { }   // (locked: its size comes from the lock)
                else {
                    if (isBoard(st) && natural > 1e-4F && (Float.isNaN(refTall) || Math.abs(natural - refTall) > refTall * 0.02F)) { refTall = natural; saveRef(); }   // the cutting board's is the one to match
                    if (!Float.isNaN(refTall) && natural > 1e-4F) bagFit = Math.max(0.01F, Math.min(20.0F, refTall / natural));
                    else bagFit = 1.0F;                                            // (no board seen yet, ever: the station's own size)
                    if (setupFor == st) bagFit *= setupScale;
                }
            }
        }
        bagSeenAt = System.nanoTime();
        // the food screen: the same share of the screen at any resolution, in the bag's open mouth
        lockNow = null;
        {
            float[] L = setupFor == st ? setupLock : savedBag(st);
            if (L != null && camFrom(st)) {
                float[] base = basePos(bag);
                if (base != null) {
                    Vector3f D = new Vector3f(camF).add(new Vector3f(camR).mul((L[1] - 0.5F) / 0.4F)).add(new Vector3f(camU).mul((L[2] - 0.5F) / 0.4F));
                    Vector3f P = new Vector3f(camE).add(D.mul(L[3]));
                    lockNow = new float[]{P.x - base[0], P.y - base[1], P.z - base[2], L[0]};
                    // (the food screen: on the bag's real mouth, read from the bag itself above, exactly as at the cutting board)
                }
            }
            // what it looks like now (where its foot is on the screen, how far from the camera, its scale), for a setup to start from
            if (lockNow == null && camFrom(st)) {
                Vector3f foot = bag.sceneMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
                float[] fs = project(foot, gw, gh);
                if (fs != null) lastLook = new float[]{Math.max(0.01F, bagShownScale), fs[0] / gw, fs[1] / gh, new Vector3f(foot).sub(camE).dot(camF)};
            }
            if (isBoard(st) && savedBag(st) == null && lockNow == null) { }   // (the board, not yet set: as it is)
        }
        PS = Math.max(0.45F, Math.min(3.0F, gh * 0.367F / PH));
        panelX = bagSX - PW * PS / 2.0F;   // (locked on the bag's mouth, wherever it is: no wall at the screen's edge)
        panelY = bagSY - PH * PS / 2.0F;

        boolean want = bagOpen;                            // opened and closed only by pressing the bag
        openT += ((want ? 1.0F : 0.0F) - openT) * Math.min(1.0F, dt * (want ? 8.0F : 6.0F));
        if (want && !wasOpen) { popT = 0; }
        wasOpen = want;
        wobble = Math.max(0.0F, wobble - dt * 2.2F);
        popT += dt;

        boolean dishIn = BoardBowl.bagWanted();             // a dish carried over it: the sack opens its mouth for it
        if (dishIn && !dishWasIn) { wobble = Math.max(wobble, 0.6F); bagSound(st, S_RUSTLE, 0.8F, 1.1F); }
        dishWasIn = dishIn;
        boolean showOpen = openT > 0.2F || dishIn;
        int look = showOpen ? 1 : 0;
        if (look != bagLook) {                             // -1 = unknown (fresh station): always set it
            bag.setVisual(Visual.ofModel(showOpen ? BAG_OPEN : BAG_CLOSED));
            bagLook = look;
        }
        bagShownOpen = showOpen;
        float hop = (float) Math.sin(wobble * Math.PI * 3.0) * wobble;
        float idle = (float) Math.sin(clock * 1.6F) * 2.0F;
        if (lockNow != null) bag.moveTo(lockNow[0], lockNow[1] + Math.max(0.0F, hop) * 0.8F, lockNow[2], 0.0F);
        else { float[] off = bagOffset(st, bag); bag.moveTo(off[0], Math.max(0.0F, hop) * 0.8F, off[1], 0.0F); }
        { float[] w = sameTurn(bag, 0.0F, 0.0F, 0.0F); bag.rotateTo(w[0] + hop * 10.0F, w[1] + idle, w[2] + hop * -14.0F, 0.0F); }   // (its resting angle the same on every Diegesis (see sameTurn), and its jiggle and sway on top)
        bagShownScale = (lockNow != null ? lockNow[3] : BAG_SCALE * bagSize(st, bag) * bagFit * smallBag(st)) * (1.0F + hop * 0.1F + (hovered(st, "bag") ? 0.05F : 0.0F));
        bag.scaleTo(bagShownScale, 0.0F);

        emptyPanel = setupFor == st;                            // (setting the bag up: it opens and closes empty, no items)
        if (openT > 0.03F) panel(g, mc, inv, mx, my);
        boolean resetKey = Keys.down(Keys.BAGSET);              // (the reset key: this station's bag set up again)
        if (resetKey && !resetWas) {
            savedBag(st);
            fixedBags.remove(stationKey(st));
            writeFixed();
            startSetup(st);
        }
        resetWas = resetKey;
        if (setupFor != st && savedBag(st) == null) {           // (the first time here: the setup panel, a moment after you arrive)
            if (setupWait != st) { setupWait = st; setupSince = System.nanoTime(); }
            else if (System.nanoTime() - setupSince > 350_000_000L) startSetup(st);
        }
        if (setupFor == st && dragging) {
            if (Keys.leftMouse()) setupClick(st, mouseGX, mouseGY, true);
            else dragging = false;
        }
        if (setupFor == st) drawSetup(g, mc);
    }

    /** The six-slot food screen, grown out of the bag's mouth. */
    private static boolean emptyPanel;
    private static void panel(GuiGraphics g, Minecraft mc, Inventory inv, int mx, int my) {
        Font font = mc.font;
        float t = Math.min(1.0F, openT);
        float back = 1.0F + 2.4F * (float) Math.pow(t - 1.0F, 3) + 1.4F * (float) Math.pow(t - 1.0F, 2);
        float sc = Math.max(0.0F, Math.min(1.06F, back));
        int x0 = Math.round(panelX), y0 = Math.round(panelY);

        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0.0F, 0.0F, 300.0F);
        ps.translate(panelX, panelY, 0.0F);                                // (sized to the screen: PS)
        ps.scale(PS, PS, 1.0F);
        ps.translate(-panelX, -panelY, 0.0F);
        float ox = panelX + PW / 2.0F, oy = panelY + PH / 2.0F;           // the sack opens out of the bag's mouth
        ps.translate(ox, oy, 0.0F);
        ps.scale(sc, sc, 1.0F);
        ps.translate(-ox, -oy, 0.0F);

        // the open sack from above, with a round sheet of paper lying inside
        g.blit(BAG_TEX, x0, y0, 0, 0.0F, 0.0F, PW, PH, PW, PH);

        int pcx = x0 + PCX, pcy = y0 + PCY;
        int hover = slotAt(mx, my);
        ItemStack tip = null;
        {   // a faint pencil circle on the paper for each spot, warmer under the hand (all in one go: drawn one by one, they were slow)
            final int hv = hover;
            batched(g, () -> { for (int i = 0; i < PER_PAGE; i++) ring(g, Math.round(slotX(i)), Math.round(slotY(i)), 8, i == hv ? 0x80B07830 : 0x30806040); });
        }
        if (!emptyPanel) for (int i = 0; i < PER_PAGE; i++) {
            int sx = Math.round(slotX(i)), sy = Math.round(slotY(i));
            boolean over = i == hover;
            int at = page * PER_PAGE + i;
            if (at >= slots.size()) continue;
            float pop = Math.max(0.0F, Math.min(1.0F, popT * 7.0F - i * 0.35F));
            if (pop <= 0.0F) continue;
            float bounce = pop < 1.0F ? 1.0F + (float) Math.sin(pop * Math.PI) * 0.25F : 1.0F;
            ItemStack stack = entryStack(inv, slots.get(at));
            if (stack != null && stack.getCount() > 64) {        // backpacks can hold more: show at most 64
                stack = stack.copy();
                stack.setCount(64);
            }
            if (stack == null || stack.isEmpty()) continue;
            g.fill(sx - 5, sy + 6, sx + 6, sy + 8, 0x30000000);       // its shadow on the paper
            ps.pushPose();
            ps.translate(sx, sy - (over ? 1.5F : 0.0F), 0.0F);
            ps.scale(pop * bounce, pop * bounce, 1.0F);
            ps.translate(-8.0F, -8.0F, 0.0F);
            g.renderItem(stack, 0, 0);
            g.renderItemDecorations(font, stack, 0, 0);
            ps.popPose();
            if (over) tip = stack;
        }
        int pages = emptyPanel ? 1 : pages();
        if (slots.isEmpty() || emptyPanel) {
            g.drawString(font, Component.literal(Tr.t("bag.empty")), pcx - 14, pcy - 4, 0xFF8A6A40, false);
        } else {
            String label = (page + 1) + "/" + pages;
            g.drawString(font, Component.literal(label), pcx - font.width(label) / 2, pcy - 4, 0xFF6A4A26, false);
        }
        // page arrows sit on the sack's rim, left and right
        int arrow = arrowAt(mx, my);
        int ay = pcy - 4;
        int left = pages > 1 ? (arrow == -1 ? 0xFFFFE2A0 : 0xFFE8D2A0) : 0x50E8D2A0;
        int right = pages > 1 ? (arrow == 1 ? 0xFFFFE2A0 : 0xFFE8D2A0) : 0x50E8D2A0;
        drawArrow(g, pcx - ARROW_OUT - 4, ay + 1, -1, 0xC0201208);         // shadows, so they read on the burlap
        drawArrow(g, pcx + ARROW_OUT - 3, ay + 1, 1, 0xC0201208);
        drawArrow(g, pcx - ARROW_OUT - 5, ay, -1, left);
        drawArrow(g, pcx + ARROW_OUT - 4, ay, 1, right);
        ps.popPose();

        if (tip != null && openT > 0.9F) {
            ps.pushPose();
            ps.translate(0.0F, 0.0F, 400.0F);
            g.renderTooltip(font, tip, mx, my);
            ps.popPose();
        }
    }

    private static java.lang.reflect.Method managed;
    private static boolean managedTried;
    /** Draws a lot of little rectangles as one batch (GuiGraphics' drawManaged), else one by one. */
    private static void batched(GuiGraphics g, Runnable r) {
        if (!managedTried) {
            managedTried = true;
            for (java.lang.reflect.Method m : GuiGraphics.class.getMethods())
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == Runnable.class && m.getReturnType() == void.class) { managed = m; break; }
        }
        if (managed != null) try { managed.invoke(g, r); return; } catch (Throwable t) { managed = null; }
        r.run();
    }

    /** A thin circle outline (pencil mark) of radius r. */
    private static void ring(GuiGraphics g, int cx, int cy, int r, int col) {
        for (int dy = -r; dy <= r; dy++) {
            int w = (int) Math.round(Math.sqrt(Math.max(0, r * r - dy * dy)));
            int wi = (int) Math.round(Math.sqrt(Math.max(0, (r - 1) * (r - 1) - dy * dy)));
            if (Math.abs(dy) >= r - 1) { g.fill(cx - w, cy + dy, cx + w + 1, cy + dy + 1, col); continue; }
            g.fill(cx - w, cy + dy, cx - wi + 1, cy + dy + 1, col);
            g.fill(cx + wi, cy + dy, cx + w + 1, cy + dy + 1, col);
        }
    }

    /** A filled oval made of rows (pixel style). */
    private static void oval(GuiGraphics g, int cx, int cy, int rx, int ry, int col) {
        for (int dy = -ry; dy <= ry; dy++) {
            double f = 1.0 - (dy * dy) / (double) (ry * ry);
            int w = (int) Math.round(rx * Math.sqrt(Math.max(0.0, f)));
            if (w > 0) g.fill(cx - w, cy + dy, cx + w, cy + dy + 1, col);
        }
    }

    /** A chunky pixel arrow, 10 wide and 9 tall, pointing left (-1) or right (1). */
    private static void drawArrow(GuiGraphics g, int x, int y, int dir, int col) {
        for (int i = 0; i < 5; i++) {
            int w = 5 - i;                                     // head
            int hx = dir > 0 ? x + 5 + i : x + 4 - i;
            g.fill(hx, y + 4 - (w - 1), hx + 1, y + 4 + w, col);
        }
        int sx = dir > 0 ? x : x + 5;
        g.fill(sx, y + 3, sx + 5, y + 6, col);            // shaft
    }

    // ======================================================================================== bottles
    // Anything in a glass bottle pours like milk (see Bottles). The right hand carries the bottle the whole way.
    // Over the pot the left hand twists the cork off and keeps it; after pouring it pushes the cork back in, and
    // the right hand puts the corked empty bottle away in the bag.

    private static final ResourceLocation BOTTLE_EMPTY = new ResourceLocation("handson_delight", "diegesis/bottle/bottle_empty");
    private static final ResourceLocation BOTTLE_DRINK = new ResourceLocation("handson_delight", "diegesis/bottle/bottle_drink");
    private static final ResourceLocation CORK = new ResourceLocation("handson_delight", "diegesis/bottle/cork");
    private static final net.minecraft.sounds.SoundEvent S_POP = sound("block.bubble_column.bubble_pop");
    private static final net.minecraft.sounds.SoundEvent S_POP2 = sound("entity.item.pickup");
    private static final net.minecraft.sounds.SoundEvent S_TWIST = sound("block.wood.hit");
    private static final net.minecraft.sounds.SoundEvent S_PLUG = sound("block.wooden_button.click_on");
    private static final float REACH_T = 0.35F, POP_AT = 0.75F, POP_T = 1.45F, RECORK_T = 0.95F, AWAY_SLOW = 0.2F;
    private static final float POUR_SECONDS = 3.0F;
    private static final float POUR_AT = 0.85F;      // how far you must turn your arm before it pours
    private static final Vector3f BOTTLE_ANCHOR = new Vector3f(8.0F, 6.0F, 8.0F);

    private static final class Pop {
        final Object pour; final NodeView node; final int color; NodeView liquid, cork;
        boolean pail;                    // a bucket: no cork
        boolean shownHere = true;
        boolean away;
        StationView station;
        int upper;
        int wallSign;
        int stage;                       // 0 carried in, 1 cork off, 2 pouring, 3 cork back on, 4 into the bag
        long t1 = -1, t3 = -1, t4 = -1;
        boolean emptySet, twisted, popped, plugged, corkOn = true, bagged, corkShown = true;
        float holdAge = 1.0F;            // the pour's age when it has emptied and stood the bottle back up
        int level = 10;
        float awayX0 = Float.NaN, awayY0 = Float.NaN;
        float tilt, tiltShown, turn, uprightRoll = Float.NaN, mouse0 = Float.NaN;   // you tip the bottle with the mouse
        Pop(Object pour, NodeView node, int color) { this.pour = pour; this.node = node; this.color = color; }
    }
    private static Pop pop;

    private static final java.util.Map<String, java.lang.reflect.Field> pourFields = new java.util.HashMap<>();
    private static Object pourField(Object p, String name) throws Exception {
        java.lang.reflect.Field f = pourFields.get(name);
        if (f == null) {
            f = p.getClass().getDeclaredField(name);
            f.setAccessible(true);
            pourFields.put(name, f);
        }
        return f.get(p);
    }

    // The pour moves its node with scene positions: these hooks record them (so the hands know where the pour
    // wants the bottle), put the bottle in the hand instead, and copy the move onto the drink and the cork.
    private static NodeView recNode;
    private static float recX, recY, recZ, recRX, recRY, recRZ, recScale = 0.36F, placedX, placedY, placedZ;
    private static float heldSX, heldSY, shiftX, shiftZ, shrink = 1.0F, pailScale;
    private static boolean heldValid;

    private static Object cancelled;
    /** Ends a pour on the spot: the stream stops, the bucket's gone, the bottles are empty again. */
    /** The bucket shown again (for going into the bag). */
    private static void armOff(Pop p) {
        try {
            if (p != null && p.pail && p.node != null && p.stage < 5) p.node.setVisible(true);
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    /** A called-off pour: is this it? (PourMixin: it feeds no more stream.) */
    public static boolean isCancelled(Object pour) { return pour != null && pour == cancelled; }

    /** A pour whose station you're no longer at (zoomed out, or on to the pot beside it) is called off at once. */
    private static void pourStillHere() {
        Pop p = pop;
        if (p == null || p.station == null) return;
        boolean here = true;
        try { here = p.station.isFocused() && com.handsonextras.HO.onScreen(p.station); } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (!here) callOff(p);
    }

    private static java.lang.reflect.Field fStreams;
    /** Every pour stream at this station gone at once (a pour you walked away from would otherwise hang in the air). */
    static void clearStreams(Object st) {
        if (st == null) return;
        try {
            java.lang.reflect.Method m = null;
            for (Class<?> c = st.getClass(); c != null && m == null; c = c.getSuperclass())
                try { m = c.getDeclaredMethod("pourStreams"); } catch (NoSuchMethodException ignored) { }
            if (m == null) return;
            m.setAccessible(true);
            Object ps = m.invoke(st);
            if (ps == null) return;
            if (fStreams == null) { fStreams = ps.getClass().getDeclaredField("streams"); fStreams.setAccessible(true); }
            Object l = fStreams.get(ps);
            if (l instanceof java.util.List<?> list && !list.isEmpty()) { list.clear(); com.handsonextras.HO.debug("[HOD-STREAM] pour called off: stream cleared"); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static void callOff(Pop p) {
        armOff(p);
        cancelled = p.pour;
        clearStreams(p.station);                                   // its stream goes now, not left in the air
        try {
            java.lang.reflect.Method stop = p.pour.getClass().getDeclaredMethod("stop");
            stop.setAccessible(true);
            stop.invoke(p.pour);                                   // the pour's own stop: its stream goes too
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        if (p.node != null) p.node.setVisible(false);
        if (p.liquid != null) p.liquid.setVisible(false);
        if (p.cork != null) p.cork.setVisible(false);
        java.util.Arrays.fill(bottleScrOk, false);
        if (p.pail) BoardBowl.unpour();                          // (the board gives your things back when you leave)
        pop = null; pouring = false; traveling = false; shrink = 1.0F;
        rShX = Float.NaN; lShX = Float.NaN;
    }

    /** A pour that's been called off (you walked away): it doesn't count as pouring. */
    static boolean pourAway() { Pop p = pop; return p != null && p.away; }
    /** Is the pour going on right now at this station? */
    private static long popSince;
    private static boolean popHidCarried;
    /** A bottle or bucket out of the bag right now (carried in, pouring, or going back). */
    static boolean bottleOut() { return pop != null; }
    static boolean pouringAt(StationView st) { Pop p = pop; return pouring && p != null && p.station == st; }                       // a pour you walked away from: it ends without you
    public static void bottleMove(NodeView n, float x, float y, float z, float t) {
        recNode = n; recX = x; recY = y; recZ = z;
        Pop p = pop;
        boolean ours = p != null && p.node == n;
        if (ours && p.pail && potLift > 0.0F) y += POT_LIFT * potLift;   // at a pot: held up above it, room to pour
        if (ours && p.pail && liftNow > 0.0F) {
            float hold = !Float.isNaN(rowHoldY) ? rowHoldY : (!Float.isNaN(boardTop) ? boardTop + ROW_HOLD : y);
            y += (hold - y) * liftNow;
        }
        if (ours && heldValid && lastStation != null && guiW > 0) {
            Optional<Vector3f> at = lastStation.screenOn(heldSX / guiW, heldSY / guiH, y);
            if (at.isPresent()) {
                shiftX = at.get().x - x; shiftZ = at.get().z - z;
                x = at.get().x; z = at.get().z;
            }
        } else if (!ours) { shiftX = 0; shiftZ = 0; }
        if (!ours && BoardBowl.bucketRow) { x += BoardBowl.bucketShift; z += BoardBowl.bucketShiftZ; }   // over each bottle
        if (ours) pourLoOk = false;
        if (ours && p.pail && lastStation != null && p.stage == 2 && BoardBowl.rowBottles(lastStation) > 0) {
            // as it tips, bring it so its pouring corner ends up right over the bottle (exactly, in the scene)
            int cbNow = BoardBowl.currentBottle();
            if (alignB < 0 || p.tiltShown < 0.03F) alignB = cbNow;           // (no jump to the next bottle while still tipped)
            Vector3f bot = bottleScene(lastStation, alignB);
            float tt = smooth(Math.min(1.0F, p.tiltShown));
            float[] lo = bot == null ? null : pourCorner(lastStation, tt, x, y, z);
            if (lo == null && bot != null) lo = PailRig.lipOffset(lastStation, tt, recScale);
            if (lo != null) {
                float x0 = x, z0 = z;
                float w = tt;                                                    // over the bottle as you lean (as at 00:57)
                x += (bot.x - lo[0] - x) * w;
                z += (bot.z - lo[2] - z) * w;
                alignOffX = x - x0; alignOffZ = z - z0;
                Vector3f cur = alignB == cbNow ? bot : bottleScene(lastStation, cbNow);
                if (cur != null) {
                    float ddx = x + lo[0] - cur.x, ddz = z + lo[2] - cur.z;
                    alignDist = (float) Math.sqrt(ddx * ddx + ddz * ddz);
                    if (alignDist <= (System.nanoTime() - alignedAt < 200_000_000L ? 4.0F : 2.6F)) { alignedAt = System.nanoTime(); pailOverBottle = cbNow; }
                }
            }
            offAt = 0L;
        } else if (ours && p.pail && lastStation != null && p.stage == 2) {          // a pot, or a bowl on the board
            // at a pot: the stream comes out of the corner you can see (the same one as on the board), and that
            // corner is brought over the pot's middle as it tips, so it pours into the pot (not over its front edge)
            float tt = smooth(Math.min(1.0F, p.tiltShown));
            float[] lo = pourCorner(lastStation, tt, x, y, z);
            if (lo != null && !Float.isNaN(rowMidX)) {
                x += (rowMidX - lo[0] - x) * tt;
                z += (rowMidZ - lo[2] - z) * tt;
            }
        } else if (ours && p.pail && (alignOffX != 0.0F || alignOffZ != 0.0F)) {
            // done pouring: let go of the bottle gently (no jump back to the hand), over about half a second
            long nowO = System.nanoTime();
            float dtO = offAt == 0L ? 0.016F : Math.min(0.05F, (nowO - offAt) / 1.0e9F);
            offAt = nowO;
            float kd = (float) Math.exp(-dtO * 6.0F);
            alignOffX *= kd; alignOffZ *= kd;
            if (Math.abs(alignOffX) < 0.01F && Math.abs(alignOffZ) < 0.01F) { alignOffX = 0.0F; alignOffZ = 0.0F; }
            x += alignOffX; z += alignOffZ;
        }
        if (ours && p.pail && lastStation != null) {
            // as in the preview: bucket, hand and arm turn as one piece about your hand, so the bucket swings round it
            float[] po = PailRig.pose(lastStation, smooth(Math.min(1.0F, p.tiltShown)), recScale);
            if (po != null) { uprightX = x; uprightY = y; uprightZ = z; x += po[0]; y += po[1]; z += po[2]; }
        }
        n.moveTo(x, y, z, t);
        Pail pl = pail;
        if (pl != null && pl.node == n && pl.liquid != null) pl.liquid.moveTo(x, y, z, t);
        if (ours) {
            if (p.pail && t <= 0.0F) calibrate(n, placedX, placedY, placedZ, recScale);   // last frame's place, now applied
            placedX = x; placedY = y; placedZ = z;
            if (p.liquid != null) p.liquid.moveTo(x, y, z, t);
            if (p.cork != null && p.corkOn) p.cork.moveTo(x, y, z, t);
        }
    }
    public static void bottleRot(NodeView n, float x, float y, float z, float t) {
        Pop p0 = pop;
        if (p0 != null && p0.node == n && p0.pail && lastStation != null) {
            // as in the preview: turned a little to sit square in your hand, and tipped toward its front-left corner
            float[] po = PailRig.pose(lastStation, smooth(Math.min(1.0F, p0.tiltShown)), recScale);
            if (po != null) {
                n.rotateTo(po[3], po[4], po[5], t);
                Pail pl0 = pail;
                if (pl0 != null && pl0.node == n && pl0.liquid != null) pl0.liquid.rotateTo(po[3], po[4], po[5], t);
                if (p0.liquid != null) p0.liquid.rotateTo(po[3], po[4], po[5], t);
                recRX = po[3]; recRY = po[4]; recRZ = po[5];
                return;
            }
        }
        if (p0 != null && p0.node == n) {
            if (p0.stage <= 1) p0.uprightRoll = z;                // upright, before you start tipping (buckets skip stage 1)
            if (p0.stage == 2 && !Float.isNaN(p0.uprightRoll)) {
                float full = z;                                   // the pour's own lean, scaled by how far you've turned
                z = p0.uprightRoll + (full - p0.uprightRoll) * Math.min(1.0F, p0.tiltShown / 0.85F);
            }
            if (p0.pail && leanFlip && !Float.isNaN(p0.uprightRoll)) z = p0.uprightRoll - (z - p0.uprightRoll);
            if (p0.pail) { rawRY = y; y += pailYawFix; }                         // turned so its side B is the one your hand holds
        }
        n.rotateTo(x, y, z, t);
        Pail pl = pail;
        if (pl != null && pl.node == n && pl.liquid != null) pl.liquid.rotateTo(x, y, z, t);
        recRX = x; recRY = y; recRZ = z;
        Pop p = pop;
        if (p != null && p.node == n) {
            if (p.liquid != null) p.liquid.rotateTo(x, y, z, t);
            if (p.cork != null && p.corkOn) {
                float wig = p.stage == 1 && p.twisted && !p.popped ? (float) Math.sin(System.nanoTime() / 1.0e9 * 38.0) * 9.0F : 0.0F;
                p.cork.rotateTo(x, y + wig, z, t);
            }
        }
    }
    public static void bottleScale(NodeView n, float s, float t) {
        Pop p = pop;
        boolean ours = p != null && p.node == n;
        if (ours) {
            if (p.pail) {
                if (p.station != null && BoardBowl.rowBottles(p.station) > 0) s *= PAIL_SIZE;   // smaller only over the board's bottles
                else if (p.station != null && isBoard(p.station)) s *= BOWL_PAIL_SIZE;          // over the bowl on the board: in between
                if (p.stage <= 2 || pailScale <= 0.0F) pailScale = s; else s = pailScale;   // never changes size after the pour
            }
            recScale = s;
            if (!p.pail) s *= shrink;
        }
        n.scaleTo(s, t);
        Pail pl = pail;
        if (pl != null && pl.node == n && pl.liquid != null) pl.liquid.scaleTo(s, t);
        if (ours) {
            if (p.liquid != null) p.liquid.scaleTo(s, t);
            if (p.cork != null) p.cork.scaleTo(s, t);
        }
    }
    /** Where the pour wants the bottle's middle, in the scene. */
    private static Vector3f bottleCentre() { return new Vector3f(recX, recY, recZ); }

    /** Replaces StationView.pourStream(...) in the pour: the stream starts from where the bottle really is. */
    public static void bottleStream(StationView st, String id, org.joml.Vector3fc from, org.joml.Vector3fc to, int color, float width, String land) {
        boolean running = System.nanoTime() - pailFedAt < 200_000_000L;
        if (pop != null && pop.stage == 2 && (pop.tilt < (pop.pail && running ? POUR_AT - 0.1F : POUR_AT) || traveling)) return;   // upright, or between bottles: nothing comes out
        Pop p = pop;
        boolean mine = p != null && (recNode == p.node || p.pail);
        if (mine) {
            // out of the bottle's mouth: the lip, turned the way the bottle is really turned, from where it really is
            try {
                Matrix4fc mm = p.node.sceneMatrix();
                Vector3f a = mm.transformPosition(p.pail ? new Vector3f(8.0F, 5.5F, 8.0F) : new Vector3f(8.0F, 6.0F, 8.0F));
                Vector3f lip = mm.transformPosition(p.pail ? new Vector3f(8.0F, 11.0F, 8.0F) : new Vector3f(8.0F, 11.6F, 8.0F));
                if (p.pail) {                                                    // a bucket pours from the rim's lowest corner
                    float[][] rim = {{3, 3}, {13, 3}, {3, 13}, {13, 13}, {2.5F, 8}, {13.5F, 8}, {8, 2.5F}, {8, 13.5F}};
                    Vector3f best = null;
                    for (float[] r : rim) {
                        Vector3f c = mm.transformPosition(new Vector3f(r[0], 11.0F, r[1]));
                        if (best == null || c.y < best.y) best = c;
                    }
                    if (best != null) lip = best;
                }
                Vector3f mouth = new Vector3f(placedX + (lip.x - a.x), placedY + (lip.y - a.y), placedZ + (lip.z - a.z));
                if (p.pail && pourLoOk && !Float.isNaN(uprightX)) {        // the corner you see pouring (same one lined up over the bottle)
                    mouth = new Vector3f(uprightX + pourLo[0], uprightY + pourLo[1], uprightZ + pourLo[2]);
                }
                float dx = mouth.x - from.x(), dz = mouth.z - from.z();
                from = mouth;
                if (p.pail && BoardBowl.rowBottles(p.station) > 0) {       // straight into the bottle being filled
                    Vector3f bot = lastStation == null ? null : bottleScene(lastStation, BoardBowl.currentBottle());
                    if (bot != null) {
                        // it falls straight down from the lip (never bending over to find the bottle), and only once
                        // the lip is really over the bottle's mouth
                        float ddx = from.x() - bot.x, ddz = from.z() - bot.z;
                        float lim = running ? 4.0F : 2.6F;
                        if (ddx * ddx + ddz * ddz > lim * lim) {
                            if (!streamGateLogged) { streamGateLogged = true; com.handsonextras.HO.debug("[HOD-STREAM] held back: corner " + (float) Math.sqrt(ddx * ddx + ddz * ddz) + " px from the bottle"); }
                            return;
                        }
                        to = new Vector3f(bot.x, bot.y + 4.5F, bot.z);                // down into the bottle's neck: no gap
                    }
                    else {
                        float mx0 = Float.isNaN(rowMidX) ? to.x() : rowMidX, mz0 = Float.isNaN(rowMidX) ? to.z() : rowMidZ;
                        float ty0 = Float.isNaN(boardTop) ? to.y() : boardTop;
                        to = new Vector3f(mx0 + BoardBowl.bucketTargetX(), ty0 + 6.5F, mz0 + BoardBowl.bucketTargetZ());
                    }
                } else if (p.pail) to = new Vector3f(from.x(), to.y(), from.z());  // into a pot or bowl: straight down from the corner
                else to = new Vector3f(to.x() + dx, to.y(), to.z() + dz);
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        if (BoardBowl.bucketRow && !mine) {
            float sh = BoardBowl.bucketShift, shz = BoardBowl.bucketShiftZ;
            from = new Vector3f(from.x() + sh, from.y(), from.z() + shz);
            to = new Vector3f(to.x() + sh, to.y(), to.z() + shz);
        }
        if (mine) color = p.color;
        if (mine && p.pail) { pailFedAt = System.nanoTime(); if (StreamLook.pailId == null) com.handsonextras.HO.debug("[HOD-STREAM] bucket stream id: " + id); StreamLook.pailId = id; }
        st.pourStream(id, from, to, color, width, land);
    }

    /** The drink's colour: potions by their potion colour, everything else as the mod already works it out. */
    /** Extra Delight's buckets: the colour of what's in each, taken from the liquid in its own bucket picture. */
    private static final java.util.Map<String, Integer> BUCKET_COLORS = mapOf(
            "extradelight:apple_cider_fluid_bucket", 0xc2a382,
            "extradelight:bbq_fluid_bucket", 0x1c0600,
            "extradelight:blood_chocolate_syrup_fluid_bucket", 0x732121,
            "extradelight:broth_fluid_bucket", 0xc2b776,
            "extradelight:cactus_juice_fluid_bucket", 0x6d9b46,
            "extradelight:caramel_sauce_fluid_bucket", 0x431500,
            "extradelight:cocoa_butter_fluid_bucket", 0xfddca0,
            "extradelight:cocoa_nut_butter_spread_fluid_bucket", 0x26160d,
            "extradelight:coffee_fluid_bucket", 0x6e4b3f,
            "extradelight:dark_chocolate_syrup_fluid_bucket", 0x412517,
            "extradelight:egg_mix_fluid_bucket", 0xac8743,
            "extradelight:egg_white_fluid_bucket", 0xb7b394,
            "extradelight:glow_berry_fluid_bucket", 0xdfa862,
            "extradelight:grapefruit_juice_fluid_bucket", 0xf5a45c,
            "extradelight:gravy_fluid_bucket", 0x371100,
            "extradelight:hot_cocoa_fluid_bucket", 0xa8745e,
            "extradelight:jam_fluid_bucket", 0xa12525,
            "extradelight:ketchup_fluid_bucket", 0x9f0000,
            "extradelight:lemon_juice_fluid_bucket", 0xe3d576,
            "extradelight:lime_juice_fluid_bucket", 0xb1cb77,
            "extradelight:marshmallow_fluff_fluid_bucket", 0xe1dbd4,
            "extradelight:mayo_fluid_bucket", 0xe0d9b1,
            "extradelight:melon_juice_fluid_bucket", 0xd08079,
            "extradelight:milk_chocolate_syrup_fluid_bucket", 0x6b4836,
            "extradelight:milkshake_fluid_bucket", 0xecebda,
            "extradelight:oil_fluid_bucket", 0xc9bb81,
            "extradelight:orange_juice_fluid_bucket", 0xfcc051,
            "extradelight:peanut_butter_fluid_bucket", 0x925b27,
            "extradelight:pickle_juice_fluid_bucket", 0x929d1e,
            "extradelight:sweet_berry_fluid_bucket", 0xda3939,
            "extradelight:tea_fluid_bucket", 0x714b3a,
            "extradelight:tomato_juice_fluid_bucket", 0xd54b37,
            "extradelight:vinegar_fluid_bucket", 0xd6d5c3,
            "extradelight:whipped_cream_fluid_bucket", 0xc9e3e8,
            "extradelight:white_chocolate_syrup_fluid_bucket", 0xfddca1);
    private static java.util.Map<String, Integer> mapOf(Object... kv) {
        java.util.Map<String, Integer> m = new java.util.HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], (Integer) kv[i + 1]);
        return m;
    }

    static Integer knownColor(ItemStack stack) {
        try {
            if (stack != null && !stack.isEmpty()) {
                ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
                return k == null ? null : BUCKET_COLORS.get(k.toString());
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return null;
    }
    public static int liquidColor(ItemStack stack) {
        Integer known = knownColor(stack);
        if (known != null) return 0xFF000000 | known;
        try {
            if (stack != null && stack.getItem() instanceof net.minecraft.world.item.PotionItem)
                return 0xFF000000 | net.minecraft.world.item.alchemy.PotionUtils.getColor(stack);
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return com.handsonextras.HO.liquidColor(stack);
    }

    /** Replaces Motion.frame(...) in PotBehavior: bottle pours get the cork off, the pour, the cork back on, and
     *  the trip into the bag. */
    public static boolean motionFrame(Object m, StationView st, float dt) {
        if (!com.handsonextras.HO.isPour(m)) return com.handsonextras.HO.frame(m, st, dt);
        if (m == cancelled) {                                    // ended: hide it and let the station move on
            clearStreams(st);
            try { ((NodeView) pourField(m, "node")).setVisible(false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            return false;
        }
        try {
            ItemStack full = (ItemStack) pourField(m, "full");
            boolean isPail = !com.handsonextras.Bottles.bottled(full);
            if (m != pourLogFor) { pourLogFor = m; com.handsonextras.HO.warn("[HOD-POUR] a pour starts: " + full + (isPail ? " (bucket, 3D buckets " + com.handsonextras.Config.threeDBuckets() + ")" : " (bottle, 3D bottles " + com.handsonextras.Config.handsOnPour() + ")") + " board " + isBoard(st)); }
            if (isPail && !com.handsonextras.Config.threeDBuckets()) return plainPour(m, st, dt);   // (3D buckets off: Hands-On's own bucket pour)
            if (isPail && !pailPour(m, full)) return com.handsonextras.HO.frame(m, st, dt);
            if (!isPail && m != bottleLogFor) { bottleLogFor = m; com.handsonextras.HO.warn("[HOD-BOTTLE] a bottle pour: 3D bottles " + (com.handsonextras.Config.handsOnPour() ? "on" : "off") + ", board " + isBoard(st) + ", bottles " + BoardBowl.bottlesOnBoard + ", poured " + BoardBowl.pouredBottles + ", dish showing " + BoardBowl.dishShowing); }
            if (!isPail && !com.handsonextras.Config.handsOnPour()) {       // (setting off: Hands-On's own pour; the board is told it's poured)
                if (m != plainPourSent && isBoard(st)) { plainPourSent = m; try { st.sendAction("hox_poured", new net.minecraft.nbt.CompoundTag()); } catch (Throwable ignored) { } }
                return plainPour(m, st, dt);
            }
            NodeView node = (NodeView) pourField(m, "node");
            if (isPail && (pop == null || pop.pour != m) && isBoard(st) && !BoardBowl.bowlDown()) {
                int have = BoardBowl.rowBottles(st);
                if (have < BUCKET_BOTTLES) {
                    int more = BUCKET_BOTTLES - have;
                    bottlesPopup(have);
                    if (blockLogAt == 0L || System.nanoTime() - blockLogAt > 3_000_000_000L) {
                        blockLogAt = System.nanoTime();
                        com.handsonextras.HO.debug("[HOD-BUCKET] not pouring: " + have + " bottle(s) on the board, a bucket needs " + BUCKET_BOTTLES);
                    }
                    try { node.setVisible(false); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                    // and the bucket comes off the board, back to you (it was sitting there as if it were a bottle)
                    long nowB = System.nanoTime();
                    if (m != bucketBackFor && nowB - bucketBackAt > 1_500_000_000L) {
                        bucketBackFor = m; bucketBackAt = nowB;
                        try { st.sendAction("take", new net.minecraft.nbt.CompoundTag()); com.handsonextras.HO.debug("[HOD-BUCKET] bucket taken back off the board"); }
                        catch (Throwable t) { com.handsonextras.HO.oops(t); com.handsonextras.HO.warn("[HOD-BUCKET] couldn't take the bucket back: " + t); }
                    }
                    return false;                                      // no pour, nothing filled
                }
            }
            if (!isPail && (pop == null || pop.pour != m) && isBoard(st)
                    && (BoardBowl.dishShowing || (BoardBowl.bottlesOnBoard > 0 && BoardBowl.bottlesOnBoard <= BoardBowl.pouredBottles))) {
                // Hands-On replays a sauce's pour when the layers shift (the last slice of bread, the dish appearing): already poured, so no second pour
                com.handsonextras.HO.warn("[HOD-BOTTLE] pour skipped: already poured (" + BoardBowl.pouredBottles + " of " + BoardBowl.bottlesOnBoard + ", dish " + BoardBowl.dishShowing + ")");
                try { node.setVisible(false); } catch (Throwable ignored) { }
                try { net.minecraft.nbt.CompoundTag at = new net.minecraft.nbt.CompoundTag(); st.sendAction("hox_poured", at); } catch (Throwable ignored) { }
                return false;
            }
            if (pop == null || pop.pour != m) {
                int color = (Integer) pourField(m, "color");
                Integer known = knownColor(full);
                if (known != null) {                               // Extra Delight's own colours, stream included
                    color = 0xFF000000 | known;
                    try { java.lang.reflect.Field cf = m.getClass().getDeclaredField("color"); cf.setAccessible(true); cf.setInt(m, color); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                }
                Pop p = new Pop(m, node, color);
                lastPailHX = Float.NaN; alignOffX = 0.0F; alignOffZ = 0.0F; alignB = -1; potLift = 0.0F; pailNormS = Float.NaN; pailSwapAt = 0L;
                tipSince = 0L; gateLogged = false; streamGateLogged = false; autoLogged = false; alignedAt = 0L; lastCb = -1; pailOverBottle = -1;
                java.util.Arrays.fill(bottleScrOk, false);
                pailFace = -1; backOk = false; gripFace = -1; gripOk = false; gripW = 0.0F; armT = 5.8F; armAlongOk = false; pailYawFix = 0.0F; yawTries = 0; yawAt = 0L; rawRY = Float.NaN; upX0 = Float.NaN; leanA = 0.0F; leanDecided = false;
                p.pail = isPail;
                p.station = st;
                if (!isPail && isBoard(st)) { try { st.sendAction("hox_pouring", new net.minecraft.nbt.CompoundTag()); } catch (Throwable ignored) { } }   // (the board: no other clicks until this pour is done)
                if (isPail) {
                    try {
                        Vector3f mid = (Vector3f) pourField(m, "middle");
                        java.util.function.DoubleSupplier land = (java.util.function.DoubleSupplier) pourField(m, "landY");
                        rowMidX = mid.x; rowMidZ = mid.z; boardTop = (float) land.getAsDouble();
                    } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                }
                lastPouredStack = full.copy();
                if (isPail) {
                    String model = "?";
                    try {
                        var mm = Minecraft.getInstance().getModelManager();
                        model = mm.getModel(PAIL) == mm.getMissingModel() ? "MISSING" : "loaded";
                    } catch (Throwable t) { com.handsonextras.HO.oops(t); model = "unknown (" + t + ")"; }
                    com.handsonextras.HO.debug("[HOD-BUCKET] pouring " + full + " colour=" + Integer.toHexString(color)
                            + " bottles=" + BoardBowl.rowBottles(st) + " bucket model " + model);
                }
                try {
                    java.lang.reflect.Field ff = m.getClass().getDeclaredField("flow");
                    ff.setAccessible(true);
                    int bottles = isPail ? BoardBowl.rowBottles(st) : 0;
                    ff.setFloat(m, bottles > 0 ? BOTTLE_SECONDS * bottles : POUR_SECONDS);   // a slow, steady pour; 2 s a bottle
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                try { p.holdAge = 0.3F + 0.2F + (Float) pourField(m, "flow") + 0.2F; } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                if (isPail) {                                      // a 3D bucket (Fresh Buckets' when that pack is on)
                    node.setVisual(Visual.ofModel(PAIL).withAnchor(PAIL_ANCHOR));
                    p.liquid = node(st, "bucket_liquid");
                    if (p.liquid != null) { p.liquid.setVisible(true); p.liquid.setEnabled(false); }
                    p.corkOn = false; p.popped = true; p.plugged = true;
                } else {
                node.setVisual(Visual.ofModel(BOTTLE_EMPTY).withAnchor(BOTTLE_ANCHOR).asTranslucent());
                p.liquid = node(st, "bottle_liquid");
                if (p.liquid != null) {
                    p.liquid.setVisual(Visual.ofModel(BOTTLE_DRINK).withAnchor(BOTTLE_ANCHOR).withTint(color).asTranslucent());
                    p.liquid.setVisible(true); p.liquid.setEnabled(false);
                }
                }
                p.cork = isPail ? null : node(st, "bottle_cork");
                if (p.cork != null) {
                    p.cork.setVisual(Visual.ofModel(CORK).withAnchor(BOTTLE_ANCHOR));
                    p.cork.setVisible(true); p.cork.setEnabled(false);
                }
                shrink = 1.0F;
                pop = p; popSince = System.nanoTime();
            }
            Pop p = pop;
            long now = System.nanoTime();
            boolean going = true;
            boolean here = true;
            try { here = st.isFocused(); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            if (here != p.shownHere) {                                 // walked away: hide it, and it waits for you
                p.shownHere = here;
                node.setVisible(here);
                if (p.liquid != null) p.liquid.setVisible(here && p.level > 0);
                if (p.cork != null && !here) p.cork.setVisible(false);
            }
            if (!here) { callOff(p); return false; }               // not at the board: called off
            switch (p.stage) {
                case 0 -> { going = com.handsonextras.HO.frame(m, st, dt); if (com.handsonextras.HO.motionAge(m) >= 0.3F) { p.stage = p.pail ? 2 : 1; p.t1 = now; } }
                case 1 -> {                                         // hold still over the pot: the cork comes off
                    com.handsonextras.HO.frame(m, st, 0.0F);
                    float t = (now - p.t1) / 1.0e9F;
                    if (t > REACH_T && !p.twisted) { p.twisted = true; playAt(st, S_TWIST, 0.5F, 1.6F); }
                    if (t >= POP_AT && !p.popped) {
                        p.popped = true; p.corkOn = false;
                        playAt(st, S_POP, 1.0F, 1.0F); playAt(st, S_POP2, 0.6F, 1.7F);
                    }
                    if (t >= POP_T) p.stage = 2;
                }
                case 2 -> {                                         // you tip it: turn the arm with the mouse
                    long noHands = p.pail ? 3_000_000_000L : 400_000_000L;     // a bucket: only if your hands are really gone
                    boolean boardPail = p.pail && isBoard(st);              // at the board: only ever you pour it
                    if (!boardPail && now - handsOkAt > noHands) {           // no hands drawn: pour by itself
                        if (p.pail && !autoLogged) { autoLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] no hands drawn for 3 s: pouring by itself"); }
                        p.tilt = 1.0F; p.tiltShown = 1.0F; traveling = false;
                    }
                    float tip0 = 0.3F, tipEnd = 0.5F, flowEnd = p.holdAge - 0.2F;
                    if (com.handsonextras.HO.motionAge(m) < tipEnd) {
                        com.handsonextras.HO.setAge(m, Math.min(tipEnd, tip0 + (tipEnd - tip0) * Math.min(1.0F, p.tiltShown / 0.85F) + 0.0001F));
                        com.handsonextras.HO.frame(m, st, 0.0F);
                    } else if (com.handsonextras.HO.motionAge(m) < flowEnd) {
                        boolean tipped = p.tilt >= POUR_AT && !traveling;
                        if (!tipped) tipSince = 0L; else if (tipSince == 0L) tipSince = now;
                        boolean rowPour = p.pail && BoardBowl.rowBottles(st) > 0;
                        boolean over = now - alignedAt < 150_000_000L;
                        boolean streamIn = !rowPour || over || (tipSince != 0L && now - tipSince > 6_000_000_000L);
                        if (rowPour && tipped && !over && !gateLogged && tipSince != 0L && now - tipSince > 1_000_000_000L) {
                            gateLogged = true;
                            com.handsonextras.HO.debug("[HOD-BUCKET] tipped 1 s but the corner is " + alignDist + " px from bottle " + BoardBowl.currentBottle() + " (lined up on " + alignB + ")");
                        }
                        if (over) gateLogged = false;
                        if (tipped && streamIn) going = com.handsonextras.HO.frame(m, st, dt);   // pouring only while tipped over a bottle
                        else com.handsonextras.HO.frame(m, st, 0.0F);
                    } else going = com.handsonextras.HO.frame(m, st, dt);                              // empty: it stands back up
                    if (com.handsonextras.HO.motionAge(m) >= p.holdAge) { p.stage = 3; p.t3 = now; }
                }
                case 3 -> {                                         // stood back up: the cork goes back in
                    com.handsonextras.HO.frame(m, st, 0.0F);
                    if (p.tiltShown > 0.15F) p.t3 = now;             // wait for the arm to turn back first
                    float t = (now - p.t3) / 1.0e9F;
                    if (t >= 0.55F && !p.plugged) {
                        p.plugged = true; p.corkOn = true;
                        if (p.cork != null) {                        // snap it back onto the neck
                            p.cork.moveTo(placedX, placedY, placedZ, 0.0F);
                            p.cork.rotateTo(recRX, recRY, recRZ, 0.0F);
                        }
                        playAt(st, S_PLUG, 0.8F, 0.9F); playAt(st, S_TWIST, 0.4F, 1.3F);
                    }
                    if (t >= RECORK_T || (p.pail && p.tiltShown <= 0.15F)) { p.stage = 4; p.t4 = now; }
                }
                default -> {                                        // the hand takes it to the bag
                    going = com.handsonextras.HO.frame(m, st, dt * AWAY_SLOW);
                    float t = (now - p.t4) / 1.0e9F;
                    shrink = Math.max(0.0F, 1.0F - Math.max(0.0F, t - 1.0F) / 0.45F);
                    if (p.pail) { if (shrink <= 0.0F) node.setVisible(false); }   // a bucket: same size, just gone into the bag
                    else node.scaleTo(recScale * shrink, 0.0F);                // sinking into the bag
                    if (p.cork != null) p.cork.scaleTo(recScale * shrink, 0.0F);
                    if (shrink <= 0.0F && !p.bagged) { p.bagged = true; bagSound(st, S_STUFF, 0.8F, 1.0F); wobble = Math.max(wobble, 0.7F); }
                }
            }
            if (p.liquid != null && !p.emptySet) {
                float flow = POUR_SECONDS;
                try { flow = (Float) pourField(m, "flow"); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                float left = 1.0F - Math.max(0.0F, Math.min(1.0F, (com.handsonextras.HO.motionAge(m) - 0.5F) / flow));
                int level = Math.max(0, Math.min(10, (int) Math.ceil(left * 10.0F - 0.001F)));
                if (level != p.level) {
                    p.level = level;
                    if (level == 0) p.liquid.setVisible(false);
                    else if (p.pail) {
                        p.liquid.setVisual(Visual.ofModel(new ResourceLocation("handson_delight", "diegesis/bucket/liquid_" + level))
                                .withAnchor(PAIL_ANCHOR).withTint(p.color).asTranslucent());
                        p.liquid.setVisible(true);
                    }
                    else p.liquid.setVisual(Visual.ofModel(new ResourceLocation("handson_delight", "diegesis/bottle/bottle_drink_" + level))
                            .withAnchor(BOTTLE_ANCHOR).withTint(p.color).asTranslucent());
                }
            }
            if (!p.emptySet && Boolean.TRUE.equals(pourField(m, "emptied"))) {
                if (p.pail) {
                    node.setVisual(Visual.ofModel(PAIL).withAnchor(PAIL_ANCHOR));
                    node.scaleTo(pailScale > 0.0F ? pailScale : recScale, 0.0F);   // the same size, right away
                    pailSwapAt = System.nanoTime();
                }
                else node.setVisual(Visual.ofModel(BOTTLE_EMPTY).withAnchor(BOTTLE_ANCHOR).asTranslucent());
                if (p.liquid != null) p.liquid.setVisible(false);        // all poured out
                p.emptySet = true;
            }
            {                                                       // how much is out (for the board's bowl)
                float flow = POUR_SECONDS;
                try { flow = (Float) pourField(m, "flow"); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                float share = Math.max(0.0F, Math.min(1.0F, (com.handsonextras.HO.motionAge(m) - 0.5F) / flow));
                if (p.emptySet || p.stage >= 3) share = 1.0F;
                pourShare = share; pouring = true; pourColor = p.color;
            }
            if (!going && !p.away && p.station != null && isBoard(p.station)) {
                if (!p.pail) BoardBowl.pouredBottles = Math.max(BoardBowl.pouredBottles, BoardBowl.bottlesOnBoard);
                net.minecraft.nbt.CompoundTag at = new net.minecraft.nbt.CompoundTag();
                try { p.station.sendAction(p.pail ? "assemble" : "hox_poured", at); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
                com.handsonextras.HO.debug("[HOD-POUR] poured (" + (p.pail ? "bucket" : "bottle") + "): the board can make the dish now");
            }
            if (!going) endBottle(p);
            return going;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (!loggedPop) { loggedPop = true; com.handsonextras.HO.debug("[HOD-BOTTLE] " + t); t.printStackTrace(); }
            return com.handsonextras.HO.frame(m, st, dt);
        }
    }
    private static boolean loggedPop;
    private static Object plainPourSent, bottleLogFor, pourLogFor, plainSkipped;
    /** Hands-On's own pour (3D bottles / buckets off), but only once: Hands-On plays it again each time something more goes on the board. */
    private static boolean plainPour(Object m, StationView st, float dt) throws Exception {
        if (isBoard(st) && (m == plainSkipped || BoardBowl.liquidsOnBoard > 0 && BoardBowl.liquidsOnBoard <= BoardBowl.pouredLiquids)) {
            if (m != plainSkipped) { plainSkipped = m; com.handsonextras.HO.warn("[HOD-POUR] Hands-On's pour played again: skipped (already poured)"); }
            try { ((NodeView) pourField(m, "node")).setVisible(false); } catch (Throwable ignored) { }
            return false;
        }
        boolean going = com.handsonextras.HO.frame(m, st, dt);
        if (!going && isBoard(st)) BoardBowl.pouredLiquids = Math.max(BoardBowl.pouredLiquids, BoardBowl.liquidsOnBoard);
        return going;
    }

    // ======================================================================================== 3D buckets
    // A bucket being poured is drawn as a real 3D bucket: the model "diegesis/bucket/bucket" takes the game's own
    // bucket model as its parent, so with a 3D bucket pack on (Fresh Buckets) it is that pack's bucket. What's in it
    // is a surface of its own, tinted, sinking as it pours.
    private static final ResourceLocation PAIL = new ResourceLocation("handson_delight", "diegesis/bucket/bucket");
    private static final Vector3f PAIL_ANCHOR = new Vector3f(8.0F, 5.5F, 8.0F);
    private static final class Pail { final Object pour; final NodeView node; final int color; NodeView liquid; int level = -1; boolean emptied; Pail(Object p, NodeView n, int c) { pour = p; node = n; color = c; } }
    private static Pail pail;
    private static java.lang.reflect.Method mIsBucket;

    private static boolean pailPour(Object m, ItemStack full) {
        try {
            if (mIsBucket == null) { mIsBucket = m.getClass().getDeclaredMethod("isBucket", ItemStack.class); mIsBucket.setAccessible(true); }
            if ((Boolean) mIsBucket.invoke(null, full)) return true;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        try {
            ResourceLocation k = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(full.getItem());
            return k != null && k.getPath().endsWith("bucket");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }


    private static final float BOTTLE_SECONDS = 2.0F;
    private static final float BOWL_PAIL_SIZE = 0.54F;    // the bucket over the board's bowl (the board is drawn bigger than a pot)
    private static final float PAIL_SIZE = 0.45F;         // the bucket smaller than the pour makes it, so you can see past it
    static volatile ItemStack lastPouredStack;
    static volatile boolean traveling;                     // the bucket is on its way to the next bottle
    static void corkSound(StationView st, int i) {
        playAt(st, S_PLUG, 0.8F, 1.0F + i * 0.06F);
        playAt(st, S_POP, 0.6F, 1.5F + i * 0.05F);
    }
    // The scene's nodes report where they are in their own space (sceneMatrix); the pour moves things in scene pixels.
    // The bucket is in both: from it, work out the one from the other, then find each bottle exactly.
    private static float calS = Float.NaN, calTX, calTY, calTZ;
    private static float calPX = Float.NaN, calPY, calPZ, calOX, calOY, calOZ;
    private static boolean calOk, calLogged;
    private static void calibrate(NodeView n, float px, float py, float pz, float scale) {
        try {
            Matrix4fc m = n.sceneMatrix();
            Vector3f o = m.transformPosition(new Vector3f(0, 0, 0)), x = m.transformPosition(new Vector3f(1, 0, 0));
            float len = (float) Math.sqrt((x.x - o.x) * (x.x - o.x) + (x.y - o.y) * (x.y - o.y) + (x.z - o.z) * (x.z - o.z));
            if (scale <= 1e-4F || len <= 1e-6F) return;
            float s = len / scale;
            // check the two really line up (same directions): when the bucket moves, its origin must move the same way
            if (!Float.isNaN(calPX)) {
                float dpx = px - calPX, dpy = py - calPY, dpz = pz - calPZ, dox = o.x - calOX, doy = o.y - calOY, doz = o.z - calOZ;
                float lp = (float) Math.sqrt(dpx * dpx + dpy * dpy + dpz * dpz), lo = (float) Math.sqrt(dox * dox + doy * doy + doz * doz);
                if (lp > 0.5F && lo > 1e-6F) {
                    float dot = (dpx * dox + dpy * doy + dpz * doz) / (lp * lo);
                    calOk = dot > 0.97F;
                    if (!calLogged) { calLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] scene check: scale=" + s + " direction match=" + dot); }
                }
            }
            calPX = px; calPY = py; calPZ = pz; calOX = o.x; calOY = o.y; calOZ = o.z;
            if (!calOk) { calS = Float.NaN; return; }
            calS = s; calTX = o.x - s * px; calTY = o.y - s * py; calTZ = o.z - s * pz;
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }
    /** A node's origin in the pour's scene pixels, or null until calibrated. */
    static Vector3f sceneOf(NodeView n) {
        if (Float.isNaN(calS) || n == null) return null;
        Vector3f o = n.sceneMatrix().transformPosition(new Vector3f(0, 0, 0));
        return new Vector3f((o.x - calTX) / calS, (o.y - calTY) / calS, (o.z - calTZ) / calS);
    }
    static Vector3f bottleScene(StationView st, int b) {
        return st.node("bb_btl_" + b).map(HandCursor::sceneOf).orElse(null);
    }

    static volatile float pourShare; static volatile boolean pouring; static volatile int pourColor = 0xFFFFFF;
    private static void endBottle(Pop p) {
        pouring = false;
        pourLoOk = false; pourIdx = -1; alignOffX = 0.0F; alignOffZ = 0.0F; alignB = -1; pailOverBottle = -1;
        armOff(p);
        if (p.pail && p.node != null) p.node.setVisible(false);     // the bucket's in the bag: nothing left floating
        if (p.liquid != null) p.liquid.setVisible(false);
        if (p.cork != null) p.cork.setVisible(false);
        shrink = 1.0F;
        pop = null;
    }

    private static void playAt(StationView st, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        try { if (s != null) st.playSound(s, null, vol, pitch); } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
    }

    /** The hands while a bottle is used. Returns false when no bottle is in use (draw the normal hand). */
    private static boolean popHands(GuiGraphics g, Minecraft mc, StationView st, int mx, int my) {
        long now = System.nanoTime();
        float dt = lastHandsFrame == 0 ? 0.016F : Math.min(0.05F, (now - lastHandsFrame) / 1.0e9F);
        lastHandsFrame = now;
        Pop p = pop;
        if (p != null && (p.away || (p.station != null && p.station != st))) p = null;   // not this station's pour
        if (p == null || st == null) {
            armsOut = Math.max(0.0F, armsOut - 0.08F); armsLean = 0.0F;   // arms back to normal, gently
            heldValid = false;
            bPinned = false;
            if (handsBusy) { handsBusy = false; returning = now; }
            return false;
        }
        try {
            float gw = g.guiWidth(), gh = g.guiHeight();
            // the real mouse stays under the right hand (like the ladle); only how far it moves counts
            double gsc = mc.getWindow().getGuiScale();
            double[] raw = rawMouse();
            mouseDX = 0.0F;
            if (raw != null) {
                if (!bPinned) { bPinned = true; bLastX = raw[0]; bLastY = raw[1]; }
                mouseDX = (float) ((raw[0] - bLastX) / gsc);
                if (Math.abs(mouseDX) < 0.75F) mouseDX = 0.0F;                 // hand tremor / rounding
                if (p.stage == 2 && !loggedPin) {
                    loggedPin = true;
                    com.handsonextras.HO.debug("[HOD-BOTTLE] pin: raw=" + raw[0] + "," + raw[1] + " last=" + bLastX + "," + bLastY + " scale=" + gsc);
                }
            }
            Vector3f want = bottleCentre();
            float[] b = toScreen(st, "bottle", want.x, want.y, want.z, gw, gh);
            if (b == null) b = new float[]{gw * 0.5F, gh * 0.45F};
            if (!handsBusy) { handsBusy = true; carryX = mx; carryY = my; leftX = gw * 0.02F; leftY = gh + 30.0F; }
            // pixels per scene unit here, for how far the cork sits above the bottle's middle on screen
            float ppu = 9.0F;
            Optional<Vector3f> q0 = st.screenOn(carryX / gw, carryY / gh, want.y), q1 = st.screenOn((carryX + 10.0F) / gw, carryY / gh, want.y);
            if (q0.isPresent() && q1.isPresent()) {
                float d = (float) Math.hypot(q1.get().x - q0.get().x, q1.get().z - q0.get().z);
                if (d > 1e-4F) ppu = 10.0F / d;
            }
            float corkUp = 6.0F * recScale * ppu * 0.8F;
            float k = Math.min(1.0F, dt * 14.0F);

            // ---- where the bottle is (the right hand holds it)
            boolean overRow = p.pail && BoardBowl.rowBottles(st) > 0;
            liftNow += ((overRow && p.stage == 2 ? 1.0F : 0.0F) - liftNow) * Math.min(1.0F, dt * 4.0F);
            if (overRow && p.stage == 2) {                                   // over one bottle after another
                float tx = BoardBowl.bucketTargetX(), tz = BoardBowl.bucketTargetZ();
                int cbT = BoardBowl.currentBottle();
                boolean nextOne = lastCb >= 0 && cbT != lastCb;
                if (nextOne || Math.abs(tx - lastTX) > 0.5F || Math.abs(tz - lastTZ) > 0.5F) {   // the next bottle: go there (not a jitter)
                    travelUntil = now + (long) (TRAVEL_SECONDS * 1.0e9F);
                    if (!Float.isNaN(lastTX) || nextOne) {                     // that one's full: stand it up, then tip it again
                        p.turn = 0.0F; p.tilt = 0.0F; tipSince = 0L;
                        com.handsonextras.HO.debug("[HOD-BUCKET] bottle " + lastCb + " full: standing up, on to bottle " + cbT);
                    }
                    lastTX = tx; lastTZ = tz;
                }
                lastCb = cbT;
                Vector3f bot = bottleScene(st, BoardBowl.currentBottle());
                float hy, ox, oz;
                if (bot != null) { rowHoldY = bot.y + 12.5F;   /* held higher: you can see it pour */ hy = want.y + (rowHoldY - want.y) * liftNow; ox = bot.x; oz = bot.z; }
                else {
                    hy = Float.isNaN(boardTop) ? want.y : want.y + (boardTop + ROW_HOLD - want.y) * liftNow;
                    ox = (Float.isNaN(rowMidX) ? want.x : rowMidX) + tx; oz = (Float.isNaN(rowMidX) ? want.z : rowMidZ) + tz;
                }
                float[] over = toScreen(st, "row", ox, hy, oz, gw, gh);
                if (over != null) {
                    int cb = BoardBowl.currentBottle();
                    if (cb >= 0 && cb < 4 && !traveling) { bottleScr[cb][0] = over[0]; bottleScr[cb][1] = over[1]; bottleScrOk[cb] = true; }
                    float mk = Math.min(1.0F, dt * 7.0F);
                    float tl = smooth(p.tiltShown);                          // tipped: the lip (not the middle) over the bottle
                    float wx = over[0] - lipDX * tl, wy = over[1] - 10.0F * (1.0F - tl) - (lipDY + 4.0F) * tl;
                    carryX += (wx - carryX) * mk;
                    carryY += (wy - carryY) * mk;
                }
            } else { lastTX = Float.NaN; lastTZ = Float.NaN; lastCb = -1; }
            traveling = overRow && p.stage == 2 && now < travelUntil;
            if (p.pail) StreamLook.pouring(p.stage == 2 && p.tiltShown > 0.55F && !traveling);   // (tipped back, or off to the next bottle: the stream stops now)
            boolean atPot = p.pail && !overRow;                               // a pot, or a bowl on the board
            potLift += ((atPot && p.stage >= 1 && p.stage <= 3 ? 1.0F : 0.0F) - potLift) * Math.min(1.0F, dt * 4.0F);
            if (p.stage == 0) { carryX += (b[0] - carryX) * k; carryY += (b[1] - carryY) * k; }   // carried in; then held still
            else if (atPot && p.stage <= 3) {                                // at a pot: lifted up above the rim
                float[] up = toScreen(st, "potHold", want.x, want.y + POT_LIFT * potLift, want.z, gw, gh);
                if (up != null) { float kk = Math.min(1.0F, dt * 8.0F); carryX += (up[0] - carryX) * kk; carryY += (up[1] - carryY) * kk; }
            }
            else if (p.stage == 4) {
                int[] bag = bagTarget();
                float tx = bag != null ? bag[0] : gw * 0.85F, ty = bag != null ? bag[1] : gh * 0.6F;
                // a smooth arc to the bag: ease along the way, lifting a little in the middle
                if (Float.isNaN(p.awayX0)) { p.awayX0 = carryX; p.awayY0 = carryY; }
                float tt = smooth(Math.min(1.0F, ((now - p.t4) / 1.0e9F) / 0.95F));
                carryX = lerp(p.awayX0, tx, tt);
                carryY = lerp(p.awayY0, ty, tt) - (float) Math.sin(tt * Math.PI) * 18.0F;
            }
            if (p.pail && p.stage <= 3) {                                    // never so high or wide the arms leave the screen
                carryX = Math.max(gw * 0.22F, Math.min(gw * 0.78F, carryX));
                carryY = Math.max(gh * 0.30F, Math.min(gh * 0.85F, carryY));
            }
            float sx = carryX, sy = carryY;
            heldSX = sx; heldSY = sy; heldValid = true;
            float side = p.pail ? 10.0F * recScale * ppu * 0.55F : 0.0F;      // half a bucket across, on screen
            // which way the bucket's walls face on screen: its own up, turned as it tips (the hands go on the walls)
            float wallX = 1.0F, wallY = 0.0F;
            if (p.pail) {
                try {
                    Matrix4fc bm = p.node.sceneMatrix();
                    Vector3f c0 = bm.transformPosition(new Vector3f(8.0F, 5.5F, 8.0F)), c1 = bm.transformPosition(new Vector3f(13.0F, 5.5F, 8.0F));
                    // the bucket's own sideways line, moved to where it is (only the difference counts)
                    float[] s0 = toScreen(st, "pail0", placedX, placedY, placedZ, gw, gh);
                    float[] s1 = toScreen(st, "pail1", placedX + (c1.x - c0.x), placedY + (c1.y - c0.y), placedZ + (c1.z - c0.z), gw, gh);
                    if (s0 != null && s1 != null) {
                        float ux = s1[0] - s0[0], uy = s1[1] - s0[1], ul = (float) Math.hypot(ux, uy);
                        if (ul > 0.5F) {
                            if (p.wallSign == 0) p.wallSign = ux >= 0 ? 1 : -1;          // decided once: right hand, right wall
                            wallX = ux / ul * p.wallSign; wallY = uy / ul * p.wallSign;
                            pailHalf = ul;                                               // the wall is 5 px out: half the bucket
                        }
                        pailCX = s0[0]; pailCY = s0[1]; pailCOk = true;
                        {
                            int nh = 0;
                            for (int ix = 0; ix < 2; ix++) for (int iy = 0; iy < 2; iy++) for (int iz = 0; iz < 2; iz++) {
                                Vector3f c = bm.transformPosition(new Vector3f(ix == 0 ? 3 : 13, iy == 0 ? 0 : 11, iz == 0 ? 3 : 13));
                                float[] sc2 = toScreen(st, "hull", placedX + (c.x - c0.x), placedY + (c.y - c0.y), placedZ + (c.z - c0.z), gw, gh);
                                if (sc2 != null) { hullX[nh] = sc2[0]; hullY[nh] = sc2[1]; nh++; }
                            }
                            hullN = nh;
                        }
                        if (p.tiltShown < 0.04F) {                                   // how far right the bucket really reaches on screen
                            float ext = 0.0F;
                            float[][] cs = {{13, 0, 3}, {13, 0, 13}, {13, 11, 3}, {13, 11, 13}};
                            for (float[] kc : cs) {
                                Vector3f c = bm.transformPosition(new Vector3f(kc[0], kc[1], kc[2]));
                                float[] sk2 = toScreen(st, "pailR", placedX + (c.x - c0.x), placedY + (c.y - c0.y), placedZ + (c.z - c0.z), gw, gh);
                                if (sk2 != null) ext = Math.max(ext, sk2[0] - s0[0]);
                            }
                            if (ext > 1.0F) pailRight = ext;
                        }
                        Vector3f cr = bm.transformPosition(new Vector3f(8.0F, 11.0F, 8.0F));
                        float[] srim = toScreen(st, "pailUp", placedX + (cr.x - c0.x), placedY + (cr.y - c0.y), placedZ + (cr.z - c0.z), gw, gh);
                        if (srim != null) {
                            float vx = srim[0] - s0[0], vy = srim[1] - s0[1];
                            if (p.tiltShown < 0.04F || Float.isNaN(upX0)) { upX0 = vx; upY0 = vy; }
                            leanA = (float) (Math.atan2(vy, vx) - Math.atan2(upY0, upX0));
                            while (leanA > Math.PI) leanA -= (float) (2 * Math.PI);
                            while (leanA < -Math.PI) leanA += (float) (2 * Math.PI);
                            // it must lean to the left: if its rim swings right instead, tip it the other way from now on
                            if (!leanDecided && p.stage == 2 && p.tiltShown > 0.3F) {
                                leanDecided = true;
                                if (vx - upX0 > 2.0F) { leanFlip = !leanFlip; com.handsonextras.HO.debug("[HOD-BUCKET] lean flipped to the left"); }
                            }
                        }
                        {
                            // n = the side's outward direction, t = along the side (into the screen), in the bucket's own units
                            float[][] nrm = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
                            if (p.tiltShown < 0.04F) {                                   // upright: which side is on your right, which way is "in"
                                float bestX = -1e9F; int bf = -1;
                                for (int f = 0; f < 4; f++) {
                                    Vector3f c = bm.transformPosition(new Vector3f(8 + nrm[f][0] * 5, 5.5F, 8 + nrm[f][2] * 5));
                                    float[] sf = toScreen(st, "gF", placedX + (c.x - c0.x), placedY + (c.y - c0.y), placedZ + (c.z - c0.z), gw, gh);
                                    if (sf != null && sf[0] > bestX) { bestX = sf[0]; bf = f; }
                                }
                                if (bf >= 0) {
                                    gripFace = bf;
                                    float tx0 = nrm[bf][2], tz0 = -nrm[bf][0];           // along the side
                                    Vector3f a1 = bm.transformPosition(new Vector3f(8 + tx0 * 3, 7.5F, 8 + tz0 * 3));
                                    Vector3f a2 = bm.transformPosition(new Vector3f(8 - tx0 * 3, 7.5F, 8 - tz0 * 3));
                                    float[] gs1 = toScreen(st, "gT1", placedX + (a1.x - c0.x), placedY + (a1.y - c0.y), placedZ + (a1.z - c0.z), gw, gh);
                                    float[] gs2 = toScreen(st, "gT2", placedX + (a2.x - c0.x), placedY + (a2.y - c0.y), placedZ + (a2.z - c0.z), gw, gh);
                                    if (gs1 != null && gs2 != null) gripIn = gs1[1] < gs2[1] ? 1 : -1;   // "in" = further up the screen
                                }
                            }
                            if (gripFace >= 0) {
                                float[] n = nrm[gripFace];
                                float tx0 = n[2] * gripIn, tz0 = -n[0] * gripIn;
                                // the fingertips: on the side's surface (5 out) + half the arm's thickness + a hair, halfway in, upper half
                                float out = 5.0F + armT * 0.5F + 0.2F;
                                Vector3f gp = bm.transformPosition(new Vector3f(8 + n[0] * out + tx0 * 3.5F, 7.5F, 8 + n[2] * out + tz0 * 3.5F));
                                float[] sg = toScreen(st, "grip", placedX + (gp.x - c0.x), placedY + (gp.y - c0.y), placedZ + (gp.z - c0.z), gw, gh);
                                gripWX = placedX + (gp.x - c0.x); gripWY = placedY + (gp.y - c0.y); gripWZ = placedZ + (gp.z - c0.z);
                                if (sg != null) { gripSX = sg[0]; gripSY = sg[1]; gripOk = true; }
                                // the arm runs back along that side, flat against it (toward you and a little down), fixed to
                                // the bucket: so the hand stays locked on the side however it tips
                                float bx = 8 + n[0] * out + tx0 * 3.5F - tx0 * 9.3F, by = 7.5F - 3.7F, bz = 8 + n[2] * out + tz0 * 3.5F - tz0 * 9.3F;
                                Vector3f gb = bm.transformPosition(new Vector3f(bx, by, bz));
                                float[] sb = toScreen(st, "gripBack", placedX + (gb.x - c0.x), placedY + (gb.y - c0.y), placedZ + (gb.z - c0.z), gw, gh);
                                backWX = placedX + (gb.x - c0.x); backWY = placedY + (gb.y - c0.y); backWZ = placedZ + (gb.z - c0.z);
                                if (sb != null) { backSX = sb[0]; backSY = sb[1]; }
                                if (sg != null && sb != null && Math.hypot(sb[0] - sg[0], sb[1] - sg[1]) > 0.5) {
                                    armAlong = (float) Math.atan2(-(sb[0] - sg[0]), sb[1] - sg[1]);
                                    armAlongOk = true;
                                }
                                if (p.tiltShown < 0.04F) {
                                    // how big one bucket pixel is on screen (measured across the side, upright), so the arm can be
                                    // your normal arm's width: that many bucket pixels thick
                                    Vector3f g1 = bm.transformPosition(new Vector3f(8 + n[0] * 8.1F + tx0 * 3.5F, 7.5F, 8 + n[2] * 8.1F + tz0 * 3.5F));
                                    Vector3f gq = bm.transformPosition(new Vector3f(8 + n[0] * 13.9F + tx0 * 3.5F, 7.5F, 8 + n[2] * 13.9F + tz0 * 3.5F));
                                    float[] sw1 = toScreen(st, "gripW1", placedX + (g1.x - c0.x), placedY + (g1.y - c0.y), placedZ + (g1.z - c0.z), gw, gh);
                                    float[] sq = toScreen(st, "gripW", placedX + (gq.x - c0.x), placedY + (gq.y - c0.y), placedZ + (gq.z - c0.z), gw, gh);
                                    if (sw1 != null && sq != null) {
                                        float perPx = (float) Math.hypot(sq[0] - sw1[0], sq[1] - sw1[1]) / 5.8F;
                                        if (perPx > 0.2F) {
                                            float fullW = Math.max(36.0F, gh * 0.17F);              // your arm when you're not holding it
                                            armT = Math.max(5.8F, Math.min(16.0F, fullW / perPx));
                                            gripW = perPx * armT;
                                        }
                                    }
                                }
                            }
                        }
                        float[][] faces = {{13.6F, 8}, {2.4F, 8}, {8, 13.6F}, {8, 2.4F}};
                        pailFace = 0;                                                // side B (+x): the hand's side
                        if (pailFace >= 0) {
                            Vector3f c = bm.transformPosition(new Vector3f(faces[pailFace][0], 5.5F, faces[pailFace][1]));
                            float[] sf = toScreen(st, "pailF", placedX + (c.x - c0.x), placedY + (c.y - c0.y), placedZ + (c.z - c0.z), gw, gh);
                            if (sf != null) { backX = sf[0]; backY = sf[1]; backOk = true; }
                        }
                        // the rim's lowest corner (where it pours from), on screen, from the bucket's middle
                        float[][] rim = {{3, 3}, {13, 3}, {3, 13}, {13, 13}, {2.5F, 8}, {13.5F, 8}, {8, 2.5F}, {8, 13.5F}};
                        Vector3f best = null;
                        for (float[] r : rim) { Vector3f c = bm.transformPosition(new Vector3f(r[0], 11.0F, r[1])); if (best == null || c.y < best.y) best = c; }
                        float[] sl = best == null ? null : toScreen(st, "pailLip", placedX + (best.x - c0.x), placedY + (best.y - c0.y), placedZ + (best.z - c0.z), gw, gh);
                        // the lip from where the hand carries it (the bucket swings round the hand as it tips, so the
                        // bucket's own middle has moved; lining the lip up over the bottle must go by the carry point)
                        if (sl != null) { lipDX = sl[0] - carryX; lipDY = sl[1] - carryY; }
                    }
                } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            }
            float rbob = 0.0F;                                               // (no bobbing: the arm holds still while it pours)
            // a bucket: right hand on its right side, left hand on its left side, level with each other (screen sides,
            // whichever way the bucket is tipped, so neither arm ever crosses over it)
            float rx = sx + 1.0F + side * wallX, ry = sy + 2.0F + side * wallY + rbob;
            if (p.pail) {
                // both hands on the bucket's sides, a wide grip apart; as you tip it the pair turns with it smoothly
                if (pailHalf > 1.0F) pailW += (Math.max(34.0F, pailHalf * 1.5F) - pailW) * Math.min(1.0F, dt * 3.0F);
                float a = (float) Math.toRadians(35.0F) * smooth(p.tiltShown);   // one hand on the right side;
                float hx = pailW * 0.75F * (float) Math.cos(a), hy = -pailW * 0.75F * (float) Math.sin(a);   // it rises as you tip
                rx = sx + hx; ry = sy + 2.0F + hy + rbob;
                if (pailCOk && backOk && p.stage <= 3) {     // (going into the bag: just the plain carry, nothing jumping)
                    // one hand flat against the bucket's back (the face toward you), halfway up; it turns with the
                    // bucket as you tip it, so the hand rolls over with it
                    // the hand flat on the bucket's right side (as you see it), turning with it as it leans left
                    float hw = Math.max(8.0F, side * 1.05F), ca = (float) Math.cos(leanA), sa = (float) Math.sin(leanA);   // the hand stays on the right as it goes over
                    // arm straight up from below, palm flat on that side, fingers up along it (all turned with the lean)
                    float aw = Math.max(12.0F, hw * 2.0F * 0.55F);            // like the picture: the arm about half as wide as the bucket
                    armWidthOverride = p.stage <= 3 ? aw : Float.NaN;            // done pouring: the normal arm again
                    float edge = pailRight > 1.0F ? pailRight : hw;
                    float ox = edge + aw * 0.50F + 1.0F, oy = -hw * 0.85F;     // just outside the bucket's real edge: touching, not overlapping             // palm edge just touching the side: no clipping                       // hand against the right side, up near the rim
                    // only the sideways part turns with the bucket (it tips about the line going into the screen);
                    // the "further in along the side" part (oy) stays put, so the hand doesn't swing over to the left
                    rx = pailCX + ox * ca; ry = pailCY + ox * sa + oy + rbob;
                    if (gripOk && p.stage <= 3) {                                // the real spot on the bucket, as in the picture
                                                                                 // (not once it's going back into the bag: then the plain carry)
                        rx = gripSX; ry = gripSY + rbob;

                        if (gripW > 4.0F && p.stage <= 3) armWidthOverride = gripW;
                    }
                    // (pouring: the hand stays flat on that same side as it turns over to face up)
                }
                float tt0 = smooth(p.tiltShown);
                pailLX = lerp(sx - hx, sx + pailW * 0.80F, tt0);            // tipped: under the base on the right,
                pailLY = lerp(sy + 2.0F - hy, sy + pailW * 0.45F, tt0);     // nowhere near the stream
            }
            float cx = sx, cy = sy - corkUp;                                  // the neck, where the cork sits

            // ---- the left hand: takes the cork off, keeps it, puts it back
            float lx0 = gw * 0.02F, ly0 = gh + 30.0F;                          // out of sight, bottom left
            float restX = gw * 0.16F, restY = gh * 0.86F;                       // out of the way, cork in hand
            float tlx = lx0, tly = ly0, lk = Math.min(1.0F, dt * 16.0F);
            boolean corkInHand = false;
            if (p.stage == 1) {
                float t = (now - p.t1) / 1.0e9F;
                if (t < REACH_T) { tlx = cx - 1.0F; tly = cy + 2.0F; }
                else if (t < POP_AT) { tlx = cx - 1.0F + (float) Math.sin(t * 38.0F) * 1.2F; tly = cy + 2.0F; lk = 1.0F; }
                else if (t < POP_AT + 0.22F) { tlx = cx - 12.0F; tly = cy - 16.0F; lk = Math.min(1.0F, dt * 30.0F); corkInHand = true; }
                else { tlx = restX; tly = restY; lk = Math.min(1.0F, dt * 6.0F); corkInHand = true; }
            } else if (p.stage == 2 && !p.pail) { tlx = restX; tly = restY; lk = Math.min(1.0F, dt * 6.0F); corkInHand = true; }
            else if (p.stage == 3) {
                float t = (now - p.t3) / 1.0e9F;
                if (t < 0.4F) { tlx = cx - 1.0F; tly = cy - 6.0F; corkInHand = true; lk = Math.min(1.0F, dt * 9.0F); }
                else if (t < 0.55F) { tlx = cx - 1.0F; tly = cy + 2.0F; corkInHand = true; lk = Math.min(1.0F, dt * 25.0F); }
                else { tlx = lx0; tly = ly0; lk = Math.min(1.0F, dt * 6.0F); }
            }
            if (p.pail && p.stage <= 3) {                                    // a bucket takes both hands
                // the left hand is the right hand's mirror image: the other side of the bucket, same height, same grip
                tlx = pailLX; tly = pailLY;                               // the opposite side of the bucket
                lk = Math.min(1.0F, dt * 8.0F);
            }
            leftX += (tlx - leftX) * lk; leftY += (tly - leftY) * lk;
            boolean leftShown = leftY < gh + 10.0F;

            // the cork in the left hand: under the fingertips, at the height of the neck
            if (!p.corkOn && p.cork != null) {
                boolean showCork = corkInHand && leftY < gh - 4.0F;
                if (showCork != p.corkShown) { p.corkShown = showCork; p.cork.setVisible(showCork); }
            } else if (p.corkOn && p.cork != null && !p.corkShown) { p.corkShown = true; p.cork.setVisible(true); }
            if (corkInHand && !p.corkOn && p.cork != null) {
                float hx = leftX + 1.0F, hy = leftY - 2.0F;
                Optional<Vector3f> c = st.screenOn(hx / gw, (hy + corkUp) / gh, placedY);   // the cork's node sits a neck below it
                if (c.isPresent()) {
                    float lift = p.stage == 1 ? Math.max(0.0F, (cy - hy)) / ppu : 0.0F;
                    p.cork.moveTo(c.get().x, placedY + lift * 0.6F, c.get().z, 0.0F);
                    p.cork.rotateTo(recRX * 0.3F, recRY + (p.stage == 2 ? 25.0F : 0.0F), 0.0F, 0.0F);
                }
            }

            float twist = 0.0F;
            if (p.stage == 2) {
                float span = gw * 0.10F;
                p.turn = Math.max(0.0F, Math.min(span, p.turn - mouseDX));      // left tips it over, right stands it up
                if (p.pail && traveling) p.turn = 0.0F;                         // on the way to the next bottle: upright
                p.tilt = p.turn / span;
                float tk = p.pail && p.tilt < p.tiltShown - 0.05F && traveling ? 6.0F : 12.0F;   // stands up gently
                p.tiltShown += (p.tilt - p.tiltShown) * Math.min(1.0F, dt * tk);
                twist = -p.tiltShown * 0.7F;                                    // the forearm turns as you pour
                showHint = p.tilt < 0.15F;
            } else if (p.stage == 3 || p.stage == 4) {
                p.tiltShown += (0.0F - p.tiltShown) * Math.min(1.0F, dt * 4.0F);   // the arm turns back, gently
                twist = -p.tiltShown * 0.7F;
            }
            float wantOut = p.pail && p.stage <= 3 ? 1.0F : 0.0F;
            armsOut += (wantOut - armsOut) * Math.min(1.0F, dt * 5.0F);
            armsLean = p.pail ? p.tiltShown : 0.0F;
            armsMidX = sx;
            if (p.pail && p.stage <= 3) {
                float tt = smooth(p.tiltShown);
                float sk = Math.min(1.0F, dt * 3.0F);                    // shoulders drift, they never snap
                // right arm: from the right side; as you tip (its hand rises) it comes in from the upper right
                float wrx, wry;
                if (backOk) {
                    float armA = armAlongOk ? armAlong : -0.30F + leanA;   // along the bucket's side, locked to it
                    armRoll = leanA;   // the arm up from the lower right, ~35 degrees; barely moves as you tip   // from a little to the lower right, like your clip;                                              // the wrist turns; the arm stays mostly straight
                    float nx = -(float) Math.sin(armA), ny = (float) Math.cos(armA), nl = 1.0F;
                    if (nl < 0.5F) { nx = 1.0F; ny = 0.0F; nl = 1.0F; }
                    wrx = rx + nx / nl * gw * 0.6F; wry = ry + ny / nl * gw * 0.6F;          // the forearm: out of side B
                    rShX = wrx; rShY = wry;                                                    // rigid: no lag, no drift
                } else {
                    wrx = gw * 1.06F; wry = gh * 0.70F;
                    if (Float.isNaN(rShX)) { rShX = wrx; rShY = wry; }
                    rShX += (wrx - rShX) * sk; rShY += (wry - rShY) * sk;
                }
                armShX = rShX; armShY = rShY;
                lastPailHX = rx; lastPailHY = ry; lastPailShX = rShX; lastPailShY = rShY;
                // your arm and a second copy of the bucket, with real depth between them: the bucket's edge in front of
                // your fingers while you hold it, your hand in front of it once it rolls over the top
                final float gw0 = gw, gh0 = gh;
                boolean copy = pailCopyReady(st, p, gw, gh);
                if (copy && gripOk) {
                    armZ = GuiPail.zOf(gripWX, gripWY, gripWZ);
                    float zb = GuiPail.zOf(backWX, backWY, backWZ);
                    float len = (float) Math.hypot(backSX - gripSX, backSY - gripSY);
                    armZSlope = len > 0.5F ? (zb - armZ) / len : 0.0F;
                }
                // (empty too: the same bucket model as the real one, so no size or colour jump)
                // the bucket first, then your hand over it (drawn in that order: some mods batch the screen's drawing
                // and lose the depth between them, which showed the bucket through your hand)
                if (copy && p.liquid != null) p.liquid.setVisible(false);
                if (copy) {
                    GuiPail.drawCopy(g, st, p.node, PAIL, (p.level <= 0 || p.emptySet) ? emptyBucket() : lastPouredStack, PAIL_ANCHOR,
                            Math.max(0.0F, Math.min(1.0F, 1.0F - pourShare)));             // drains as it pours
                    g.flush();
                }
                arm(g, mc, rx, ry, false, 1.0F);
                armZ = Float.NaN; armZSlope = 0.0F;

                armRoll = 0.0F; armWidthOverride = Float.NaN;
                // left arm: from the left side; as you tip (its hand drops) it swings round to come from the lower right
                float wlx = lerp(-gw * 0.06F, gw * 1.08F, tt), wly = lerp(gh * 0.70F, Math.min(gh * 1.05F, leftY + gh * 0.30F), tt);
                if (Float.isNaN(lShX)) { lShX = wlx; lShY = wly; }
                lShX += (wlx - lShX) * sk; lShY += (wly - lShY) * sk;
                armShX = lShX; armShY = lShY;
                armShX = Float.NaN; armShY = Float.NaN;                    // (one hand only: no left arm)
            } else if (p.pail && p.stage == 4) {
                // into the bag: the same bucket picture as while pouring (same size, colour, look) all the way in, and
                // your hand keeps hold of it, easing from where it was (no vanishing, no jump, no swap to the real one)
                boolean drew = false;
                if (p.node == null || (shrink > 0.0F && p.node.isVisible())) {
                    boolean copy4 = pailCopyReady(st, p, gw, gh);
                    if (!copy4 && !copy4Logged) { copy4Logged = true; com.handsonextras.HO.debug("[HOD-BUCKET] on the way to the bag: bucket picture skipped (real one shows)"); }
                    if (copy4) {
                        if (p.liquid != null) p.liquid.setVisible(false);
                        GuiPail.drawCopy(g, st, p.node, PAIL, emptyBucket(), PAIL_ANCHOR);
                    }
                    if (!Float.isNaN(lastPailHX)) {
                        float e = smooth(Math.min(1.0F, ((now - p.t4) / 1.0e9F) / 0.4F));
                        rx = lerp(lastPailHX, rx, e); ry = lerp(lastPailHY, ry, e);
                        armShX = lerp(lastPailShX, gw * 0.92F, e); armShY = lerp(lastPailShY, gh + 30.0F, e);
                        armZ = GuiPail.BASE_Z + 60.0F;                            // the hand on it, in front
                        arm(g, mc, rx, ry, false, 1.0F);
                        armZ = Float.NaN;
                        armShX = Float.NaN; armShY = Float.NaN;
                        drew = true;
                    }
                }
                if (!drew) arm(g, mc, rx, ry, false, 1.0F);
            } else {
            if (leftShown && !p.pail) {                                  // (the cork: your left hand twists it off and pushes it back in; a bucket is one hand only)
                leftTwist = 0.0F;
                corkArm = true;
                try { arm(g, mc, leftX, leftY, true, 1.0F); } finally { corkArm = false; }
            }
            armTwist = twist;
            arm(g, mc, rx, ry, false, 1.0F);
            armTwist = 0.0F;
            }
            armWidthOverride = Float.NaN;                                   // back to the normal arm for everything else
            double wantX = rx * gsc, wantY = ry * gsc;
            if (raw == null || Math.abs(raw[0] - wantX) > 1.5 || Math.abs(raw[1] - wantY) > 1.5)
                putMouse(mc.getWindow().getWindow(), wantX, wantY);
            else { placedRawX = raw[0]; placedRawY = raw[1]; }
            bLastX = placedRawX; bLastY = placedRawY;
            if (p.stage == 2 && showHint) {
                String hint = "\u2194 move the mouse to pour";
                Font f = mc.font;
                PoseStack ps = g.pose();
                ps.pushPose(); ps.translate(0.0F, 0.0F, 800.0F);
                g.drawString(f, Component.literal(hint), Math.round(sx - f.width(hint) / 2.0F), Math.round(sy + 24.0F), 0xFFFFF2D0, true);
                ps.popPose();
            }
            showHint = false;
            handX = rx; handY = ry;
            handsOkAt = now;
            return true;
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!loggedHands) { loggedHands = true; com.handsonextras.HO.warn("[HOD-BOTTLE] hands failed: " + e); e.printStackTrace(); }
            return false;
        }
    }
    private static long lastHandsFrame, returning;
    private static float corkHX = Float.NaN, corkHY;
    /** While the board's bottles are being corked: your hand brings each cork over its bottle, lowers it into the neck,
     *  presses it home with a little twist, and lifts away to the next. Timings match BoardBowl.cork(). */
    private static boolean corkHand(GuiGraphics g, Minecraft mc, StationView st) {
        try {
            if (st == null || !BoardBowl.corking() || Float.isNaN(rowMidX)) { corkHX = Float.NaN; corkFromX = Float.NaN; corkLast = 0L; corkLogB = -1; return false; }
            float gw = g.guiWidth(), gh = g.guiHeight();
            float t = BoardBowl.capTime();
            int n = BoardBowl.rowBottles0();
            float every = BoardBowl.CORK_EVERY;
            int b = Math.max(0, Math.min(n - 1, (int) Math.floor(t / every)));
            float local = t - b * every;
            Vector3f bot = bottleScene(st, b);
            float[] top = null;
            if (bot != null) top = toScreen(st, "cork" + b, bot.x, bot.y + 8.0F, bot.z, gw, gh);
            else if (b < 4 && bottleScrOk[b]) top = new float[]{bottleScr[b][0], bottleScr[b][1] + 8.0F};
            if (top != null) { }
            else if (bot != null) top = toScreen(st, "cork", bot.x, bot.y + 8.0F, bot.z, gw, gh);
            else { float[] off = BoardBowl.bottleOffset(b); top = toScreen(st, "cork", rowMidX + off[0], boardTop + 8.0F, rowMidZ + off[1], gw, gh); }
            if (top == null) return false;
            float twist = 0.0F;
            // the fingertips pinch the cork from its right side, so you can see it the whole way down
            final float SIDE = 11.0F, UP = -16.0F, DOWN = 1.0F;
            float px = top[0] + SIDE, py;
            if (local < BoardBowl.C_LOWER) {                                                    // across from the last bottle
                float k = smooth(local / BoardBowl.C_LOWER);
                float fx, fy;
                if (b > 0) {
                    Vector3f pb = bottleScene(st, b - 1);
                    float[] prev = pb != null ? toScreen(st, "cork" + (b - 1), pb.x, pb.y + 8.0F, pb.z, gw, gh) : null;
                    if (prev == null) prev = b - 1 < 4 && bottleScrOk[b - 1] ? new float[]{bottleScr[b - 1][0], bottleScr[b - 1][1] + 8.0F} : top;
                    fx = prev[0] + SIDE; fy = prev[1] + UP;
                } else {
                    if (Float.isNaN(corkFromX)) { corkFromX = handX; corkFromY = handY; }
                    fx = corkFromX; fy = corkFromY;
                }
                px = lerp(fx, top[0] + SIDE, k);
                py = lerp(fy, top[1] + UP, k) - (float) Math.sin(k * Math.PI) * 6.0F;          // a soft arc over
            } else if (local < BoardBowl.C_PRESS) {                                              // lowered onto the neck
                py = lerp(top[1] + UP, top[1] + DOWN - 3.0F, smooth((local - BoardBowl.C_LOWER) / (BoardBowl.C_PRESS - BoardBowl.C_LOWER)));
            } else if (local < BoardBowl.C_LIFT) {                                               // pressed home
                py = lerp(top[1] + DOWN - 3.0F, top[1] + DOWN, smooth((local - BoardBowl.C_PRESS) / (BoardBowl.C_LIFT - BoardBowl.C_PRESS)));
            } else {                                                                             // and up again
                py = lerp(top[1] + DOWN, top[1] + UP, smooth((local - BoardBowl.C_LIFT) / (every - BoardBowl.C_LIFT)));
            }
            // while the lid is out (shown over the bottle, lowered, pressed home) the hand holds the lid itself, so the
            // two always move together, on every bottle (it used to follow its own guess of where the bottle top was)
            if (local >= BoardBowl.C_LOWER * 0.85F && local < BoardBowl.C_LIFT) {
                NodeView cn = st.node("bb_cork_" + b).orElse(null);
                Vector3f cs = cn != null && cn.isVisible() ? sceneOf(cn) : null;
                // (worked out from the same spot as the bottle's top, which is already found on screen: the lid's own
                //  first look-up could land somewhere off the top of the screen for the last bottles)
                float[] cp = null;
                if (cs != null && bot != null) cp = toScreen(st, "cork" + b, bot.x, cs.y + 7.6F, bot.z, gw, gh);
                if (cp != null && (Math.abs(cp[0] - top[0]) > 40.0F || Math.abs(cp[1] - top[1]) > 60.0F)) cp = null;   // not believable
                if (cp == null && cs != null) cp = new float[]{top[0], top[1] + (bot != null ? (bot.y + 8.0F - (cs.y + 7.6F)) * 2.0F : 0.0F)};
                if (cp != null) { px = cp[0] + SIDE; py = cp[1] + 1.0F; }
                if (corkLogB != b) {
                    corkLogB = b;
                    com.handsonextras.HO.debug("[HOD-CORK] lid " + b + ": " + (cp != null ? "hand on the lid at " + (int) cp[0] + "," + (int) cp[1] : "lid not found (" + (cn == null ? "no node" : !cn.isVisible() ? "hidden" : "not on screen") + ")"));
                }
            }
            long nowC = System.nanoTime();
            float dtc = corkLast == 0L ? 0.016F : Math.min(0.1F, (nowC - corkLast) / 1.0e9F);
            corkLast = nowC;
            if (Float.isNaN(corkHX)) { corkHX = handX; corkHY = handY; }
            float k = Math.min(1.0F, dtc * 25.0F);                                               // only takes the edge off
            corkHX += (px - corkHX) * k; corkHY += (py - corkHY) * k;
            armWidthOverride = Float.NaN;
            corkHX = Math.max(gw * 0.10F, Math.min(gw * 0.90F, corkHX));
            corkHY = Math.max(gh * 0.02F, Math.min(gh * 0.92F, corkHY));        // (the back bottles are high up)
            armsOut = 0.0F;
            armShX = gw * 0.90F; armShY = gh * 1.25F;                                           // up from the bottom right
            armTwist = twist;
            arm(g, mc, corkHX, corkHY, false, 1.0F);
            armTwist = 0.0F;
            armShX = Float.NaN; armShY = Float.NaN;
            handX = corkHX; handY = corkHY;
            try {                                                            // the mouse stays under the hand: no looking away
                double sc = mc.getWindow().getGuiScale();
                putMouse(mc.getWindow().getWindow(), corkHX * sc, corkHY * sc);
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
            return true;
        } catch (Throwable e) { com.handsonextras.HO.oops(e); return false; }
    }
    private static boolean loggedHands;
    private static float pailCX, pailCY, lipDX, lipDY, pailRight, gripSX, gripSY, gripW;
    private static int gripFace = -1, gripIn = 1, hullN;
    private static float gripWX, gripWY, gripWZ, armAlong;
    private static boolean armAlongOk;
    static float armZ = Float.NaN, armZSlope;
    private static float uprightX = Float.NaN, uprightY, uprightZ;
    private static float alignOffX, alignOffZ; private static long offAt;
    private static int alignB = -1;
    private static long pailSwapAt;
    private static float potLift;                                            // 0..1: how far it's lifted above a pot
    private static final float POT_LIFT = 8.0F;                              // scene px above where the pour put it
    /** Measures the bucket on screen for its picture (see GuiPail); false if it can't be drawn this frame. */
    private static boolean pailCopyReady(StationView st, Pop p, float gw, float gh) {
        if (p.node == null) return false;
        final float gw0 = gw, gh0 = gh;
        // never a giant: if the bucket's own size in the scene jumps (the pour swaps its look when it's emptied), skip
        try {
            Matrix4fc mm = p.node.sceneMatrix();
            float sc = (float) Math.sqrt(mm.m00() * mm.m00() + mm.m01() * mm.m01() + mm.m02() * mm.m02());
            if (p.stage == 2 && System.nanoTime() - pailSwapAt > 500_000_000L) pailNormS = Float.isNaN(pailNormS) ? sc : pailNormS * 0.9F + sc * 0.1F;
            else if (!Float.isNaN(pailNormS) && sc > pailNormS * 1.2F) {
                p.node.scaleTo(pailScale > 0.0F ? pailScale : recScale, 0.0F);
                return false;
            }
        } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        return GuiPail.prepare(st, p.node, gw, gh, (key, x0, y0, z0) -> {
            float[] r0 = null;
            for (int it = 0; it < 5; it++) {                         // settle fully, even while it's moving fast
                float[] r1 = toScreen(st, key, x0, y0, z0, gw0, gh0);
                if (r1 == null) return null;
                if (r0 != null && Math.abs(r1[0] - r0[0]) < 0.01F && Math.abs(r1[1] - r0[1]) < 0.01F) return r1;
                r0 = r1;
            }
            return r0;
        });
    }
    private static float pailNormS = Float.NaN;
    private static ItemStack emptyBucketStack;
    /** A plain empty bucket, drawn exactly like the full one (so the look doesn't change once it's poured out). */
    private static ItemStack emptyBucket() {
        if (emptyBucketStack == null) {
            try {
                net.minecraft.world.item.Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "bucket"));
                if (it != null) emptyBucketStack = new ItemStack(it);
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        return emptyBucketStack;
    }
    private static volatile long tipSince, alignedAt;
    private static float alignDist = -1.0F;
    private static boolean copy4Logged;
    private static int corkLogB = -1;
    static final int BUCKET_BOTTLES = 4;                                     // one Extra Delight bucket fills 4 bottles
    private static long blockLogAt, bucketBackAt;
    private static boolean streamGateLogged;
    private static Object bucketBackFor;
    private static int popupHave = -1; private static long popupStart, popupUntil;
    private static ItemStack popupBottle;
    /** "Not enough bottles": shown when you try to pour a bucket with fewer than 4 bottles on the board. */
    static void bottlesPopup(int have) {
        long now = System.nanoTime();
        if (now > popupUntil) popupStart = now;                                // a fresh pop-in (not restarted while it's up)
        popupHave = have; popupUntil = now + 3_200_000_000L;
    }
    /** The popup: a little parchment card that springs in, with the four bottles (the ones still missing faded),
     *  bobs gently, and fades away. */
    private static void drawPopup(GuiGraphics g, Minecraft mc) {
        long now = System.nanoTime();
        if (popupHave < 0 || now >= popupUntil) return;
        float since = (now - popupStart) / 1.0e9F, left = (popupUntil - now) / 1.0e9F;
        // spring in (overshoots a touch), fade and sink out
        float t = Math.min(1.0F, since / 0.32F);
        float c1 = 1.70158F, c3 = c1 + 1.0F;
        float pop = 1.0F + c3 * (float) Math.pow(t - 1.0F, 3) + c1 * (float) Math.pow(t - 1.0F, 2);
        float scale = 0.55F + 0.45F * pop;
        float fade = Math.min(1.0F, left / 0.45F);
        int alpha = Math.max(6, (int) (fade * 255));
        float bob = (float) Math.sin(since * 2.6F) * 1.5F;

        Font f = mc.font;
        int need = BUCKET_BOTTLES, have = Math.max(0, Math.min(need, popupHave)), more = need - have;
        String title = Tr.t("bottles.title");
        String sub = Tr.t(more == 1 ? "bottles.more1" : "bottles.more", more);
        int tw = f.width(title), sw = f.width(sub);
        int iconsW = need * 20 - 2;
        int w = Math.max(Math.max(tw, sw), iconsW) + 28, hgt = 74;
        float gw = g.guiWidth(), gh = g.guiHeight();
        float cx = gw / 2.0F, cy = gh * 0.26F + bob + (1.0F - fade) * 8.0F;

        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 950.0F);
        ps.scale(scale, scale, 1.0F);
        int x0 = -w / 2, y0 = -hgt / 2, x1 = x0 + w, y1 = y0 + hgt;
        int A = alpha << 24;
        g.fill(x0 + 3, y0 + 4, x1 + 3, y1 + 4, ((int) (alpha * 0.45F) << 24));               // shadow
        g.fill(x0 - 2, y0 - 2, x1 + 2, y1 + 2, A | 0x3B2414);                               // dark wood frame
        g.fill(x0, y0, x1, y1, A | 0xF1DFBC);                                               // parchment
        g.fill(x0 + 2, y0 + 2, x1 - 2, y0 + 3, A | 0xFFF3DA);                               // light top edge
        g.fill(x0 + 2, y1 - 3, x1 - 2, y1 - 2, A | 0xD9C29A);                               // shaded bottom edge
        int gold = A | 0xE0B04A, goldD = A | 0x9C6E1E;
        for (int[] k : new int[][]{{x0 - 3, y0 - 3}, {x1 - 3, y0 - 3}, {x0 - 3, y1 - 3}, {x1 - 3, y1 - 3}}) {   // gold corners
            g.fill(k[0], k[1], k[0] + 6, k[1] + 6, goldD);
            g.fill(k[0] + 1, k[1] + 1, k[0] + 5, k[1] + 5, gold);
        }
        g.fill(x0 + 10, y0 + 19, x1 - 10, y0 + 20, A | 0xC9AE7E);                          // rule under the title
        // title (bold: drawn twice), and the line under the bottles
        g.drawString(f, Component.literal(title), -tw / 2, y0 + 7, A | 0x7A2E12, false);
        g.drawString(f, Component.literal(title), -tw / 2 + 1, y0 + 7, A | 0x7A2E12, false);
        // the four bottles: the ones on the board solid, the ones still missing faded out, each with a little pop
        if (popupBottle == null) {
            try {
                net.minecraft.world.item.Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecraft", "glass_bottle"));
                if (it != null) popupBottle = new ItemStack(it);
            } catch (Throwable ignored) { com.handsonextras.HO.oops(ignored); }
        }
        int ix = -iconsW / 2, iy = y0 + 26;
        for (int i = 0; i < need; i++) {
            int bx = ix + i * 20;
            g.fill(bx - 1, iy - 1, bx + 17, iy + 17, A | (i < have ? 0xC9E3B0 : 0xE2CDA6));    // a slot: green if it's down
            if (popupBottle != null) {
                float pi = Math.max(0.0F, Math.min(1.0F, (since - 0.18F - i * 0.06F) / 0.18F));   // each bottle pops in after the card
                ps.pushPose();
                ps.translate(bx + 8, iy + 8, 0.0F);
                float s0 = 0.4F + 0.6F * pi;
                ps.scale(s0, s0, 1.0F);
                ps.translate(-8, -8, 0.0F);
                g.renderItem(popupBottle, 0, 0);
                ps.popPose();
                if (i >= have) {                                                                // still missing: faded (over the item)
                    ps.pushPose(); ps.translate(0.0F, 0.0F, 300.0F);
                    g.fill(bx - 1, iy - 1, bx + 17, iy + 17, ((int) (alpha * 0.62F) << 24) | 0xF1DFBC);
                    ps.popPose();
                }
            }
            if (i >= have) {                                                                    // a little "+" on the missing ones
                ps.pushPose(); ps.translate(0.0F, 0.0F, 310.0F);
                g.fill(bx + 11, iy + 2, bx + 16, iy + 3, A | 0x9C6E1E);
                g.fill(bx + 13, iy, bx + 14, iy + 5, A | 0x9C6E1E);
                ps.popPose();
            }
        }
        ps.translate(0.0F, 0.0F, 320.0F);
        g.drawString(f, Component.literal(sub), -sw / 2, y1 - 14, A | 0x4A321E, false);
        ps.popPose();
    }
    private static float armT = 5.8F;                                       // the arm's thickness, in bucket pixels
    private static int lastCb = -1;
    static volatile int pailOverBottle = -1;
    private static volatile long pailFedAt;                                 // the bottle the bucket's corner is over (-1: none / not a bucket)
    private static boolean autoLogged, gateLogged;                                          // when the poured-out bucket was put back                                          // the bottle it's lined up over
    private static float lastPailHX = Float.NaN, lastPailHY, lastPailShX, lastPailShY;   // the hand as the pour ended

    /**
     * The corner the bucket pours from: of the two rim corners on the side that tips down, the one lowest on your
     * screen (the front one you can see), so the stream comes out of the corner you're looking at and drops clear of
     * the bucket. Kept from frame to frame unless the other one gets clearly lower, so it never flickers between them.
     * Returns its offset from the bucket's upright middle, in the scene.
     */
    private static final float[] pourLo = new float[3];
    private static boolean pourLoOk;
    private static int pourIdx = -1;
    private static float[] pourCorner(StationView st, float tt, float x, float y, float z) {
        float[][] cs = PailRig.rimCorners(st, tt, recScale);
        if (cs == null) { pourLoOk = false; return null; }
        int lo1 = -1, lo2 = -1;
        for (int i = 0; i < 4; i++) {
            if (lo1 < 0 || cs[i][1] < cs[lo1][1]) { lo2 = lo1; lo1 = i; }
            else if (lo2 < 0 || cs[i][1] < cs[lo2][1]) lo2 = i;
        }
        float[] s1 = toScreen(st, "pc" + lo1, x + cs[lo1][0], y + cs[lo1][1], z + cs[lo1][2], 1, 1);
        float[] s2 = toScreen(st, "pc" + lo2, x + cs[lo2][0], y + cs[lo2][1], z + cs[lo2][2], 1, 1);
        int pick = lo1;
        if (s1 != null && s2 != null) {
            int other = pourIdx == lo1 ? lo2 : lo1;
            float[] sp = pourIdx == lo1 ? s1 : s2, so = pourIdx == lo1 ? s2 : s1;
            if (pourIdx == lo1 || pourIdx == lo2) pick = so[1] > sp[1] + 0.012F ? other : pourIdx;
            else pick = s2[1] > s1[1] ? lo2 : lo1;
        }
        pourIdx = pick;
        pourLo[0] = cs[pick][0]; pourLo[1] = cs[pick][1]; pourLo[2] = cs[pick][2];
        pourLoOk = true;
        return cs[pick];
    }
    private static float backWX, backWY, backWZ, backSX, backSY;
    private static final float[] hullX = new float[8], hullY = new float[8];
    private static boolean gripOk;
    private static boolean pailCOk, backOk;
    private static int pailFace = -1, yawTries;
    private static long yawAt;
    static float pailYawFix, rawRY = Float.NaN;
    private static float upX0 = Float.NaN, upY0, leanA;
    private static boolean leanDecided;
    static boolean leanFlip;
    private static float backX, backY;
    private static long corkLast;
    private static float corkFromX = Float.NaN, corkFromY;
    private static final float[][] bottleScr = new float[4][2];
    private static final boolean[] bottleScrOk = new boolean[4];
    static float armsOut, armsLean, leftTwist, armsMidX;
    static float armShX = Float.NaN, armShY = Float.NaN, armRoll, armWidthOverride = Float.NaN;
    private static float pailHalf, pailW = 34.0F, pailLX, pailLY;
    private static float rShX = Float.NaN, rShY, lShX = Float.NaN, lShY;
    private static final float ROW_LIFT = 5.0F, TRAVEL_SECONDS = 0.85F, ROW_HOLD = 11.0F;   // the bucket's middle, above the board
    static volatile float lipOffX, lipOffZ, rowMidX = Float.NaN, rowMidZ, boardTop = Float.NaN, rowHoldY = Float.NaN;
    static volatile float liftNow;
    private static long travelUntil;
    private static float lastTX = Float.NaN, lastTZ = Float.NaN;
    private static final long T_HANDS = System.nanoTime();
    private static volatile long handsOkAt;
    private static float armTwist, mouseDX;
    private static boolean bPinned, loggedPin;
    private static double bLastX, bLastY;
    private static boolean showHint;
    private static boolean handsBusy;
    private static float carryX, carryY, leftX, leftY;

    private static float lerp(float a, float b, float k) { return a + (b - a) * k; }
    private static float smooth(float k) { k = Math.max(0.0F, Math.min(1.0F, k)); return k * k * (3.0F - 2.0F * k); }

    // ======================================================================================== cutting by hand
    // Replaces "strokeAge += dt" in BoardBehavior.moveTool(): while the knife is on its way down to the food, it only
    // moves as you drag the mouse DOWN (the real mouse stays put under your hand, like pouring); once it reaches
    // the food the cut lands and the knife lifts by itself, as before. The cut marks are untouched.
    private static final float CUT_DRAG = 0.06F;      // drag this share of the screen's height to cut through
    private static java.lang.reflect.Field fStrokeAge, fStroke, fImpact;
    private static Object cutStroke;
    private static boolean cutPinned, cutHint;
    private static double cutPinX, cutPinY;
    private static long cutSeen;

    public static float strokeStep(Object board, float dt) {
        try {
            if (fStrokeAge == null) {
                fStrokeAge = board.getClass().getDeclaredField("strokeAge"); fStrokeAge.setAccessible(true);
                fStroke = board.getClass().getDeclaredField("stroke"); fStroke.setAccessible(true);
            }
            float age = fStrokeAge.getFloat(board);
            Object stroke = fStroke.get(board);
            if (stroke == null) return age + dt;
            if (fImpact == null) { fImpact = stroke.getClass().getDeclaredField("impact"); fImpact.setAccessible(true); }
            float impact = fImpact.getFloat(stroke);
            if (age >= impact || impact <= 0.0F) { cutPinned = false; cutHint = false; return age + dt; }   // lifting: by itself
            Minecraft mc = Minecraft.getInstance();
            long win = mc.getWindow().getWindow();
            double[] raw = rawMouse();
            if (raw == null) return age + dt;
            if (!cutPinned || cutStroke != stroke) { cutPinned = true; cutStroke = stroke; cutPinX = raw[0]; cutPinY = raw[1]; }
            cutSeen = System.nanoTime();
            double sc = mc.getWindow().getGuiScale();
            float dy = (float) ((raw[1] - cutPinY) / sc);                 // gui pixels moved down since last frame
            if (Math.abs(raw[0] - cutPinX) > 0.75 || Math.abs(raw[1] - cutPinY) > 0.75) putMouse(win, cutPinX, cutPinY);
            // (the pin stays where it was set: it used to take the last spot the mouse was put anywhere, (0, 0) if it never
            // had been, and a punch with the hand at the board then threw your hand to the top-left corner)
            if (Math.abs(dy) < 0.75F) dy = 0.0F;
            float push = Math.max(0.0F, dy) / Math.max(1.0F, guiH * CUT_DRAG);   // only downward counts
            cutHint = age < impact * 0.05F && push == 0.0F;
            return Math.min(impact, age + push * impact);
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            return fStrokeAge == null ? dt : safeAge(board) + dt;
        }
    }
    private static float safeAge(Object board) {
        try { return fStrokeAge.getFloat(board); } catch (Throwable t) { com.handsonextras.HO.oops(t); return 0.0F; }
    }

    /** The hint under the hand while a cut waits for you to drag. */
    private static void cutHint(GuiGraphics g, Minecraft mc, float x, float y) {
        if (!cutHint || System.nanoTime() - cutSeen > 200_000_000L) return;
        String hint = "\u2193 drag down to cut";
        Font f = mc.font;
        PoseStack ps = g.pose();
        ps.pushPose(); ps.translate(0.0F, 0.0F, 800.0F);
        g.drawString(f, Component.literal(hint), Math.round(x - f.width(hint) / 2.0F), Math.round(y + 18.0F), 0xFFFFF2D0, true);
        ps.popPose();
    }
}
