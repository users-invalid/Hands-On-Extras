package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemStack;

/**
 * Out in the world (nobody at it), a chopping block shows what lies on it with the very models the close-up uses:
 * the log (its halves, standing or laid flat, the cut where an axe went in), the planks and a stuck axe (the same 3D
 * axe). The server keeps an invisible marker over each block named with what's there (ChopShow); this draws it
 * in its place (ChopOutMixin, as the marker itself would be drawn).
 */
public final class ChopOut {
    private ChopOut() { }

    /** (ChopOutMixin) is this our marker? Then it's drawn here, and true. */
    public static boolean draw(net.minecraft.world.entity.Entity e, double x, double y, double z, PoseStack ps, MultiBufferSource buf, int light) {
        try {
            if (e == null || !isDisplay(e.getClass())) return false;
            net.minecraft.network.chat.Component nm = e.getCustomName();
            if (nm == null) return false;
            String s = nm.getString();
            if (!s.startsWith("hox_chop|")) return false;
            String[] f = s.split("\\|", -1);
            if (f.length < 12) return true;
            ps.pushPose();
            try {
                ps.translate((float) (x), (float) (y), (float) (z));                                       // (the block's top, its middle)
                String logId = f[1];
                int halves = parse(f[2], 0), flat = parse(f[3], 0), cut = parse(f[4], -1);
                float yaw = f[5].equals("x") ? 0.0F : parse(f[5], 0);
                ps.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(yaw)));   // (the cut's way round: the close-up's z along it)
                ps.translate((float) (-0.5), (float) (-1.0), (float) (-0.5));
                ps.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);            // scene pixels, as in the close-up
                int where = cut < 0 ? -1 : cut / 4;
                if (!logId.equals("-")) {
                    ItemStack log = stack(logId);
                    skin = log.isEmpty() ? null : ChopBlock.skinOf(log);
                    String m = log.isEmpty() ? "oak" : ChopBlock.modelOf(log);
                    boolean whole = halves == 0;
                    if (whole) {
                        model(ps, buf, light, m + (where == 0 ? "_a_crack" : "_a"), 8, 16, 8, 0, 0);
                        model(ps, buf, light, m + (where == 0 ? "_b_crack" : "_b"), 8, 16, 8, 0, 0);
                    } else {
                        if ((halves & 2) != 0) {
                            if ((flat & 2) != 0) model(ps, buf, light, m + (where == 1 ? "_flat_crack" : "_flat"), 8, 16, 13, 0, 0);
                            else model(ps, buf, light, m + "_a", 8, 16, 8, -2.4F, 7.0F);
                        }
                        if ((halves & 1) != 0) {
                            if ((flat & 1) != 0) model(ps, buf, light, m + (where == 2 ? "_flat_crack" : "_flat"), 8, 16, 3, 0, 0);
                            else model(ps, buf, light, m + "_b", 8, 16, 8, 2.4F, -7.0F);
                        }
                    }
                }
                skin = null;
                float[][] planks = {{4.5F, 16.02F, 4.5F, 15}, {11.5F, 16.02F, 4.5F, -20}, {4.5F, 16.06F, 11.5F, -10}, {11.5F, 16.06F, 11.5F, 25}};
                for (int i = 0; i < 4; i++) {
                    if (f[6 + i].equals("-")) continue;
                    ItemStack p = stack(f[6 + i]);
                    if (!p.isEmpty()) item(ps, buf, light, p, planks[i]);
                }
                if (!f[10].equals("-")) {
                    ItemStack ax = stack(f[10]);
                    { ItemStack whole = carried(e); if (whole != null && !whole.isEmpty() && whole.getItem() == ax.getItem()) ax = whole; }   // (the whole axe the server put on the marker)
                    if (f.length > 12 && f[12].equals("1") && !ax.isEmpty()) { ax = ax.copy(); net.minecraft.nbt.CompoundTag e1 = new net.minecraft.nbt.CompoundTag(); e1.putString("id", "minecraft:unbreaking"); e1.putShort("lvl", (short) 1); net.minecraft.nbt.ListTag l1 = new net.minecraft.nbt.ListTag(); l1.add(e1); ax.getOrCreateTag().put("Enchantments", l1); }   // (shiny: an enchanted axe)
                    int slot = parse(f[11], 0), w = slot / 4;
                    if (!ax.isEmpty()) {
                        if (w == 0) Axe3D.drawWorld(ps, buf, ax, 8.0F, 32.0F, 8.0F, 3.0F, 0.8F, light, 40.0F, ChopBlock.LEAN);
                        else Axe3D.drawWorld(ps, buf, ax, 8.0F, 21.0F, w == 1 ? 13.0F : 3.0F, 1.5F, 0.8F, light, 40.0F, ChopBlock.LEAN);
                    }
                }
            } finally { ps.popPose(); }
            return true;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return false; }
    }

    private static Class<?> itemDisplay;
    /** (cheap: asked for every entity drawn) an item display? */
    static boolean isDisplay(Class<?> c) {
        if (itemDisplay == null) { if (!c.getSimpleName().equals("ItemDisplay")) return false; itemDisplay = c; }
        return c == itemDisplay;
    }
    private static int parse(String s, int d) { try { return Integer.parseInt(s); } catch (Throwable t) { return d; } }

    private static final java.util.Map<String, ItemStack> STACKS = new java.util.HashMap<>();
    private static ItemStack stack(String id) {
        return STACKS.computeIfAbsent(id, k -> {
            try {
                int c = k.indexOf(':');
                net.minecraft.world.item.Item it = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(k.substring(0, c), k.substring(c + 1)));
                return it == null ? ItemStack.EMPTY : new ItemStack(it);
            } catch (Throwable t) { return ItemStack.EMPTY; }
        });
    }

    // ---- a scene model (handson_delight:diegesis/chop/...), at a node's spot: moved dx along x and leaning rz round z
    private static java.lang.reflect.Method mGetModel, mQuads, mVerts;
    private static Object platform;
    private static Object[] dirs = new Object[0];
    private static int[] verts(Object quad) throws Exception {
        if (mVerts == null)
            for (java.lang.reflect.Method m : quad.getClass().getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType() == int[].class) { mVerts = m; break; }
        return mVerts == null ? null : (int[]) mVerts.invoke(quad);
    }
    /** (set while drawing another mod's wood) its [bark, end, inner] pictures. */
    static Object[] skin;
    /** (ChopBlock's painter) a chop model at a node's own spot, in this wood's pictures. */
    static void paintChop(PoseStack ps, MultiBufferSource buf, int light, String name, Object[] sk) {
        Object[] was = skin; skin = sk;
        try { model(ps, buf, light, name, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F); } catch (Throwable t) { com.handsonextras.HO.oops(t); } finally { skin = was; }
    }
    private static void model(PoseStack ps, MultiBufferSource buf, int light, String name, float nx, float ny, float nz, float dx, float rz) throws Exception {
        if (mGetModel == null) {
            Class<?> cp = Class.forName("com.pockyl.diegesis.platform.ClientPlatform");
            platform = cp.getField("INSTANCE").get(null);
            mGetModel = cp.getMethod("getModel", net.minecraft.resources.ResourceLocation.class);
        }
        Object model = mGetModel.invoke(platform, new net.minecraft.resources.ResourceLocation("handson_delight", "diegesis/chop/" + name));
        if (model == null) return;
        if (mQuads == null) {
            for (java.lang.reflect.Method m : model.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 3 && java.util.List.class.isAssignableFrom(m.getReturnType()) && p[1].isEnum()) { mQuads = m; dirs = p[1].getEnumConstants(); break; }
            }
        }
        ps.pushPose();
        ps.translate((float) (nx + dx), (float) (ny), (float) (nz));
        if (rz != 0.0F) ps.mulPose(new org.joml.Quaternionf().rotationZ((float) Math.toRadians(rz)));
        ps.translate((float) (-8.0), (float) (0.0), (float) (-8.0));
        ps.scale(16.0F, 16.0F, 16.0F);
        // its quads, straight into the buffer (as they are: no tint, no overlay), shaded by which way they face
        com.mojang.blaze3d.vertex.VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.Sheets.solidBlockSheet());
        org.joml.Matrix4f pose = ps.last().pose();
        org.joml.Vector3f v = new org.joml.Vector3f();
        for (int di = -1; di < dirs.length; di++) {
            java.util.List<?> qs = (java.util.List<?>) mQuads.invoke(model, null, di < 0 ? null : dirs[di], null);
            if (qs == null) continue;
            for (Object q : qs) {
                int[] d = verts(q);
                if (d == null || d.length < 32) continue;
                Object to = null, from = null;                             // (another mod's wood: oak's pictures swapped for its own)
                float[] tn = null;
                if (skin != null) { from = ChopSkin.spriteOfQuad(q); int r = ChopSkin.role(from); if (r == 2) { to = skin[2]; tn = (float[]) skin[3]; } else if (r >= 0) to = skin[r]; }
                float ax = Float.intBitsToFloat(d[8]) - Float.intBitsToFloat(d[0]), ay = Float.intBitsToFloat(d[9]) - Float.intBitsToFloat(d[1]), az = Float.intBitsToFloat(d[10]) - Float.intBitsToFloat(d[2]);
                float bx = Float.intBitsToFloat(d[16]) - Float.intBitsToFloat(d[0]), by = Float.intBitsToFloat(d[17]) - Float.intBitsToFloat(d[1]), bz = Float.intBitsToFloat(d[18]) - Float.intBitsToFloat(d[2]);
                float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                float ab = Math.abs(cx) + Math.abs(cy) + Math.abs(cz) + 1e-6F;
                float sh = Math.abs(cy) / ab > 0.6F ? (cy > 0 ? 1.0F : 0.5F) : Math.abs(cz) / ab > 0.6F ? 0.8F : 0.6F;
                for (int i = 0; i < 4; i++) {
                    int o = i * 8;
                    v.set(Float.intBitsToFloat(d[o]), Float.intBitsToFloat(d[o + 1]), Float.intBitsToFloat(d[o + 2]));
                    pose.transformPosition(v);
                    float[] uv = to == null ? new float[]{Float.intBitsToFloat(d[o + 4]), Float.intBitsToFloat(d[o + 5])} : ChopSkin.remap(from, to, Float.intBitsToFloat(d[o + 4]), Float.intBitsToFloat(d[o + 5]));
                    vc.vertex(v.x, v.y, v.z, tn == null ? sh : Math.min(1.0F, sh * tn[0]), tn == null ? sh : Math.min(1.0F, sh * tn[1]), tn == null ? sh : Math.min(1.0F, sh * tn[2]), 1.0F, uv[0], uv[1], 655360, light, 0.0F, 1.0F, 0.0F);
                }
            }
        }
        ps.popPose();
    }

    // ---- an item lying flat on the block (as the close-up's "flat" display)
    private static java.lang.reflect.Method mStatic;
    private static Object itemRenderer, ctxNone;
    private static java.lang.reflect.Method mGetItemModel;
    private static final java.util.Map<Class<?>, java.lang.reflect.Method> QUADS = new java.util.HashMap<>();
    private static void item(PoseStack ps, MultiBufferSource buf, int light, ItemStack st, float[] at) throws Exception {
        if (itemRenderer == null) {
            Object mc = net.minecraft.client.Minecraft.getInstance();
            for (java.lang.reflect.Method m : mc.getClass().getMethods())
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("ItemRenderer")) { itemRenderer = m.invoke(mc); break; }
            for (java.lang.reflect.Method m : itemRenderer.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 8 && p[0] == ItemStack.class && p[1].isEnum() && p[2] == int.class && p[3] == int.class && p[4] == PoseStack.class) { mStatic = m; ctxNone = p[1].getEnumConstants()[8]; }
                if (p.length == 4 && p[0] == ItemStack.class && p[3] == int.class && m.getReturnType().isInterface() && !p[1].isPrimitive()) mGetItemModel = m;
            }
        }
        ps.pushPose();
        ps.translate((float) (at[0]), (float) (at[1] + 2.2F), (float) (at[2]));
        { float h = (float) Math.toRadians(45); ps.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(at[3]))); }
        ps.scale(8.5F, 8.5F, 8.5F);
        // its own model, held as an item frame holds it, its quads straight into the buffer (as the log: no red tint)
        Object bm = mGetItemModel == null ? null : mGetItemModel.invoke(itemRenderer, st, null, null, 0);
        if (bm != null) {
            for (java.lang.reflect.Method m : bm.getClass().getMethods())
                if (m.getName().equals("applyTransform") && m.getParameterCount() == 3) { Object r = m.invoke(bm, ctxNone, ps, false); if (r != null) bm = r; break; }
            ps.translate(-0.5F, -0.5F, -0.5F);
            emit(ps, buf, light, bm);
        } else if (mStatic != null) {
            mStatic.invoke(itemRenderer, st, ctxNone, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, ps, buf, null, 0);
        }

        ps.popPose();
    }
    private static void emit(PoseStack ps, MultiBufferSource buf, int light, Object model) throws Exception {
        java.lang.reflect.Method qm = QUADS.get(model.getClass());
        if (qm == null) {
            for (java.lang.reflect.Method m : model.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 3 && java.util.List.class.isAssignableFrom(m.getReturnType()) && p[1].isEnum()) { qm = m; if (dirs.length == 0) dirs = p[1].getEnumConstants(); break; }
            }
            if (qm == null) return;
            QUADS.put(model.getClass(), qm);
        }
        // its quads, straight into the buffer (as they are: no tint, no overlay), shaded by which way they face
        com.mojang.blaze3d.vertex.VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.Sheets.solidBlockSheet());
        org.joml.Matrix4f pose = ps.last().pose();
        org.joml.Vector3f v = new org.joml.Vector3f();
        for (int di = -1; di < dirs.length; di++) {
            java.util.List<?> qs = (java.util.List<?>) qm.invoke(model, null, di < 0 ? null : dirs[di], null);
            if (qs == null) continue;
            for (Object q : qs) {
                int[] d = verts(q);
                if (d == null || d.length < 32) continue;
                float ax = Float.intBitsToFloat(d[8]) - Float.intBitsToFloat(d[0]), ay = Float.intBitsToFloat(d[9]) - Float.intBitsToFloat(d[1]), az = Float.intBitsToFloat(d[10]) - Float.intBitsToFloat(d[2]);
                float bx = Float.intBitsToFloat(d[16]) - Float.intBitsToFloat(d[0]), by = Float.intBitsToFloat(d[17]) - Float.intBitsToFloat(d[1]), bz = Float.intBitsToFloat(d[18]) - Float.intBitsToFloat(d[2]);
                float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                float ab = Math.abs(cx) + Math.abs(cy) + Math.abs(cz) + 1e-6F;
                float sh = Math.abs(cy) / ab > 0.6F ? (cy > 0 ? 1.0F : 0.5F) : Math.abs(cz) / ab > 0.6F ? 0.8F : 0.6F;
                for (int i = 0; i < 4; i++) {
                    int o = i * 8;
                    v.set(Float.intBitsToFloat(d[o]), Float.intBitsToFloat(d[o + 1]), Float.intBitsToFloat(d[o + 2]));
                    pose.transformPosition(v);
                    vc.vertex(v.x, v.y, v.z, sh, sh, sh, 1.0F, Float.intBitsToFloat(d[o + 4]), Float.intBitsToFloat(d[o + 5]), 655360, light, 0.0F, 1.0F, 0.0F);
                }
            }
        }
            }
    private static final java.util.Map<Class<?>, java.lang.reflect.Method> CARRIED = new java.util.HashMap<>();
    /** The item the marker carries (the item display's own item, synced by the game with all its data), or null. */
    private static ItemStack carried(net.minecraft.world.entity.Entity e) {
        try {
            java.lang.reflect.Method m = CARRIED.get(e.getClass());
            if (m == null && !CARRIED.containsKey(e.getClass())) {
                for (Class<?> c = e.getClass(); c != null && m == null; c = c.getSuperclass())
                    for (java.lang.reflect.Method x : c.getDeclaredMethods())
                        if (x.getParameterCount() == 0 && x.getReturnType() == ItemStack.class && !java.lang.reflect.Modifier.isStatic(x.getModifiers())) { m = x; m.setAccessible(true); break; }
                CARRIED.put(e.getClass(), m);
            }
            return m == null ? null : (ItemStack) m.invoke(e);
        } catch (Throwable t) { return null; }
    }
}
