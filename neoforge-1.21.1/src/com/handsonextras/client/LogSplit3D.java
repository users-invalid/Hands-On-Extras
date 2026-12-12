package com.handsonextras.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/** A log, split down the middle in 3D: its own bark and rings, the cut faces its planks; the halves fall open. */
public final class LogSplit3D {
    private LogSplit3D() { }

    private static final float YAW = (float) Math.toRadians(20.0), TILT = (float) Math.toRadians(30.0);
    private static java.lang.reflect.Method mU0, mU1, mV0, mV1;
    private static String texFor = "";
    private static Object sprSide, sprTop, sprIn;
    private static boolean said;

    /** Draws the log (its bottom middle at x, y on the screen), S gui px per block pixel; open 0 = whole, 1 = fallen open. */
    static void draw(GuiGraphics g, ItemStack log, float x, float y, float S, float open) {
        try {
            textures(log);
            com.mojang.blaze3d.vertex.PoseStack ps = g.pose();
            org.joml.Matrix4f pose = ps.last().pose();
            net.minecraft.client.renderer.MultiBufferSource buf = g.bufferSource();
            com.mojang.blaze3d.vertex.VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.Sheets.solidBlockSheet());
            com.handsonextras.HO.flatLights();
            for (int side = -1; side <= 1; side += 2)
                new Half(side, open * (float) Math.toRadians(80.0) * side, open * 1.5F * side, x, y, S).box(vc, pose);
            g.flush();
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        } catch (Throwable e) { com.handsonextras.HO.oops(e);
            if (!said) { said = true; com.handsonextras.HO.warn("[HOD-CHOP] 3D log failed: " + e); }
        }
    }

    private static void textures(ItemStack log) throws Exception {
        ResourceLocation k = BuiltInRegistries.ITEM.getKey(log.getItem());
        String key = String.valueOf(k);
        if (key.equals(texFor) && sprSide != null) return;
        texFor = key;
        String ns = k.getNamespace(), p = k.getPath();
        boolean stripped = p.startsWith("stripped_");
        String rest = stripped ? p.substring(9) : p, base = rest, kind = "log";
        for (String end : new String[]{"_log", "_wood", "_stem", "_hyphae"}) if (rest.endsWith(end)) { base = rest.substring(0, rest.length() - end.length()); kind = end.substring(1); break; }
        String col = kind.equals("wood") ? "log" : kind.equals("hyphae") ? "stem" : kind;     // (wood / hyphae: the log's bark all round)
        String sideTex = (stripped ? "stripped_" : "") + base + "_" + col;
        sprSide = sprite(ns, "block/" + sideTex);
        sprTop = kind.equals("wood") || kind.equals("hyphae") ? sprSide : sprite(ns, "block/" + sideTex + "_top");
        sprIn = sprite(ns, "block/" + base + "_planks");
        if (mU0 == null) {
            Class<?> sc = sprSide.getClass();
            mU0 = find(sc, "getU0"); mU1 = find(sc, "getU1"); mV0 = find(sc, "getV0"); mV1 = find(sc, "getV1");
        }
    }
    private static Object sprite(String ns, String path) throws Exception {
        Object mc = Minecraft.getInstance();
        java.lang.reflect.Method m = null;
        for (java.lang.reflect.Method k : mc.getClass().getMethods()) if (k.getName().equals("getTextureAtlas")) { m = k; break; }
        @SuppressWarnings("unchecked")
        java.util.function.Function<ResourceLocation, Object> f = (java.util.function.Function<ResourceLocation, Object>) m.invoke(mc, com.handsonextras.HO.rl("minecraft", "textures/atlas/blocks.png"));
        return f.apply(com.handsonextras.HO.rl(ns, path));
    }
    private static java.lang.reflect.Method find(Class<?> c, String name) throws Exception {
        for (Class<?> k = c; k != null; k = k.getSuperclass())
            for (java.lang.reflect.Method m : k.getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == 0) { m.setAccessible(true); return m; }
        throw new NoSuchMethodException(name);
    }

    private static final class Half {
        final int side; final float ang, slide, ox, oy, S;
        final float cy = (float) Math.cos(YAW), sy = (float) Math.sin(YAW), ct = (float) Math.cos(TILT), st = (float) Math.sin(TILT);
        Half(int side, float ang, float slide, float ox, float oy, float S) { this.side = side; this.ang = ang; this.slide = slide; this.ox = ox; this.oy = oy; this.S = S; }
        float[] at(float x, float y, float z) {
            float px = 8.0F * side, ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
            float rx = x - px, ry = y;
            float tx = px + rx * ca + ry * sa + slide, ty = -rx * sa + ry * ca;
            float x1 = tx * cy + z * sy, z1 = -tx * sy + z * cy;
            float y2 = ty * ct - z1 * st, z2 = ty * st + z1 * ct;
            return new float[]{ox + x1 * S, oy - y2 * S, 220.0F + z2 * S * 0.12F};
        }
        float shade(float nx, float ny, float nz) {
            float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
            float tx = nx * ca + ny * sa, ty = -nx * sa + ny * ca;
            float x1 = tx * cy + nz * sy, z1 = -tx * sy + nz * cy;
            float y2 = ty * ct - z1 * st, z2 = ty * st + z1 * ct;
            return Math.max(0.45F, Math.min(1.0F, 0.55F + 0.35F * y2 + 0.25F * z2));
        }
        void box(com.mojang.blaze3d.vertex.VertexConsumer vc, org.joml.Matrix4f pose) throws Exception {
            float xo = 8.0F * side, xa = Math.min(0.0F, xo), xb = Math.max(0.0F, xo);
            float ua = side < 0 ? 0.0F : 0.5F, ub = side < 0 ? 0.5F : 1.0F;
            quad(vc, pose, sprTop, at(xa, 16, -8), at(xb, 16, -8), at(xb, 16, 8), at(xa, 16, 8), ua, 0, ub, 1, shade(0, 1, 0));
            quad(vc, pose, sprTop, at(xa, 0, 8), at(xb, 0, 8), at(xb, 0, -8), at(xa, 0, -8), ua, 0, ub, 1, shade(0, -1, 0));
            quad(vc, pose, sprSide, at(xa, 16, 8), at(xb, 16, 8), at(xb, 0, 8), at(xa, 0, 8), ua, 0, ub, 1, shade(0, 0, 1));
            quad(vc, pose, sprSide, at(xb, 16, -8), at(xa, 16, -8), at(xa, 0, -8), at(xb, 0, -8), 1 - ub, 0, 1 - ua, 1, shade(0, 0, -1));
            quad(vc, pose, sprSide, at(xo, 16, side * 8), at(xo, 16, -side * 8), at(xo, 0, -side * 8), at(xo, 0, side * 8), 0, 0, 1, 1, shade(side, 0, 0));
            quad(vc, pose, sprIn, at(0, 16, -8), at(0, 16, 8), at(0, 0, 8), at(0, 0, -8), 0, 0, 1, 1, shade(-side, 0, 0));   // the fresh-cut inside
        }
        void quad(com.mojang.blaze3d.vertex.VertexConsumer vc, org.joml.Matrix4f pose, Object spr, float[] a, float[] b, float[] c, float[] d,
                  float uA, float vA, float uB, float vB, float sh) throws Exception {
            float u0 = (Float) mU0.invoke(spr), u1 = (Float) mU1.invoke(spr), v0 = (Float) mV0.invoke(spr), v1 = (Float) mV1.invoke(spr);
            float U0 = u0 + (u1 - u0) * uA, U1 = u0 + (u1 - u0) * uB, V0 = v0 + (v1 - v0) * vA, V1 = v0 + (v1 - v0) * vB;
            float[][] p = {a, b, c, d}, uv = {{U0, V0}, {U1, V0}, {U1, V1}, {U0, V1}};
            org.joml.Vector3f v = new org.joml.Vector3f();
            for (int k = 0; k < 4; k++) { v.set(p[k][0], p[k][1], p[k][2]); pose.transformPosition(v); com.handsonextras.HO.vtx(vc, v.x, v.y, v.z, sh, sh, sh, 1.0F, uv[k][0], uv[k][1], 655360, 0xF000F0, 0.0F, 1.0F, 0.0F); }
            for (int k = 3; k >= 0; k--) { v.set(p[k][0], p[k][1], p[k][2]); pose.transformPosition(v); com.handsonextras.HO.vtx(vc, v.x, v.y, v.z, sh, sh, sh, 1.0F, uv[k][0], uv[k][1], 655360, 0xF000F0, 0.0F, 1.0F, 0.0F); }
        }
    }
}
