package com.handsonextras.serve;

import com.handsonextras.client.BowlLook;
import com.pockyl.diegesis.api.client.DiegesisParticles;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.handson_delight.station.KitchenPot;
import com.pockyl.handson_delight.station.PotLogic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Optional;
import java.util.List;

/**
 * Serving soup from the cooking pot by hand: a bowl comes up next to the pot, you pick it up, dip it into the soup,
 * scoop, and carry it back. Bits of the dish's ingredients jump into the bowl as it fills.
 */
public final class BowlServe {
    static final String BOWL = "bowl";
    private static final String FOOD = "bowl_food";
    private static final String[] BITS = BowlLook.bitNames();

    private static final Vector3f ORIGIN = new Vector3f(8.0F, 8.0F, 8.0F);
    private static final Vector3f ITEM_MIDDLE = new Vector3f(8.0F, 8.0F, 8.0F);
    private static final Vector3f REST = new Vector3f(-2.5F, 9.0F, 2.0F);   // where the bowl waits beside the pot

    private static final float REST_SCALE = 2.3F;
    private static final float HAND_SCALE = 1.9F;
    private static final float SOUP_SCALE = 1.5F;
    private static final float HOVER_SCALE = 1.12F;
    private static final float CARRY_LIFT = 4.5F;
    private static final float DIP_LIFT = 0.4F;
    private static final float OVER = 5.6F;          // how close to the pot's middle counts as over the soup
    private static final float ROOM_X = 16.0F;
    private static final float ROOM_Z = 12.0F;

    // timings, in seconds
    private static final float CLICK = 0.3F;         // a press shorter than this picks the bowl up and keeps it
    private static final float ARRIVE = 0.5F;
    private static final float BACK = 0.42F;
    private static final float SWEEP = 0.26F;
    private static final float LIFT = 0.4F;
    private static final float DELIVER = 0.42F;
    private static final float AWAY = 0.3F;
    private static final float FILL_STILL = 0.8F;
    private static final float FILL_MOVED = 1.6F;

    private static final float SPEED_FULL = 14.0F;
    private static final float FOLLOW = 22.0F;
    private static final float SINK = 9.0F;
    private static final float TILT_FOLLOW = 8.0F;
    private static final float TILT_MOST = 24.0F;

    private static final int BIT_COUNT = BITS.length;
    private static final float[][] BIT_SPOTS = BowlLook.bitSpots();
    private static final float BIT_SCALE = 0.28F;
    private static final float BIT_LEAP = 0.3F;
    private static final float BIT_ARC = 3.5F;

    // the bowl's "up" and the way to the camera, tipped 30 degrees
    private static final float UP_Y = 0.5F;
    private static final float UP_Z = 0.866F;
    private static final float CAM_Y = 0.866F;
    private static final float CAM_Z = -0.5F;
    private static final float BASE = 0.15F;

    private static final int WARM = 0xFFFFE6A8;
    private static final int GLINT = 0xFFFFE9A0;
    private static final int STEAM = 0xA0FFFFFF;

    private static final SoundEvent S_WOOD_HIT = sound("block.wood.hit");
    private static final SoundEvent S_WOOD_PLACE = sound("block.wood.place");
    private static final SoundEvent S_ORB = sound("entity.experience_orb.pickup");
    private static final SoundEvent S_PICKUP = sound("entity.item.pickup");

