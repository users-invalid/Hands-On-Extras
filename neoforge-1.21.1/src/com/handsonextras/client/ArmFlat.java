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
        // the normal comes last: the corner's done. Lit from where you look at it, so it reads the same however the arm
        // turns: the face toward you full bright, sides a little less, top and bottom a little less again; no face you
        // can see ever goes dark. (Laid straight at both lights, so the game adds nothing on top.)
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        float k = 1.0F;
        if (l > 1.0E-6F) k = Math.min(1.0F, 0.55F + 0.45F * Math.abs(z / l) + 0.27F * Math.abs(x / l) + 0.17F * Math.abs(y / l));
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

    /** Both lights straight at the arm (our own shading above does the rest), and the arm's buffers wrapped (for the full arms' stretch). */
    static net.minecraft.client.renderer.MultiBufferSource wrap(net.minecraft.client.renderer.MultiBufferSource src) {
        org.joml.Vector3f l = new org.joml.Vector3f(0.0F, 0.0F, 1.0F);
        com.mojang.blaze3d.systems.RenderSystem.setShaderLights(l, new org.joml.Vector3f(0.0F, 0.0F, 1.0F));
        return rt -> new ArmFlat(src.getBuffer(rt));
    }
}
