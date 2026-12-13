package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Matrix4f;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * The fish on a spear (Spears), drawn as the real fish (its own model, tail wiggling), run through by the spear just
 * under its point. Where the point is comes from the spear's own model: the far end of its picture from where it's
 * held (any mod's spear), or, for the trident in hand, its 3D model's prongs.
 */
public final class SpearLook {
    private SpearLook() { }

    private static final Map<String, Object> fishes = new HashMap<>();        // one fish of each kind, for drawing
    private static final Map<Object, float[]> points = new HashMap<>();         // each spear's point: {tip x, y, z, dir x, y, z}
    private static final java.util.Set<String> said = new java.util.HashSet<>();
    private static final long T0 = System.nanoTime();
    private static Method mRender, mCreate;
    private static java.lang.reflect.Field fInWater;
    private static boolean drawing;

    /** (SpearFishMixin, in ItemRenderer.render, in the item's own space) the fish, if this is a spear with one on. */
    public static void draw(Object itemRenderer, ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers, int light, BakedModel model) {
        if (drawing || stack == null || stack.isEmpty()) return;
        String kind = com.handsonextras.Spears.fishKindOn(stack);
        if (kind == null || !com.handsonextras.Spears.isSpear(stack)) return;
        if (fishTaken()) return;                                          // (your other hand's got it)
        drawing = true;
        try {
            model = drawnModel(model, ctx);                                   // (the model really drawn here: a spear's in-hand model, not its inventory picture)
            Object fish = fish(kind, com.handsonextras.Spears.fishDataOn(stack));
            if (fish == null) return;
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            boolean inHand = ctx != ItemDisplayContext.GUI && ctx != ItemDisplayContext.GROUND && ctx != ItemDisplayContext.FIXED;
            float[] p;
            if (model != null && model.isCustomRenderer()) p = pointCustom(stack, ctx);   // (drawn by its own renderer: measured as it draws itself)
                        else p = point(stack.getItem(), model);
            if (p == null) return;
            float dx = p[3], dy = p[4], dz = p[5];
            // a frame for the fish: the spear runs up through its belly (its up = the spear), its length across the spear
            float nx = -dy, ny = dx, nz = 0.0F;                              // across, in the picture's plane (d's sideways part)
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl < 1e-3F) { nx = 1; ny = 0; nz = 0; nl = 1; }
            nx /= nl; ny /= nl; nz /= nl;
            float bx = ny * dz - nz * dy, by = nz * dx - nx * dz, bz = nx * dy - ny * dx;   // n x d
            float s = 0.65F;
            if (ctx != ItemDisplayContext.GUI) {                                       // (out in the world, in your hand: the fish its own real size, as it swims)
                org.joml.Vector3f ux = pose.last().pose().transformDirection(new org.joml.Vector3f(1.0F, 0.0F, 0.0F));
                float scale = ux.length();
                if (scale > 0.05F && scale < 20.0F) s = 1.0F / scale;
            }
            float ha = FishCopy.halfAlong(fish);                               // on the very tip: the point just through its back (the fish's own height, its real size)
            float down = (ha > 0.0F ? ha : 0.3F) * s - 0.04F;
            pose.pushPose();
            pose.translate(p[0] - dx * down, p[1] - dy * down, p[2] - dz * down);    // on the tip
            pose.mulPose(new Matrix4f(nx * s, ny * s, nz * s, 0, dx * s, dy * s, dz * s, 0, bx * s, by * s, bz * s, 0, 0, 0, 0, 1));
            // (its middle on the spear: measured from the fish itself, in render)
            boolean fp = ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
            boolean mineSeen = !fp && (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                    && Minecraft.getInstance().player != null && stack == Minecraft.getInstance().player.getMainHandItem() && firstPerson();   // (a mod drawing your own arm in first person: Epic Fight)
            if (fp) lastFpNs = System.nanoTime();
            boolean handPass = handBase != null && handBaseNs != 0L && System.nanoTime() - handBaseNs < 4_000_000L
                    && ctx != ItemDisplayContext.GUI && ctx != ItemDisplayContext.GROUND && ctx != ItemDisplayContext.FIXED
                    && Minecraft.getInstance().player != null && kind.equals(com.handsonextras.Spears.fishKindOn(Minecraft.getInstance().player.getMainHandItem()));
            boolean bodyPass = !handPass && Minecraft.getInstance().screen == null && (ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                    && Minecraft.getInstance().player != null && kind.equals(com.handsonextras.Spears.fishKindOn(Minecraft.getInstance().player.getMainHandItem()))
                    && firstPerson();                                       // (your own body drawn in first person, spear and all)
            if (said.add("ctx" + ctx + handPass + bodyPass)) com.handsonextras.HO.debug("[HOD-SPEAR] fish drawn in " + ctx + (handPass ? " (your hand)" : bodyPass ? " (your body)" : ""));
            if (handPass) {
                Matrix4f m = new Matrix4f(handBase).invert().mul(pose.last().pose());   // (relative to the hands' own starting point)
                take(m, fishCam, fishDir);
                fishMat = m;
                handSeenNs = System.nanoTime();
            } else if (bodyPass) {
                // in front of your eyes as the world sees it; the hands are drawn with their own (narrower) view: squeeze it to match
                // the world's own lens, read off the game this frame (not your setting: other mods change it)
                Matrix4f pw = projection();
                if (pw == null) { pose.popPose(); return; }                  // (always put back what was pushed: left on, it blanked out the inventory screen)
                // (1.21: the camera's turn is no longer in the world's pose stack but in the model-view matrix: put it back)
                Matrix4f m = new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
                worldPX = pw.m00(); worldPY = pw.m11();
                float[] c = new float[3], d = new float[]{fishDir[0], fishDir[1], fishDir[2]};
                take(m, c, d);
                if (c[2] < -0.05F) { bodyCam = c; bodyDir = d; bodyMat = m; bodyNs = System.nanoTime(); bodyPX = worldPX; bodyPY = worldPY; }   // (in front of you: not a shadow pass)
            }
            float ticks = (System.nanoTime() - T0) / 5.0e7F;                    // (20 a second: how far its wiggle has got)
            spearFish = true;
            render(fish, pose, buffers, light, ticks % 10000.0F);
            spearFish = false;
            pose.popPose();
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        finally { drawing = false; }
    }

    private static long lastFpNs, handSeenNs, bodyNs;
    private static java.lang.reflect.Field fWet;
    private static boolean wetTried;
    private static void wet(Object fish) {
        try {
            if (!wetTried) {
                wetTried = true;
                for (String n : new String[]{"wasTouchingWater", "wasTouchingWater", "f_19798_"})
                    try { fWet = net.minecraft.world.entity.Entity.class.getDeclaredField(n); fWet.setAccessible(true); break; } catch (Throwable ignored) { }
            }
            if (fWet != null) fWet.setBoolean(fish, true);
        } catch (Throwable ignored) { }
    }
    private static boolean spearFish;
    private static final java.util.Map<Object, float[]> middles = new java.util.WeakHashMap<>();
    /** The middle of the fish as it's drawn (turned as render turns it): drawn once into nothing, its corners noted. */
    private static float[] middleOf(Object fish, Object r, Method rm, int light) {
        if (middles.containsKey(fish)) return middles.get(fish);
        float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        java.util.List<float[]> vs = Capture.run((ps, buf) -> {               // drawn once into nothing (every corner, whole quads too: a fish drawn as an item)
            ps.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(90.0)));
            rm.invoke(r, fish, 0.0F, 0.0F, ps, buf, light);
        });
        for (float[] v : vs) {
            box[0] = Math.min(box[0], v[0]); box[1] = Math.min(box[1], v[1]); box[2] = Math.min(box[2], v[2]);
            box[3] = Math.max(box[3], v[0]); box[4] = Math.max(box[4], v[1]); box[5] = Math.max(box[5], v[2]);
        }
        float[] c = box[0] <= box[3] ? new float[]{(box[0] + box[3]) / 2.0F, (box[1] + box[4]) / 2.0F, (box[2] + box[5]) / 2.0F, box[3] - box[0], box[4] - box[1], box[5] - box[2]} : null;
        if (c != null && (Math.abs(c[0]) > 3 || Math.abs(c[1]) > 3 || Math.abs(c[2]) > 3)) c = null;   // (something odd: leave it be)
        middles.put(fish, c);
        if (said.add("mid" + fish.getClass().getSimpleName())) com.handsonextras.HO.debug("[HOD-SPEAR] " + fish.getClass().getSimpleName() + " middle and size " + java.util.Arrays.toString(c));
        return c;
    }
    private static float[] bodyCam, bodyDir;
    private static float worldPX, worldPY, bodyPX, bodyPY;
    private static Method mProj;
    /** The lens being drawn with right now (a perspective one only: a shadow pass's flat one is no use), or null. */
    private static Matrix4f projection() {
        try {
            if (mProj == null) {
                for (Method mm : com.mojang.blaze3d.systems.RenderSystem.class.getMethods()) {
                    if (mm.getParameterCount() != 0 || mm.getReturnType() != Matrix4f.class || !java.lang.reflect.Modifier.isStatic(mm.getModifiers())) continue;
                    Matrix4f t = (Matrix4f) mm.invoke(null);
                    if (t != null && Math.abs(t.m23() + 1.0F) < 1e-3F) { mProj = mm; break; }
                }
                if (mProj == null) return null;   // (not drawing the world yet: try again next frame)
            }
            Matrix4f t = (Matrix4f) mProj.invoke(null);
            return t != null && Math.abs(t.m23() + 1.0F) < 1e-3F ? new Matrix4f(t) : null;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }
    private static Matrix4f bodyMat;
    private static void take(Matrix4f m, float[] cam, float[] dir) {
        org.joml.Vector3f c = m.transformPosition(new org.joml.Vector3f(0.0F, 0.0F, 0.0F));
        org.joml.Vector3f u = m.transformDirection(new org.joml.Vector3f(0.0F, 1.0F, 0.0F));
        float ul = u.length();
        cam[0] = c.x; cam[1] = c.y; cam[2] = c.z;
        if (ul > 1e-4F) { dir[0] = u.x / ul; dir[1] = u.y / ul; dir[2] = u.z / ul; }
    }
    private static Method mFov, mOptGet;
    private static java.lang.reflect.Field fOpts;
    private static Method mCam, mIsFp;
    /** Whether you're looking out of your own eyes. */
    private static boolean firstPerson() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (fOpts == null) fOpts = Minecraft.class.getField("options");
            Object o = fOpts.get(mc);
            if (mCam == null) mCam = o.getClass().getMethod("getCameraType");
            Object c = mCam.invoke(o);
            if (mIsFp == null) mIsFp = c.getClass().getMethod("isFirstPerson");
            return (Boolean) mIsFp.invoke(c);
        } catch (Throwable t) { if (said.add("fpq")) com.handsonextras.HO.warn("[HOD-SPEAR] can't tell first person: " + t); return true; }
    }

    /** A fish of this kind to draw (made once, never added to the world; "in water" so its tail swims). */
    private static Object fishLevel;
    private static Object fish(String kind) { return fish(kind, null); }
    private static Object fish(String kind0, Object data) {
        String kind = kind0, key = data == null ? kind0 : kind0 + "#" + data.hashCode();
        Object lv = Minecraft.getInstance().level;
        if (lv != fishLevel) { fishes.clear(); fishLevel = lv; }               // (a new world: new fish)
        if (fishes.containsKey(key)) return fishes.get(key);
        Object e = null;
        try {
            Object type = BuiltInRegistries.ENTITY_TYPE.get(com.handsonextras.HO.rl(kind));
            Object level = Minecraft.getInstance().level;
            if (type != null && level != null) {
                if (mCreate == null) for (Method m : type.getClass().getMethods())
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getName().endsWith(".Level") && m.getReturnType().getSimpleName().equals("Entity")) { mCreate = m; break; }
                if (mCreate != null) e = mCreate.invoke(type, level);
            }
            if (e != null) {
                try {
                    if (fInWater == null) { fInWater = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater"); fInWater.setAccessible(true); }
                    fInWater.setBoolean(e, true);
                } catch (Throwable t) { if (said.add("water")) com.handsonextras.HO.debug("[HOD-SPEAR] fish not set swimming: " + t); }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (said.add("made " + kind)) com.handsonextras.HO.debug("[HOD-SPEAR] fish for " + kind + ": " + (e == null ? "none" : e.getClass().getSimpleName()));
        if (e != null && data != null) com.handsonextras.FishData.load(e, data);   // (that very fish: species, size, colours)
        fishes.put(key, e);
        return e;
    }

    private static Method mDisp, mGetRenderer;
    private static final Map<Class<?>, Method> renderOf = new HashMap<>();
    /** Draws it with its own renderer (not the dispatcher: no shadow or hitbox from where the world thinks it is). */
    private static void render(Object fish, PoseStack pose, MultiBufferSource buffers, int light, float partial) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        if (mDisp == null) for (Method m : Minecraft.class.getMethods())
            if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("EntityRenderDispatcher")) { mDisp = m; break; }
        if (mDisp == null) { if (said.add("nodisp")) com.handsonextras.HO.warn("[HOD-SPEAR] can't draw fish: no dispatcher"); return; }
        Object disp = mDisp.invoke(mc);
        if (mGetRenderer == null) for (Method m : disp.getClass().getMethods())
            if (m.getParameterCount() == 1 && m.getParameterTypes()[0].getSimpleName().equals("Entity") && m.getReturnType().getSimpleName().equals("EntityRenderer")) { mGetRenderer = m; break; }
        if (mGetRenderer == null) { if (said.add("noget")) com.handsonextras.HO.warn("[HOD-SPEAR] can't draw fish: no renderer lookup"); return; }
        Object r = mGetRenderer.invoke(disp, fish);
        if (r == null) return;
        Method rm = renderOf.get(r.getClass());
        if (rm == null) {
            for (Method m : r.getClass().getMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (t.length == 6 && t[1] == float.class && t[2] == float.class && t[3] == PoseStack.class && t[5] == int.class
                        && t[0].isInstance(fish) && m.getReturnType() == void.class) { rm = m; break; }
            }
            if (rm == null) { if (said.add("norender")) com.handsonextras.HO.warn("[HOD-SPEAR] can't draw fish: no render method on " + r.getClass().getSimpleName()); return; }
            renderOf.put(r.getClass(), rm);
        }
        wet(fish);
        final Method rmF = rm; final Object rF = r;                    // our own copy of the fish, laid out our way (every fish the same): FishCopy
        if (FishCopy.draw(fish, (ps, buf) -> { ps.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(90.0))); rmF.invoke(rF, fish, 0.0F, 0.0F, ps, buf, light); }, pose, buffers, light)) return;
        pose.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(90.0)));   // (its length across the spear, not into the screen)
        wet(fish);                                                       // (every fish drawn the same way up: vanilla ones flop on their side out of water)
        float[] c = middleOf(fish, r, rm, light);                       // its own middle on the spear (a modded fish's model needn't be drawn round its feet)
        if (c != null) {
            if (c.length > 5 && c[4] > c[3] * 1.2F && c[4] > c[5]) pose.mulPose(new org.joml.Quaternionf().rotationZ((float) Math.toRadians(90.0)));   // (a fish drawn standing up (a picture of one, as Starcatcher's): laid across the spear, as the others)
            pose.translate(-c[0], -c[1], -c[2]);                              // its own middle on the spear
        }
        else if (spearFish) {                                           // (couldn't measure it: half its height down, as before)
            float half = 0.15F;
            try { if (fish instanceof net.minecraft.world.entity.Entity fe) half = Math.max(0.05F, Math.min(0.6F, fe.getBbHeight() / 2.0F)); } catch (Throwable ignored) { }
            pose.translate(0.0F, -half, 0.0F);
        }
        rm.invoke(r, fish, 0.0F, partial, pose, buffers, light);
    }

    /**
     * Where the spear's point is, from its own model: the part of it furthest from where you hold it (the low corner
     * of its picture), exactly where that is (3D spears too, wherever they stick out to), and the way the shaft runs
     * to it (from the middle of the spear).
     */
    private static final java.util.Map<Class<?>, Method> applyOf = new java.util.HashMap<>();
    private static boolean applyTried;
    /** The model actually drawn for this view: Forge / NeoForge let a model swap itself per view (a spear held in your
     *  hand is often a bigger, different model than its inventory picture), and the spear's point is on that one. */
    private static BakedModel drawnModel(BakedModel model, ItemDisplayContext ctx) {
        if (model == null) return null;
        try {
            Method mApply = applyOf.get(model.getClass());
            if (mApply == null && !applyOf.containsKey(model.getClass())) {
                for (Method m : model.getClass().getMethods())
                    if (m.getName().equals("applyTransform") && m.getParameterCount() == 3 && m.getParameterTypes()[0] == ItemDisplayContext.class
                            && m.getParameterTypes()[1] == PoseStack.class && m.getParameterTypes()[2] == boolean.class) { mApply = m; break; }
                applyOf.put(model.getClass(), mApply);
                if (mApply == null && !applyTried) { applyTried = true; com.handsonextras.HO.warn("[HOD-SPEAR] can't ask " + model.getClass().getSimpleName() + " for its per-view model"); }
            }
            if (mApply == null) return model;
            boolean left = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            Object r = mApply.invoke(model, ctx, new PoseStack(), left);
            return r instanceof BakedModel b ? b : model;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return model; }
    }

    private static final java.util.Map<Item, float[]> customPoints = new java.util.HashMap<>();
    /** A spear drawn by its own code (a 3D model): drawn once into nothing, its point found from where its corners went. */
    private static float[] pointCustom(ItemStack stack, ItemDisplayContext ctx) {
        Item it = stack.getItem();
        if (customPoints.containsKey(it)) return customPoints.get(it);
        float[] r = null;
        try {
            java.util.List<float[]> vs = Capture.customItem(stack, ctx);
            r = fromVerts(vs, false);
            com.handsonextras.HO.debug("[HOD-SPEAR] " + BuiltInRegistries.ITEM.getKey(it) + " draws itself (" + vs.size() + " corners): point " + (r == null ? "unknown" : r[0] + ", " + r[1] + ", " + r[2] + " towards " + r[3] + ", " + r[4] + ", " + r[5]));
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
        if (r == null) r = new float[]{0.0F, 0.12F, 0.0F, 0.0F, 1.0F, 0.0F};   // (nothing to go by: up its y axis, as the trident)
        customPoints.put(it, r);
        return r;
    }

    /** The point from a model's corners: its very end (the middle of it) and which way it points, and how far it can slide. sprite: a flat item picture (it points to its top right). */
    private static float[] fromVerts(java.util.List<float[]> vs, boolean sprite) {
        if (vs == null || vs.size() < 3) return null;
        float cx = 0, cy = 0, cz = 0;
        for (float[] v : vs) { cx += v[0]; cy += v[1]; cz += v[2]; }
        cx /= vs.size(); cy /= vs.size(); cz /= vs.size();
        float[] a = null;
        if (sprite) {                                                    // (a picture: its point is the corner farthest from the bottom left)
            float best = -1;
            for (float[] v : vs) { float d = (v[0] - 0.1F) * (v[0] - 0.1F) + (v[1] - 0.1F) * (v[1] - 0.1F); if (d > best) { best = d; a = v; } }
            if (best < 0.05F) return null;
        } else {                                                        // (a 3D model: its two far ends; the point is the end up and to the right, as items are drawn)
            float[] e1 = null; float best = -1;
            for (float[] v : vs) { float d = (v[0] - cx) * (v[0] - cx) + (v[1] - cy) * (v[1] - cy) + (v[2] - cz) * (v[2] - cz); if (d > best) { best = d; e1 = v; } }
            float[] e2 = null; best = -1;
            for (float[] v : vs) { float d = (v[0] - e1[0]) * (v[0] - e1[0]) + (v[1] - e1[1]) * (v[1] - e1[1]) + (v[2] - e1[2]) * (v[2] - e1[2]); if (d > best) { best = d; e2 = v; } }
            if (best < 0.01F) return null;
            // which end is the point: the wider one (a blade, a trident's prongs), the shaft's end being thin
            float ux = e2[0] - e1[0], uy = e2[1] - e1[1], uz = e2[2] - e1[2], ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= ul; uy /= ul; uz /= ul;
            float w1 = 0, w2 = 0;
            for (float[] v : vs) {
                float rx = v[0] - e1[0], ry = v[1] - e1[1], rz = v[2] - e1[2], along = rx * ux + ry * uy + rz * uz;
                float px = rx - ux * along, py = ry - uy * along, pz = rz - uz * along, off = (float) Math.sqrt(px * px + py * py + pz * pz);
                if (along < ul * 0.2F) w1 = Math.max(w1, off);
                else if (along > ul * 0.8F) w2 = Math.max(w2, off);
            }
            a = Math.abs(w1 - w2) > ul * 0.02F ? (w1 > w2 ? e1 : e2) : ((e1[0] + e1[1] >= e2[0] + e2[1]) ? e1 : e2);
        }
        float dx = a[0] - cx, dy = a[1] - cy, dz = a[2] - cz, l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1e-3F) return null;
        dx /= l; dy /= l; dz /= l;
        float tip = a[0] * dx + a[1] * dy + a[2] * dz, butt = tip, span = 0;
        for (float[] v : vs) butt = Math.min(butt, v[0] * dx + v[1] * dy + v[2] * dz);
        span = Math.max(0.2F, tip - butt);
        float sx = 0, sy = 0, sz = 0; int sn = 0;                         // the middle of the very end (not one corner of it): the fish sits square on it
        for (float[] v : vs) if (v[0] * dx + v[1] * dy + v[2] * dz > tip - span * 0.06F) { sx += v[0]; sy += v[1]; sz += v[2]; sn++; }
        float tx = sn > 0 ? sx / sn : a[0], ty = sn > 0 ? sy / sn : a[1], tz = sn > 0 ? sz / sn : a[2];
        // the axis through the middle: from the middle of the butt end to the middle of the point end
        float bx = 0, by2 = 0, bz = 0; int bn = 0;
        for (float[] v : vs) if (v[0] * dx + v[1] * dy + v[2] * dz < butt + span * 0.06F) { bx += v[0]; by2 += v[1]; bz += v[2]; bn++; }
        if (bn > 0) {
            bx /= bn; by2 /= bn; bz /= bn;
            float ex = tx - bx, ey = ty - by2, ez = tz - bz, el = (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (el > 1e-3F) { dx = ex / el; dy = ey / el; dz = ez / el; }
        }
        float grip = Math.max(butt + 0.15F, 0.3F * dx + 0.3F * dy + 0.5F * dz);
        float by = Math.max(0.0F, Math.min(SLIDE_BY, (tip - 0.2F) - 0.35F - grip));
        return new float[]{tx, ty, tz, dx, dy, dz, by};
    }

    private static float[] point(Item it, BakedModel model) {
        Object pk = model == null ? it : model;                           // (one per model: a spear's in-hand model isn't its picture)
        if (points.containsKey(pk)) return points.get(pk);
        float[] r = null;
        try {
            java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> qs = new java.util.ArrayList<>();   // (every face: a 3D model's faces are often kept by side)
            if (model != null) {
                java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> q0 = model.getQuads(null, null, null);
                if (q0 != null) qs.addAll(q0);
                for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                    java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> q1 = model.getQuads(null, dir, null);
                    if (q1 != null) qs.addAll(q1);
                }
            }
            java.util.List<float[]> vs = new java.util.ArrayList<>();
            for (net.minecraft.client.renderer.block.model.BakedQuad q : qs) {
                int[] v = q.getVertices(); int stride = v.length / 4;
                for (int i = 0; i < 4; i++) vs.add(new float[]{Float.intBitsToFloat(v[i * stride]), Float.intBitsToFloat(v[i * stride + 1]), Float.intBitsToFloat(v[i * stride + 2])});
            }
            // a flat item picture has two big faces covering its whole square (their corners aren't the spear's point):
            // only its pixels' little edges count, they're where the spear really is
            java.util.List<float[]> edges = new java.util.ArrayList<>();
            for (int qi = 0; qi + 3 < vs.size(); qi += 4) {
                float x0 = 9, x1 = -9, y0 = 9, y1 = -9;
                for (int k = 0; k < 4; k++) { float[] w = vs.get(qi + k); x0 = Math.min(x0, w[0]); x1 = Math.max(x1, w[0]); y0 = Math.min(y0, w[1]); y1 = Math.max(y1, w[1]); }
                if (x1 - x0 > 0.3F && y1 - y0 > 0.3F) continue;
                for (int k = 0; k < 4; k++) edges.add(vs.get(qi + k));
            }
            if (edges.size() >= 12) vs = edges;
            float zmin = 9, zmax = -9;
            for (float[] v : vs) { zmin = Math.min(zmin, v[2]); zmax = Math.max(zmax, v[2]); }
            r = fromVerts(vs, zmax - zmin < 0.2F);                          // (thin: a flat item picture; thick: a 3D model)
            if (r == null) r = new float[]{0.85F, 0.85F, 0.5F, 0.7071F, 0.7071F, 0.0F};   // (no model to go by: corner to corner)
            com.handsonextras.HO.debug("[HOD-SPEAR] spear " + BuiltInRegistries.ITEM.getKey(it) + ": point at " + r[0] + ", " + r[1] + ", " + r[2] + " towards " + r[3] + ", " + r[4] + ", " + r[5]);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); r = new float[]{0.85F, 0.85F, 0.5F, 0.7071F, 0.7071F, 0.0F}; }
        points.put(pk, r);
        return r;
    }

    // ---------------------------------------------------------------- G: the spear slides down your hand, your other hand pulls the fish off
    private static long animNs = -1L;
    private static boolean sent, grabbed, trident, tugged, yanked;
    private static String heldKind;                                       // the fish your other hand's got (drawn in it, wiggling)
    private static Object heldData;                                       // (that very fish's data: a modded fish needs it to show at all)
    // when: the spear slides down; your hand reaches up to the fish; closes on it; lifts it up off the point; brings it down to you
    private static final float SLIDE = 0.9F, REACH0 = 0.5F, GRAB = 1.7F, SQUEEZE = 0.3F, TUG = 2.35F, LIFT = 2.85F, SHOW = 3.55F, END = 4.25F;   // (slow and easy)
    private static final float PULL = LIFT;
    private static Matrix4f fishMat;
    private static final float SLIDE_BY = 1.15F;

    /** (G, holding a spear with a fish on) start taking it off. */
    public static void startTakeOff() {
        if (animNs >= 0L) return;
        Minecraft mc = Minecraft.getInstance();
        ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        heldKind = com.handsonextras.Spears.fishKindOn(held);
        heldData = com.handsonextras.Spears.fishDataOn(held);
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(held.getItem());
        trident = key != null && key.toString().equals("minecraft:trident");
        animNs = System.nanoTime(); sent = false; grabbed = false; tugged = false; yanked = false;
        if (!trident) sfx("item.armor.equip_leather", 0.6F, 1.3F);        // (the shaft sliding through your fingers)
        com.handsonextras.HO.debug("[HOD-SPEAR] taking the fish off");
    }
    private static float animT() {
        if (animNs < 0L) return -1.0F;
        float t = (System.nanoTime() - animNs) / 1.0e9F;
        if (!grabbed && t >= GRAB + SQUEEZE * 0.5F) { grabbed = true; if (Float.isNaN(fishCam[0])) com.handsonextras.HO.warn("[HOD-SPEAR] never saw where the fish was on screen"); sfx("entity.player.attack.sweep", 0.25F, 1.8F); sfx("entity.cod.flop", 0.6F, 1.0F); }   // the grab
        if (!tugged && t >= GRAB + SQUEEZE) { tugged = true; sfx("item.trident.return", 0.35F, 1.6F); }   // (the tug: it grinding on the point)
        if (!yanked && t >= TUG) { yanked = true; sfx("entity.slime.squish_small", 0.8F, 0.8F); sfx("item.armor.equip_leather", 0.5F, 0.7F); }   // the yank: dragging it up the shaft
        if (!sent && t >= LIFT) { sfx("entity.slime.squish", 0.7F, 1.3F); sfx("item.trident.hit", 0.35F, 1.5F); }
        if (!sent && t >= LIFT) { sent = true; com.handsonextras.forge.PackReach.unSpear(); sfx("entity.item.pickup", 0.6F, 1.0F); sfx("entity.cod.flop", 0.8F, 1.2F); }   // off the point: yours
        if (t >= END) { animNs = -1L; return -1.0F; }
        return t;
    }
    public static boolean animating() { return animNs >= 0L; }
    private static float ease(float x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }
    /** How far the spear's slid down through your hand (item units): down, held, back up. (Not the trident.) */
    private static float slide() { return slide(SLIDE_BY); }
    private static float slide(float by) {
        float t = animT();
        if (t < 0) return 0;
        float sl = 0;
        if (!trident) {
            if (t < SLIDE) sl = by * ease(t / SLIDE);
            else if (t < PULL) sl = by;
            else sl = by * (1.0F - ease((t - PULL) / (END - PULL)));
        }
        return sl - drag(t);
    }
    /** Your spear hand fighting the pull: dragged up a touch with the fish, then (it pops off) snapping back with a wobble. */
    private static float drag(float t) {
        float g = GRAB + SQUEEZE;
        if (t < g) return 0;
        if (t < LIFT) return 0.10F * ease((t - g) / (LIFT - g));
        float x = t - LIFT;
        return 0.10F * (float) (Math.exp(-6.0 * x) * Math.cos(22.0 * x));
    }
    /** Once your other hand has it: not drawn on the spear any more. */
    static boolean fishTaken() { float t = animT(); return t >= GRAB + SQUEEZE * 0.5F; }

    /** (SpearFishMixin, before the spear's drawn) in your hand, during the take-off: slid down along its shaft. */
    public static void slideSpear(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, BakedModel model) {
        model = drawnModel(model, ctx);                                   // (the model really drawn here)
        if (animNs < 0L || stack == null || !com.handsonextras.Spears.isSpear(stack)) return;
        if (ctx != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                && ctx != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND && ctx != ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return;
        ResourceLocation key0 = BuiltInRegistries.ITEM.getKey(stack.getItem());
        float by = SLIDE_BY;
        if (key0 == null || !key0.toString().equals("minecraft:trident")) {
            float[] p0 = model != null && model.isCustomRenderer() ? null : point(stack.getItem(), model);
            by = p0 != null && p0.length > 6 ? p0[6] : SLIDE_BY * 0.6F;          // (never past the blade: your hand stops short of the fish)
        }
        float sl = slide(by);
        if (sl == 0) return;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        float[] p = key != null && key.toString().equals("minecraft:trident") ? new float[]{0, 0, 0, 0, 1, 0} : point(stack.getItem(), model);
        if (p == null) return;
        pose.translate(-p[3] * sl, -p[4] * sl, -p[5] * sl);
    }

    /** Where the fish is in front of your eyes (first person, this frame) and the way the spear points there. */
    private static final float[] fishCam = {Float.NaN, 0, 0};
    private static final float[] fishDir = {0.3F, 0.9F, -0.3F};
    // the vanilla left arm (ItemInHandRenderer.renderPlayerArm, resting): its shoulder and its fist, in front of your eyes
    private static final float SX = -0.485F, SY = -0.831F, SZ = -0.525F;
    private static final float FX = -0.715F, FY = -0.508F, FZ = -1.087F;

    /** Where your fist is (camera space) at this moment, or null when the arm's not out. */
    private static float[] fistAt(float t) {
        if (t < REACH0) return null;
        float gx = 0.35F, gy = 0.05F, gz = -1.1F;                          // (if we never saw the fish)
        if (!Float.isNaN(fishCam[0])) { gx = fishCam[0]; gy = fishCam[1]; gz = fishCam[2]; }
        float lowX = FX + 0.1F, lowY = FY - 0.75F, lowZ = FZ + 0.2F;       // (down below the screen: where it comes up from)
        if (t < GRAB) {                                                   // up from below, slowly, reaching for it
            float e = ease((t - REACH0) / (GRAB - REACH0));
            float arc = (float) Math.sin(e * Math.PI) * 0.08F;            // (a little swing out on the way)
            return new float[]{lowX + (gx - lowX) * e - arc, lowY + (gy - lowY) * e, lowZ + (gz - lowZ) * e + arc};
        }
        if (t < GRAB + SQUEEZE) {                                         // the fist closes round it
            float sq = (float) Math.sin((t - GRAB) / SQUEEZE * Math.PI);
            return new float[]{gx, gy - 0.015F * sq, gz};
        }
        float ux = fishDir[0], uy = fishDir[1], uz = fishDir[2];
        float g = GRAB + SQUEEZE;
        if (t < TUG) {                                                    // the tug: rocks it back down the shaft a touch, wrist turning
            float e = (float) Math.sin(ease((t - g) / (TUG - g)) * Math.PI);
            float w = (float) Math.sin((t - g) * 40.0) * 0.006F;
            return new float[]{gx - ux * 0.05F * e + w, gy - uy * 0.05F * e, gz - uz * 0.05F * e};
        }
        float liftBy = 0.6F;                                              // (well past the point: off it)
        float ox = gx + ux * liftBy, oy = gy + uy * liftBy, oz = gz + uz * liftBy;
        if (t < LIFT) {                                                   // the yank: fast up the shaft and off the point
            float x = (t - TUG) / (LIFT - TUG);
            float e = 1.0F - (1.0F - x) * (1.0F - x) * (1.0F - x);        // (quick out, easing at the end)
            return new float[]{gx + (ox - gx) * e, gy + (oy - gy) * e, gz + (oz - gz) * e};
        }
        float sx = 0.05F, sy = -0.12F, sz = -0.62F;                       // (held up in front of you, to look at)
        if (t < SHOW) {
            float e = ease((t - LIFT) / (SHOW - LIFT));
            float bob = (float) Math.sin((t - LIFT) * 9.0) * 0.012F * e;
            return new float[]{ox + (sx - ox) * e, oy + (sy - oy) * e + bob, oz + (sz - oz) * e};
        }
        float e = ease((t - SHOW) / (END - SHOW));                        // and down, out of sight, with it
        return new float[]{sx + (lowX - sx) * e, sy + (lowY - sy) * e, sz + (lowZ - sz) * e};
    }

    /** How far your wrist's turned (degrees, about the shaft): a twist into the tug, the yank, then turning it to show you. */
    private static float twist(float t) {
        float g = GRAB + SQUEEZE;
        if (t < g) return 0;
        if (t < TUG) return -20.0F * ease((t - g) / (TUG - g));
        if (t < LIFT) return -20.0F + 55.0F * ease((t - TUG) / (LIFT - TUG));
        if (t < SHOW) return 35.0F + 25.0F * ease((t - LIFT) / (SHOW - LIFT));
        return 60.0F;
    }

    private static Method mArm, mIIHR;
    private static Matrix4f handBase;
    private static long handBaseNs;
    /** Your other hand, during the take-off: reaches up, grabs the fish, lifts it off the point and brings it down. */
    public static void onHand(net.neoforged.neoforge.client.event.RenderHandEvent e) {
        try {
            if (e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
                handBase = new Matrix4f(e.getPoseStack().last().pose()); handBaseNs = System.nanoTime();
                if (bodyCam != null && handBaseNs - bodyNs < 100_000_000L && handBaseNs - handSeenNs > 100_000_000L) {   // (your body's spear, this frame)
                    Matrix4f ph = projection();                          // the hands' own lens: squeeze the world's to it, exactly
                    if (ph != null && ph.m00() != 0 && ph.m11() != 0) {
                        float kx = bodyPX / ph.m00(), ky = bodyPY / ph.m11();
                        Matrix4f k = new Matrix4f(kx, 0, 0, 0, 0, ky, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1);
                        Matrix4f m = new Matrix4f(k).mul(bodyMat);
                        float[] c = new float[3], d = new float[]{fishDir[0], fishDir[1], fishDir[2]};
                        take(m, c, d);
                        System.arraycopy(c, 0, fishCam, 0, 3); System.arraycopy(d, 0, fishDir, 0, 3); fishMat = m;
                        if (said.add("lens")) com.handsonextras.HO.debug("[HOD-SPEAR] lens world " + bodyPX + "," + bodyPY + " hands " + ph.m00() + "," + ph.m11());
                    }
                }
            }
            else handBaseNs = 0L;                                         // (the other hand's turn: that's the end of the spear hand)
            float t = animT();
            if (t < 0 || e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
            float[] f = fistAt(t);
            if (f == null) return;
            Minecraft mc = Minecraft.getInstance();
            if (mDisp == null) for (Method m : Minecraft.class.getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("EntityRenderDispatcher")) { mDisp = m; break; }
            Object disp = mDisp.invoke(mc);
            if (mIIHR == null) for (Method m : disp.getClass().getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("ItemInHandRenderer")) { mIIHR = m; break; }
            if (mIIHR == null) { if (said.add("noiihr")) com.handsonextras.HO.warn("[HOD-SPEAR] no hand renderer"); return; }
            Object iihr = mIIHR.invoke(disp);
            if (mArm == null) for (Method m : iihr.getClass().getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 6 && p[0] == PoseStack.class && p[2] == int.class && p[3] == float.class && p[4] == float.class && p[5].getSimpleName().equals("HumanoidArm")) {
                    m.setAccessible(true); mArm = m; break;
                }
            }
            if (mArm == null) { if (said.add("noarm")) com.handsonextras.HO.warn("[HOD-SPEAR] can't draw your other arm"); return; }
            Object left = Class.forName("net.minecraft.world.entity.HumanoidArm").getField("LEFT").get(null);
            PoseStack ps = e.getPoseStack();
            // the arm, pointed from (a slid-along) shoulder straight at where the fist should be, the fist right there
            org.joml.Vector3f d0 = new org.joml.Vector3f(FX - SX, FY - SY, FZ - SZ);
            float len = d0.length();
            org.joml.Vector3f toF = new org.joml.Vector3f(f[0] - SX, f[1] - SY, f[2] - SZ);
            if (toF.length() < 1e-3F) toF.set(d0);
            toF.normalize();
            float tw = (float) Math.toRadians(twist(t));
            org.joml.Quaternionf q = new org.joml.Quaternionf().rotationAxis(tw * 0.6F, toF.x, toF.y, toF.z).mul(new org.joml.Quaternionf().rotationTo(new org.joml.Vector3f(d0).normalize(), toF));
            float shX = f[0] - toF.x * len, shY = f[1] - toF.y * len, shZ = f[2] - toF.z * len;
            ps.pushPose();
            ps.translate(shX, shY, shZ);
            ps.mulPose(q);
            ps.translate(-SX, -SY, -SZ);
            mArm.invoke(iihr, ps, e.getMultiBufferSource(), e.getPackedLight(), 0.0F, 0.0F, left);
            ps.popPose();
            if (t >= GRAB + SQUEEZE * 0.5F && heldKind != null) {                         // the fish in your fist, still wiggling
                Object fish = fish(heldKind, heldData);
                if (fish != null) {
                    // just as it sat on the spear, carried by your fist (turned with your wrist, and turned to face you once off)
                    org.joml.Quaternionf r = new org.joml.Quaternionf().rotationAxis((float) Math.toRadians(twist(t)), fishDir[0], fishDir[1], fishDir[2]);
                    if (t > LIFT) {
                        float k = ease((t - LIFT) / (SHOW - LIFT));
                        r = new org.joml.Quaternionf().rotationAxis((float) Math.toRadians(-50.0 * k), 0.0F, 1.0F, 0.0F)
                                .mul(new org.joml.Quaternionf().rotationAxis((float) Math.toRadians(25.0 * k), 0.0F, 0.0F, 1.0F)).mul(r);
                    }
                    // (its turn and size, just as on the spear: the spear's frame in front of your eyes, minus where it was)
                    org.joml.Vector3f ax = new org.joml.Vector3f(1.0F, 0.0F, 0.0F), ay = new org.joml.Vector3f(0.0F, 1.0F, 0.0F), az = new org.joml.Vector3f(0.0F, 0.0F, 1.0F);
                    float sz = 0;
                    if (fishMat != null) { fishMat.transformDirection(ax); fishMat.transformDirection(ay); fishMat.transformDirection(az); sz = ax.length(); }
                    if (!(sz > 0.02F && sz < 3.0F)) {                            // (something odd: a plain upright fish instead)
                        if (said.add("oddmat")) com.handsonextras.HO.warn("[HOD-SPEAR] odd fish frame, size " + sz);
                        ax.set(0.65F, 0.0F, 0.0F); ay.set(0.0F, 0.65F, 0.0F); az.set(0.0F, 0.0F, 0.65F);
                    }
                    ps.pushPose();
                    ps.translate(f[0], f[1], f[2]);
                    ps.mulPose(r);
                    ps.mulPose(new Matrix4f(ax.x, ax.y, ax.z, 0, ay.x, ay.y, ay.z, 0, az.x, az.y, az.z, 0, 0, 0, 0, 1));
                    float flop = t > GRAB + SQUEEZE ? 2.2F : 1.0F;                // (fighting it harder once it's coming off)
                    float ticks = (System.nanoTime() - T0) / 5.0e7F * flop;
                    render(fish, ps, e.getMultiBufferSource(), e.getPackedLight(), ticks % 10000.0F);
                    ps.popPose();
                }
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    /** The hint, in our style: holding a spear with a fish on it. */
    public static void onGui(net.neoforged.neoforge.client.event.RenderGuiEvent.Post e) {
        try {
            try { Mastery.draw(e.getGuiGraphics(), Minecraft.getInstance()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (the Mastery panel, when open)
            try { MsgLift.frame(e.getGuiGraphics(), Minecraft.getInstance(), e.getGuiGraphics().guiWidth(), e.getGuiGraphics().guiHeight()); } catch (Throwable t) { com.handsonextras.HO.oops(t); }   // (action-bar messages above Hands-On's strip, bag off)
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || mc.player == null) return;
            if (animating()) return;
            ItemStack held = mc.player.getMainHandItem();
            if (!com.handsonextras.Spears.isSpear(held) || com.handsonextras.Spears.fishOn(held) == null) return;
            net.minecraft.client.gui.GuiGraphics g = e.getGuiGraphics();
            ChopBlock.hint(g, mc, g.guiWidth(), g.guiHeight() - 22, "Press " + Keys.name(Keys.FISH) + " to take the fish off");
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }

    private static void sfx(String id, float vol, float pitch) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) return;
            Object pos = mc.player.getClass().getMethod("blockPosition").invoke(mc.player);
            ((net.minecraft.world.level.Level) (Object) mc.level).playSound(mc.player, (net.minecraft.core.BlockPos) pos,
                    net.minecraft.sounds.SoundEvent.createVariableRangeEvent(com.handsonextras.HO.rl("minecraft", id)), net.minecraft.sounds.SoundSource.PLAYERS, vol, pitch);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); }
    }
}