    /** -Dhandson_delight.bowl_scoop=false turns it off. */
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("handson_delight.bowl_scoop"));

    private static SoundEvent sound(String id) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.parse(id));
    }

    public enum Phase { NONE, ARRIVE, REST, CARRY, RETURN, SCOOP }

    /** What the pot tells the bowl each frame. */
    public record Scene(float surface, int broth, boolean spoon, boolean busy) { }

    private Phase phase = Phase.NONE;
    private float clock;
    private float phaseTime;
    private float cooldownUntil;
    private boolean ready;

    private final Vector3f pos = new Vector3f(REST);
    private final Vector3f from = new Vector3f();
    private final Vector3f cursor = new Vector3f();
    private final Vector3f scratch = new Vector3f();
    private boolean haveCursor;
    private float speed;

    private float scale = REST_SCALE;
    private float pitch;
    private float roll;
    private float fill;
    private float fillFrom;
    private float sink;
    private float surface;
    private int broth = 0x88AA55;

    private boolean held;
    private boolean byClick;
    private boolean over;
    private boolean hovered;
    private boolean full;
    private float pressedAt;
    private float ripple;
    private float pulse;

    private Item bowlItem;
    private Item foodItem;
    private List<Item> bitItems = List.of();
    private Item bitsFor;
    private final boolean[] bitIn = new boolean[BIT_COUNT];
    private final float[] bitAge = new float[BIT_COUNT];
    private final Vector3f[] bitFrom = new Vector3f[BIT_COUNT];

    private final Vector3f sweepEnd = new Vector3f();
    private final Vector3f away = new Vector3f();
    private boolean scoopAll;
    private float frameDt;
    private float dripClock;
    private float sweepRipple;

    private static Method ingredients;
    private static boolean ingredientsTried;

    public BowlServe() {
        for (int i = 0; i < BIT_COUNT; i++) bitFrom[i] = new Vector3f();
    }

    public void ready(StationView st) {
        ready = st.node(BOWL).isPresent() && st.node(FOOD).isPresent();
        bowlItem = null;
        foodItem = null;
        bitsFor = null;
        phase = Phase.NONE;
        held = false;
        byClick = false;
        hideAll(st);
    }

    public boolean takesOver() {
        return ready && ENABLED;
    }

    public static void hideOffer(StationView st) {
        st.node("scoop").ifPresent(n -> n.setVisible(false));
        st.node("soup").ifPresent(n -> n.setEnabled(false));
    }

    public static Scene scene(float base, float level, float height, int broth, boolean stirring, boolean ladling, Object spoon) {
        return new Scene(base + level * height, broth, stirring || ladling, spoon != null);
    }

    public boolean busy() {
        return phase == Phase.CARRY || phase == Phase.SCOOP || phase == Phase.RETURN;
    }

    public boolean overSoup() {
        return phase == Phase.CARRY && over;
    }

    public void close(StationView st) {
        held = false;
        byClick = false;
        phase = Phase.NONE;
        hideAll(st);
    }

    public void stroke(StationView st, SceneEvent.Stroke e) {
        if (!takesOver()) return;
        switch (e.phase()) {
            case START:
                if (phase == Phase.REST || phase == Phase.ARRIVE) grab(st);
                if (phase == Phase.CARRY) {
                    held = true;
                    if (!byClick) pressedAt = clock;
                }
                break;
            case END:
                held = false;
                if (phase != Phase.CARRY) return;
                if (byClick) {                         // a second click puts it back
                    byClick = false;
                    release(st);
                } else if (clock - pressedAt < CLICK) { // a quick click: the bowl stays in your hand
                    byClick = true;
                    st.holdStroke();
                } else {
                    release(st);
                }
                break;
        }
    }

    public void frame(StationView st, float dt, Scene scene) {
        if (!takesOver()) {
            if (phase != Phase.NONE) close(st);
            return;
        }
        float step = Math.min(dt, 0.05F);
        frameDt = step;
        clock += step;
        phaseTime += step;
        surface = scene.surface();
        broth = BowlLook.tap(scene);

        LocalPlayer player = Minecraft.getInstance().player;
        ItemStack bowl = player == null ? ItemStack.EMPTY : containerFor(st, player);
        ItemStack meal = st.state().getItem(com.pockyl.handson_delight.station.CookingPotStation.MEAL_SLOT);
        boolean carrying = phase == Phase.CARRY;
        boolean offer = player != null && st.isFocused() && !scene.busy() && !bowl.isEmpty() && !meal.isEmpty()
                && player.inventoryMenu.getCarried().isEmpty() && (carrying || !scene.spoon());

        if (phase == Phase.SCOOP) {
            scoop(st, step);
            return;
        }
        if (!offer) {
            if (phase != Phase.NONE) {
                if (phase == Phase.CARRY && fill > 0.0F) tipBack(st);
                held = false;
                byClick = false;
                phase = Phase.NONE;
                hideAll(st);
            }
            return;
        }
        dress(st, bowl, meal);
        switch (phase) {
            case NONE:
                if (clock >= cooldownUntil) startArrive(st);
                break;
            case ARRIVE:
                arrive(st);
                break;
            case REST:
                rest(st, step);
                break;
            case CARRY:
                carry(st, step, meal);
                break;
            case RETURN:
                back(st);
                break;
        }
    }

    /** The bowl and soup look like the player's bowl and the pot's dish; the bits are the dish's ingredients. */
    private void dress(StationView st, ItemStack bowl, ItemStack meal) {
        NodeView b = st.node(BOWL).orElse(null);
        NodeView f = st.node(FOOD).orElse(null);
        if (b == null || f == null) return;
        if (bowlItem != bowl.getItem()) {
            bowlItem = bowl.getItem();
            b.setVisual(BowlLook.bowl(bowlItem).withAnchor(ITEM_MIDDLE));
        }
        if (foodItem != meal.getItem()) {
            foodItem = meal.getItem();
            f.setVisual(BowlLook.soup(foodItem).withAnchor(ITEM_MIDDLE));
        }
        if (bitsFor != meal.getItem()) {
            bitsFor = meal.getItem();
            bitItems = BowlLook.itemsOf(st.level(), meal, BIT_COUNT);
            for (int i = 0; i < BIT_COUNT; i++) {
                int k = i;
                st.node(BITS[i]).ifPresent(n -> {
                    if (k < bitItems.size()) n.setVisual(BowlLook.chunk(bitItems.get(k)).withAnchor(ITEM_MIDDLE));
                    n.setVisible(false);
                });
                bitIn[i] = false;
            }
        }
    }

    private void show(StationView st, boolean enabled) {
        NodeView b = st.node(BOWL).orElse(null);
        NodeView f = st.node(FOOD).orElse(null);
        if (b == null || f == null) return;
        float level = BowlLook.fillTap(fill, 0.0F, 1.0F);
        float pop = 1.0F + pulse * 0.12F;
        b.setVisible(true);
        b.setEnabled(enabled);
        BowlLook.bowlAt(b, pos.x - ORIGIN.x, pos.y - ORIGIN.y, pos.z - ORIGIN.z, 0.0F);
        BowlLook.bowlRot(b, pitch, 0.0F, roll, 0.0F);
        BowlLook.bowlScale(b, scale * pop, 0.0F);
        BowlLook.bowlTint(b, hovered || full && phase == Phase.CARRY && MathLite.sin(clock * 14.0F) > 0.0F ? WARM : -1);

        float t = MathLite.clamp(level, 0.0F, 1.0F);
        int alpha = (int) (255.0F * t * t * (3.0F - 2.0F * t));
        f.setVisible(alpha > 2);
        f.setEnabled(false);
        f.moveTo(pos.x - ORIGIN.x, pos.y - ORIGIN.y + 0.07F, pos.z - ORIGIN.z - 0.05F, 0.0F);
        BowlLook.soupRot(f, pitch, 0.0F, roll, 0.0F);
        f.scaleTo(scale * pop * (0.94F + 0.06F * t), 0.0F);
        f.setTint(alpha << 24 | BowlLook.rgb());
        bits(st, frameDt);
    }

    /** The ingredient bits: each jumps into the bowl as it fills past its share, then bobs on the soup. */
    private void bits(StationView st, float dt) {
        int n = Math.min(BIT_COUNT, bitItems.size());
        float s = BASE * scale;
        for (int i = 0; i < BIT_COUNT; i++) {
            NodeView node = st.node(BITS[i]).orElse(null);
            if (node == null) continue;
            boolean in = i < n && fill > (i + 0.35F) / (n + 0.35F);
            if (in && !bitIn[i]) {
                bitIn[i] = true;
                bitAge[i] = 0.0F;
                bitFrom[i].set(pos.x + (i % 2 == 0 ? -2.2F : 2.2F), surface + 0.2F, pos.z + 1.0F + 0.6F * i);
            } else if (!in && bitIn[i]) {
                bitIn[i] = false;
            }
            if (!bitIn[i]) {
                node.setVisible(false);
                continue;
            }
            float[] spot = BIT_SPOTS[i];
            float bob = MathLite.sin(clock * 5.0F + i * 1.7F) * 0.12F * s;
            Vector3f to = scratch.set(pos.x - spot[0] * s,
                    pos.y + spot[1] * 0.5F * s + 0.15588F + bob,
                    pos.z + spot[1] * 0.866F * s + -0.09F);
            float age = bitAge[i];
            float k = MathLite.clamp(age / BIT_LEAP, 0.0F, 1.0F);
            float x = MathLite.lerp(k, bitFrom[i].x, to.x);
            float y = MathLite.lerp(k, bitFrom[i].y, to.y) + MathLite.sin(k * 3.1415927F) * BIT_ARC;
            float z = MathLite.lerp(k, bitFrom[i].z, to.z);
            float grow = k < 1.0F ? 0.6F + 0.4F * k : 1.0F + 0.25F * Math.max(0.0F, 1.0F - (age - BIT_LEAP) * 6.0F);
            node.setVisible(true);
            node.setEnabled(false);
            BowlLook.orbit(node, x - ORIGIN.x, y - ORIGIN.y, z - ORIGIN.z, 0.0F);
            node.rotateTo(pitch, 0.0F, roll + age * 140.0F * (1.0F - k), 0.0F);
            node.scaleTo(BIT_SCALE * scale * grow, 0.0F);
            if (age < BIT_LEAP && age + dt >= BIT_LEAP) {   // the splash as it lands
                st.spawnParticles(DiegesisParticles.DROPLET, new Vector3f(x, y, z), new Vector3f(0.0F, 3.0F, 0.0F), 0.4F, 1, 0xFF000000 | broth);
            }
            bitAge[i] = age + dt;
        }
    }

    private void hideAll(StationView st) {
        st.node(BOWL).ifPresent(n -> {
            n.setVisible(false);
            n.setEnabled(false);
        });
        st.node(FOOD).ifPresent(n -> n.setVisible(false));
        for (int i = 0; i < BIT_COUNT; i++) {
            bitIn[i] = false;
            st.node(BITS[i]).ifPresent(n -> n.setVisible(false));
        }
        fill = 0.0F;
        sink = 0.0F;
        hovered = false;
        full = false;
        over = false;
        pitch = 0.0F;
        roll = 0.0F;
        pulse = 0.0F;
    }

    /** The bowl rises out of the soup and settles beside the pot. */
    private void startArrive(StationView st) {
        phase = Phase.ARRIVE;
        phaseTime = 0.0F;
        fill = 0.0F;
        from.set(Bridge.point(st, REST.y, 0, 1).orElse(new Vector3f(REST.x, REST.y - 4.0F, REST.z - 9.0F)));
        pos.set(from);
        scale = 0.3F;
        pitch = 0.0F;
        roll = 0.0F;
        st.playSound(Bridge.PLOP, "broth", 0.4F, 1.35F);
    }

    private void arrive(StationView st) {
        float t = MathLite.clamp(phaseTime / ARRIVE, 0.0F, 1.0F);
        float e = 1.0F - (1.0F - t) * (1.0F - t);
        pos.set(MathLite.lerp(e, from.x, REST.x),
                MathLite.lerp(e, from.y, REST.y) + MathLite.sin(t * 3.1415927F) * 5.0F,
                MathLite.lerp(e, from.z, REST.z));
        float wobble = t >= 1.0F ? 0.0F : (float) Math.exp(-5.0F * t) * MathLite.sin(t * 20.0F) * 0.12F;
        scale = MathLite.lerp(e, 0.3F, REST_SCALE) * (1.0F + wobble);
        roll = (1.0F - e) * 40.0F;
        show(st, false);
        if (t >= 1.0F) {
            phase = Phase.REST;
            phaseTime = 0.0F;
            pulse = 1.0F;
            roll = 0.0F;
        }
    }

    /** Waiting beside the pot: it breathes, and lifts toward you when you point at it. */
    private void rest(StationView st, float dt) {
        NodeView b = st.node(BOWL).orElse(null);
        hovered = b != null && b.isHovered();
        pulse = Math.max(0.0F, pulse - dt * 4.0F);
        float breathe = MathLite.sin(clock * 2.3F) * 0.35F;
        float y = REST.y + breathe + (hovered ? 1.3F : 0.0F);
        float size = REST_SCALE * (hovered ? HOVER_SCALE : 1.0F) * (1.0F + 0.025F * MathLite.sin(clock * 4.6F));
        float k = Math.min(1.0F, dt * 12.0F);
        pos.set(MathLite.lerp(k, pos.x, REST.x), MathLite.lerp(k, pos.y, y), MathLite.lerp(k, pos.z, REST.z));
        scale = MathLite.lerp(k, scale, size);
        roll = MathLite.lerp(k, roll, hovered ? MathLite.sin(clock * 9.0F) * 4.0F : MathLite.sin(clock * 1.7F) * 2.0F);
        pitch = MathLite.lerp(k, pitch, 0.0F);
        fill = 0.0F;
        if (b != null) b.setTooltip(Component.translatable("handson_delight.pot.bowl_take"));
        show(st, true);
    }

    private void grab(StationView st) {
        phase = Phase.CARRY;
        phaseTime = 0.0F;
        held = true;
        byClick = false;
        pressedAt = clock;
        haveCursor = false;
        speed = 0.0F;
        over = false;
        full = false;
        sink = 0.0F;
        fill = 0.0F;
        hovered = false;
        st.playSound(S_WOOD_HIT, "broth", 0.45F, 1.5F);
    }

    /** Carried around: it follows the mouse, dips into the soup when it's over the pot, and fills as you stir it. */
    private void carry(StationView st, float dt, ItemStack meal) {
        NodeView b = st.node(BOWL).orElse(null);
        NodeView soup = st.node("broth").orElse(null);
        if (b != null) b.setTooltip(full ? Component.translatable("handson_delight.pot.bowl_serve") : Component.empty());
        Optional<Vector3f> aim = BowlLook.gripCursor(st, surface);
        boolean wasOver = over;
        over = aim.isPresent() && Math.abs(aim.get().x - 8.0F) < 3.6F && Math.abs(aim.get().z - 8.0F) < 3.6F;
        float want = over ? 1.0F : 0.0F;
        float before = sink;
        sink = MathLite.lerp(Math.min(1.0F, dt * SINK), sink, want);
        if (before < 0.5F && sink >= 0.5F) enterSoup(st, soup);
        else if (before >= 0.5F && sink < 0.5F) leaveSoup(st);
        float y = MathLite.lerp(sink, surface + CARRY_LIFT, surface + DIP_LIFT);

        Optional<Vector3f> at = BowlLook.gripCursor(st, pos.y);
        float vx = 0.0F;
        if (at.isPresent()) {
            float tx = MathLite.clamp(at.get().x, -8.0F, 24.0F);
            float tz = MathLite.clamp(at.get().z, -4.0F, 20.0F);
            float k = 1.0F - (float) Math.exp(-dt * FOLLOW);
            float dx = (tx - pos.x) * k;
            float dz = (tz - pos.z) * k;
            pos.x += dx;
            pos.z += dz;
            vx = dt > 0.0F ? dx / dt : 0.0F;
            float v = dt > 0.0F ? (float) Math.hypot(dx, dz) / dt : 0.0F;
            speed = MathLite.lerp(Math.min(1.0F, dt * 6.0F), speed, v);
        } else {
            speed = MathLite.lerp(Math.min(1.0F, dt * 6.0F), speed, 0.0F);
        }
        pos.y = MathLite.lerp(Math.min(1.0F, dt * SINK), pos.y, y);
        fit();

        float tilt = MathLite.clamp(-vx * 1.4F, -TILT_MOST, TILT_MOST);   // it leans the way you move it
        roll = MathLite.lerp(Math.min(1.0F, dt * TILT_FOLLOW), roll, tilt);
        pitch = MathLite.lerp(Math.min(1.0F, dt * TILT_FOLLOW), pitch, 16.0F * sink);
        scale = MathLite.lerp(Math.min(1.0F, dt * 8.0F), scale, MathLite.lerp(sink, HAND_SCALE, SOUP_SCALE));
        pulse = Math.max(0.0F, pulse - dt * 3.5F);
        hovered = false;

        if (sink > 0.6F) {                                   // in the soup: it fills, faster the more you move it
            float rate = FILL_STILL + FILL_MOVED * Math.min(1.0F, speed / SPEED_FULL);
            fill = Math.min(1.0F, fill + rate * dt);
            ripple += dt;
            if (ripple > 0.07F && soup != null) {
                ripple = 0.0F;
                soup.ripple(pos.x, pos.z, 0.18F + 0.012F * Math.min(speed, SPEED_FULL));
            }
            if (soup != null && speed > 1.0F) soup.leaveWake(pos.x, pos.z);
        }
        if (!full && fill >= 1.0F) {                          // full: a little sparkle
            full = true;
            pulse = 1.0F;
            st.spawnParticles(DiegesisParticles.GLINT, new Vector3f(pos.x, pos.y + 1.2F, pos.z), new Vector3f(0.0F, 4.0F, 0.0F), 0.9F, 6, GLINT);
            st.playSound(S_ORB, "broth", 0.22F, 1.7F);
        }
        if (full && MathLite.sin(clock * 11.0F) > 0.92F) {
            st.spawnParticles(DiegesisParticles.GLINT, new Vector3f(pos.x, pos.y + 1.4F, pos.z), new Vector3f(0.0F, 3.0F, 0.0F), 0.8F, 1, GLINT);
        }
        if (over && fill > 0.2F && clock % 0.12F < dt) {
            st.spawnParticles(DiegesisParticles.STEAM, new Vector3f(pos.x, pos.y + 1.8F, pos.z), new Vector3f(0.0F, 4.0F, 0.0F), 0.6F, 1, STEAM);
        }
        if (wasOver != over) ripple = 0.0F;
        show(st, true);
    }

    private void enterSoup(StationView st, NodeView soup) {
        if (soup != null) soup.ripple(pos.x, pos.z, 0.5F);
        st.spawnParticles(DiegesisParticles.SPLASH, new Vector3f(pos.x, surface, pos.z), new Vector3f(0.0F, 6.0F, 0.0F), 0.6F, 5, 0xFF000000 | broth);
        st.playSound(Bridge.PLOP, "broth", 0.5F, 0.8F);
    }

    private void leaveSoup(StationView st) {
        if (fill > 0.1F) {
            st.spawnParticles(DiegesisParticles.DROPLET, new Vector3f(pos.x, surface + 0.6F, pos.z), new Vector3f(0.0F, 2.0F, 0.0F), 0.8F, 4, 0xFF000000 | broth);
        }
    }

    /** Soup spilled back into the pot. */
    private void tipBack(StationView st) {
        st.spawnParticles(DiegesisParticles.DROPLET, new Vector3f(pos.x, pos.y, pos.z), new Vector3f(0.0F, -1.0F, 0.0F), 0.9F, 6, 0xFF000000 | broth);
    }

    /** Let go: over the soup it scoops, anywhere else it goes back beside the pot. */
    private void release(StationView st) {
        if (scoopable()) startScoop(st);
        else startReturn(st);
    }

    private void startReturn(StationView st) {
        if (fill > 0.0F) tipBack(st);
        phase = Phase.RETURN;
        phaseTime = 0.0F;
        from.set(pos);
        fillFrom = fill;
        st.playSound(S_WOOD_PLACE, "broth", 0.35F, 1.3F);
    }

    private void back(StationView st) {
        float t = MathLite.clamp(phaseTime / BACK, 0.0F, 1.0F);
        float e = t < 1.0F ? 1.0F - (float) Math.exp(-6.5F * t) * MathLite.cos(t * 9.0F) : 1.0F;   // a little springy settle
        pos.set(MathLite.lerp(e, from.x, REST.x),
                MathLite.lerp(e, from.y, REST.y) + MathLite.sin(t * 3.1415927F) * 2.5F,
                MathLite.lerp(e, from.z, REST.z));
        scale = MathLite.lerp(e, scale, REST_SCALE);
        roll = MathLite.lerp(t, roll, 0.0F);
        pitch = MathLite.lerp(t, pitch, 0.0F);
        fill = fillFrom * (1.0F - MathLite.clamp(t * 2.0F, 0.0F, 1.0F));
        hovered = false;
        show(st, false);
        if (t >= 1.0F) {
            phase = Phase.REST;
            phaseTime = 0.0F;
            fill = 0.0F;
            pulse = 0.6F;
        }
    }

    /** The scoop: a sweep through the soup, a lift out of the pot, then off to your inventory. The pot gets the action. */
    private void startScoop(StationView st) {
        phase = Phase.SCOOP;
        phaseTime = 0.0F;
        from.set(pos);
        fillFrom = fill;
        sweepRipple = 0.0F;
        scoopAll = Screen.hasShiftDown();
        sweepEnd.set(MathLite.clamp(pos.x, 5.5F, 10.5F), surface + DIP_LIFT - 0.2F, MathLite.clamp(pos.z - 1.8F, 5.0F, 11.0F));
        away.set(Bridge.point(st, surface + 6.0F, 0, 1).orElse(new Vector3f(8.0F, surface + 5.0F, -8.0F)));
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("from_inventory", true);
        tag.putBoolean("all", scoopAll);
        st.sendAction("scoop", tag);
        held = false;
        byClick = false;
        st.node("broth").ifPresent(n -> n.ripple(pos.x, pos.z, 0.5F));
        st.spawnParticles(DiegesisParticles.SPLASH, new Vector3f(pos.x, surface, pos.z), new Vector3f(0.0F, 6.0F, 0.0F), 0.7F, 6, 0xFF000000 | broth);
    }

    private void scoop(StationView st, float dt) {
        float t = phaseTime;
        if (t < SWEEP) {
            float k = smooth(t / SWEEP);
            pos.set(MathLite.lerp(k, from.x, sweepEnd.x), MathLite.lerp(k, from.y, sweepEnd.y), MathLite.lerp(k, from.z, sweepEnd.z));
            fill = MathLite.lerp(k, fillFrom, 1.0F);
            roll = MathLite.lerp(k, roll, -22.0F);
            pitch = MathLite.lerp(k, pitch, TILT_MOST);
            scale = MathLite.lerp(k, scale, SOUP_SCALE);
            sweepRipple += dt;
            if (sweepRipple > 0.06F) {
                sweepRipple = 0.0F;
                st.node("broth").ifPresent(n -> {
                    n.ripple(pos.x, pos.z, 0.3F);
                    n.leaveWake(pos.x, pos.z);
                });
            }
        } else if (t < SWEEP + LIFT) {
            float k = out((t - SWEEP) / LIFT);
            float top = surface + 4.2F;
            pos.set(sweepEnd.x, MathLite.lerp(k, sweepEnd.y, top), MathLite.lerp(k, sweepEnd.z, sweepEnd.z - 0.8F));
            fill = 1.0F;
            roll = MathLite.lerp(k, -22.0F, 0.0F);
            pitch = MathLite.lerp(k, TILT_MOST, 0.0F);
            scale = SOUP_SCALE * (1.0F + 0.28F * MathLite.sin(k * 3.1415927F) + 0.1F * k);
            pulse = Math.max(pulse, 1.0F - k);
            drip(st, dt);
            if (clock % 0.1F < dt) {
                st.spawnParticles(DiegesisParticles.STEAM, new Vector3f(pos.x, pos.y + 1.6F, pos.z), new Vector3f(0.0F, 5.0F, 0.0F), 0.7F, 1, STEAM);
            }
        } else if (t < SWEEP + LIFT + DELIVER) {
            float k = smooth((t - SWEEP - LIFT) / DELIVER);
            float top = surface + 4.2F;
            Vector3f start = scratch.set(sweepEnd.x, top, sweepEnd.z - 0.8F);
            float x = MathLite.lerp(k, start.x, away.x);
            float y = MathLite.lerp(k, start.y, away.y) + MathLite.sin(k * 3.1415927F) * 2.5F;
            float z = MathLite.lerp(k, start.z, away.z);
            pos.set(x, y, z);
            scale = SOUP_SCALE * 1.1F * (1.0F - 0.7F * k);
            roll = MathLite.sin(k * 3.1415927F * 2.0F) * 12.0F;
            pitch = 0.0F;
            if (k < 0.5F) drip(st, dt);
        } else {
            st.spawnParticles(DiegesisParticles.GLINT, new Vector3f(away.x, away.y, away.z), new Vector3f(0.0F, 3.0F, 0.0F), 0.8F, 4, GLINT);
            st.playSound(S_PICKUP, "broth", 0.3F, 1.2F);
            phase = Phase.NONE;
            cooldownUntil = clock + 0.3F;
            hideAll(st);
            return;
        }
        pulse = Math.max(0.0F, pulse - dt * 2.5F);
        hovered = false;
        show(st, false);
    }

    private void drip(StationView st, float dt) {
        dripClock += dt * 16.0F;
        if (dripClock >= 1.0F) {
            st.spawnParticles(DiegesisParticles.DROPLET, new Vector3f(pos.x, pos.y - 0.9F, pos.z), new Vector3f(0.0F, -2.0F, 0.0F), 0.6F, (int) dripClock, 0xFF000000 | broth);
            dripClock -= (int) dripClock;
        }
    }

    /** The player's bowl for this pot's dish, or nothing. */
    private static ItemStack containerFor(StationView st, LocalPlayer player) {
        if (!(st.level().getBlockEntity(st.pos()) instanceof KitchenPot pot)) return ItemStack.EMPTY;
        int slot = PotLogic.containerSlot(pot, player.getInventory());
        return slot < 0 ? ItemStack.EMPTY : player.getInventory().getItem(slot);
    }

    @SuppressWarnings("unchecked")
    private static List<Item> itemsOf(Level level, ItemStack meal, int most) {
        try {
            if (!ingredientsTried) {
                ingredientsTried = true;
                ingredients = Class.forName("com.pockyl.handson_delight.client.CookedPieces").getDeclaredMethod("ingredients", Level.class, ItemStack.class);
                ingredients.setAccessible(true);
            }
            if (ingredients != null) {
                List<Item> all = new ArrayList<>((Collection<Item>) ingredients.invoke(null, level, meal));
                return all.size() > most ? new ArrayList<>(all.subList(0, most)) : all;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            ingredients = null;
        }
        return List.of();
    }

    private static float smooth(float t) {
        t = MathLite.clamp(t, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float out(float t) {
        t = MathLite.clamp(t, 0.0F, 1.0F);
        return 1.0F - (1.0F - t) * (1.0F - t);
    }

    private boolean scoopable() {
        return over | full;
    }

    /** Keeps the bowl out of the pot's walls: it rises over the rim, and over the soup it stays inside it. */
    private void fit() {
        float dx = pos.x - 8.0F;
        float dz = pos.z - 8.0F;
        float d = Math.max(Math.abs(dx), Math.abs(dz));
        if (!over) {
            if (d < 10.0F && pos.y < 14.0F) pos.y += (14.0F - pos.y) * Math.min(1.0F, frameDt * 12.0F);
        } else if (pos.y < 13.5F) {
            float r = 1.0F + Math.max(0.0F, pos.y - 9.5F) * 1.5F;
            pos.x = 8.0F + Math.max(-r, Math.min(r, dx));
            pos.z = 8.0F + Math.max(-r, Math.min(r, dz));
        }
    }
}
