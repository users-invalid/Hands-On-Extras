package com.handsonextras.client;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Draws your arm with every face pointing at the light, so it comes out evenly lit with no shading, the way the
 *  1.20.1 arm looks. (1.21.1 shades the arm's faces by how it is turned, so it went dark and light as you moved.) */
final class ArmFlat implements VertexConsumer {
    private final VertexConsumer to;
    ArmFlat(VertexConsumer to) { this.to = to; }
    private final float[] cur = new float[14];
    private final float[][] quad = new float[4][];
    private int n;
    @Override public VertexConsumer addVertex(float x, float y, float z) { cur[0] = x; cur[1] = y; cur[2] = z; return this; }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) { cur[3] = r; cur[4] = g; cur[5] = b; cur[6] = a; return this; }
    @Override public VertexConsumer setUv(float u, float v) { cur[7] = u; cur[8] = v; return this; }
    @Override public VertexConsumer setUv1(int u, int v) { cur[9] = (u & 0xFFFF) | (v << 16); return this; }
    @Override public VertexConsumer setUv2(int u, int v) { cur[10] = (u & 0xFFFF) | (v << 16); return this; }
    @Override public VertexConsumer setNormal(float x, float y, float z) {
        // the normal comes last: the corner's done. Shaded by how squarely its face looks at you, and laid straight at
        // both lights (the game adds no shading of its own)
        float k = Shade.shadeOf(x, y, z);
        float[] v = cur.clone();
        v[3] *= k; v[4] *= k; v[5] *= k;
        quad[n++] = v;
        if (n == 4) {
            n = 0;
            java.util.List<float[]> out = ArmStretch.active() ? ArmStretch.face(quad) : java.util.Arrays.asList(quad[0], quad[1], quad[2], quad[3]);
            for (float[] o : out) {
                int ov = (int) o[9], li = (int) o[10];
                to.addVertex(o[0], o[1], o[2]).setColor((int) o[3], (int) o[4], (int) o[5], (int) o[6]).setUv(o[7], o[8])
                        .setUv1(ov & 0xFFFF, ov >>> 16).setUv2(li & 0xFFFF, li >>> 16).setNormal(0.0F, 0.0F, 1.0F);
            }
        }
        return this;
    }

    /** Both lights straight at the arm (so each face is fully lit), and the arm's buffers wrapped. */
    static net.minecraft.client.renderer.MultiBufferSource wrap(net.minecraft.client.renderer.MultiBufferSource src) {
        org.joml.Vector3f l = new org.joml.Vector3f(0.0F, 0.0F, 1.0F);
        com.mojang.blaze3d.systems.RenderSystem.setShaderLights(l, new org.joml.Vector3f(0.0F, 0.0F, 1.0F));
        return rt -> new ArmFlat(src.getBuffer(rt));
    }
}
