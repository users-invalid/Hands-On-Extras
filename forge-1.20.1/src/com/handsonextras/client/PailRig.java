package com.handsonextras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pockyl.diegesis.api.client.NodePainter;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The bucket pour, drawn in 3D exactly like the approved preview (pour_z2.py): your own arm (your skin) with the hand
 * flat against the bucket's right side, the bucket turned a little to sit square in the hand, and arm, hand and bucket
 * turning as one piece about the line you look along (turned 20 degrees so the front-left corner goes lowest and the
 * pour comes out of it).
 *
 * The maths is done in the preview's own frame: x = right, y = away from you, z = up, in bucket pixels, with the
 * bucket's middle C = (0, 0, 5.5) (its anchor). The scene gets it through B (the camera's right / forward / up in the
 * scene) and the bucket's scale. Painted from our own plain node "pail_arm" (left where it is, so its painting space
 * is the scene's).
 */
public final class PailRig implements NodePainter {
    static final PailRig INSTANCE = new PailRig();

    // ---- the preview's fixed numbers
    private static final double W = 5.8;                                   // arm thickness (bucket is 10 across)
    private static final double[] C = {0, 0, 5.5};
    private static final double[][] YAW = rz(Math.toRadians(16));          // the bucket square in the hand
    private static final double[][] A0 = mul(rz(Math.toRadians(16)), rx(Math.toRadians(22)));   // the arm, as held
    private static final double[] G0;                                      // the fingertips: on the bucket's right side
    private static final double[] U;                                       // what it all turns about
    private static final double END;                                       // how far over it goes
    static {
        double[] g = mulv(YAW, new double[]{5.0 + W / 2 + 0.02, 4.5, 2.0});
        G0 = new double[]{C[0] + g[0], C[1] + g[1], C[2] + g[2]};
        double phi = Math.toRadians(-20);
        U = new double[]{Math.sin(phi), Math.cos(phi), 0};
        double[] top = {C[0] - G0[0], C[1] - G0[1], C[2] + 5.5 - G0[2]};
        double a = mulv(rax(U, Math.toRadians(40)), top)[0], b = mulv(rax(U, Math.toRadians(-40)), top)[0];
        END = Math.toRadians(75) * (a < b ? 1 : -1);                       // whichever way takes the rim to the left
    }

    // ---- what HandCursor sets each frame
    volatile boolean active;
    StationView st;
    ItemStack stack = ItemStack.f_41583_;
    float px, py, pz, scale = 0.36F, tilt;                                 // the bucket's middle in the scene, its size, how far over (0..1)
    private long logAt, whyAt;
    /** When it last really drew something (HandCursor falls back to the plain bucket and flat arm if it doesn't). */
    volatile long drewAt;
    volatile long calls;
    private void why(String w) {
        if (System.nanoTime() - whyAt > 2_000_000_000L) { whyAt = System.nanoTime(); com.handsonextras.HO.debug("[HOD-BUCKET] 3D pour not drawn: " + w); }
    }

    private PailRig() {}

    @Override
    public void paint(PoseStack ps, MultiBufferSource buffers, int light) {
        calls++;
        if (!active || st == null) { why(active ? "no station" : "not on"); return; }
        try {
            Minecraft mc = Minecraft.m_91087_();
            double[][] B = frame(mc);
            if (B == null) { why("no camera frame (toWorld)"); return; }
            double s = scale;
            double[][] R = rax(U, END * tilt);

            // the bucket: model pixels about its middle (8, 8, 8) -> the preview (x, depth, up) -> turned -> the scene
            double[][] Pm = {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}};           // model (x, y up, z) -> preview (x, -z, y)
            double[][] Lb = mul(B, mul(R, mul(YAW, Pm)));
            double[] off = add(sub(G0, C), mulv(R, add(sub(C, G0), mulv(YAW, new double[]{0, 0, 2.5}))));
            double[] Tb = add(new double[]{px, py, pz}, scl(mulv(B, off), s));
            ps.m_85836_();
            ps.m_252880_((float) Tb[0], (float) Tb[1], (float) Tb[2]);
            ps.m_252781_(quat(Lb));
            ps.m_85841_((float) (16 * s), (float) (16 * s), (float) (16 * s));
            mc.m_91291_().m_269128_(stack, ItemDisplayContext.NONE, light, 655360, ps, buffers, mc.f_91073_, 0);
            ps.m_85849_();

            // your arm: the player model's right arm, its fingertip end at G0, running back along the arm
            LocalPlayer player = mc.f_91074_;
            EntityRenderer<?> r = player == null ? null : mc.m_91290_().m_114382_(player);
            if (r instanceof PlayerRenderer pr) {
                double k = W / 4.0, kl = 60.0 / 12.0;                      // 4 px thick -> 5.8; 12 px long -> 60 (as in the preview)
                double[][] Ry180 = {{-1, 0, 0}, {0, 1, 0}, {0, 0, -1}};    // its palm side (+x) toward the bucket (-x)
                double[][] Qa = mul(B, mul(mul(R, A0), Ry180));
                double[] Ta = add(new double[]{px, py, pz}, scl(mulv(B, sub(G0, C)), s));
                ps.m_85836_();
                ps.m_252880_((float) Ta[0], (float) Ta[1], (float) Ta[2]);
                ps.m_252781_(quat(Qa));
                ps.m_85841_((float) (s * k * 16), (float) (s * kl * 16), (float) (s * k * 16));
                ps.m_252880_(6.0F / 16.0F, -12.0F / 16.0F, 0.0F);         // the fingertip end's middle to here
                pr.m_117770_(ps, buffers, light, player);
                ps.m_85849_();
            }
            drewAt = System.nanoTime();
            if (System.nanoTime() - logAt > 2_000_000_000L) {
                logAt = System.nanoTime();
                com.handsonextras.HO.debug("[HOD-BUCKET] 3D pour drawn: at " + px + "," + py + "," + pz + " size " + s + " tilt " + tilt);
            }
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            if (System.nanoTime() - logAt > 2_000_000_000L) { logAt = System.nanoTime(); com.handsonextras.HO.warn("[HOD-BUCKET] 3D pour failed: " + t); t.printStackTrace(); }
        }
    }

    /** Where it pours from: the lowest corner of the rim, in the scene (null if unknown). */
    float[] lip() {
        try {
            double[][] B = frame(Minecraft.m_91087_());
            if (B == null) return null;
            double[][] R = rax(U, END * tilt);
            double[] best = null;
            for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                double[] q = {5.0 * sx, 5.0 * sy, 11.0};
                double[] q1 = add(C, mulv(YAW, sub(q, C)));
                double[] q2 = add(G0, mulv(R, sub(q1, G0)));
                double[] w = add(new double[]{px, py, pz}, scl(mulv(B, sub(q2, C)), scale));
                if (best == null || w[1] < best[1]) best = w;
            }
            return new float[]{(float) best[0], (float) best[1], (float) best[2]};
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    /** Where the pouring corner (the rim's lowest corner) is, from where the bucket would be held upright, in the
     *  scene, for a tilt and bucket size. Null if unknown. */
    static float[] lipOffset(StationView st, float tilt, float s) {
        try {
            PailRig r = INSTANCE;
            r.st = st;
            double[][] B = r.frame(Minecraft.m_91087_());
            if (B == null) return null;
            double[][] R = rax(U, END * tilt);
            double[] best = null;
            for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                double[] q = {5.0 * sx, 5.0 * sy, 11.0};
                double[] q1 = add(C, mulv(YAW, sub(q, C)));
                double[] q2 = add(G0, mulv(R, sub(q1, G0)));
                double[] w = scl(mulv(B, sub(q2, C)), s);
                if (best == null || w[1] < best[1]) best = w;
            }
            return new float[]{(float) best[0], (float) best[1], (float) best[2]};
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    /** All four rim corners, as offsets from where the bucket's middle would be upright (scene px). Null if unknown. */
    static float[][] rimCorners(StationView st, float tilt, float s) {
        try {
            PailRig r = INSTANCE;
            r.st = st;
            double[][] B = r.frame(Minecraft.m_91087_());
            if (B == null) return null;
            double[][] R = rax(U, END * tilt);
            float[][] out = new float[4][];
            int i = 0;
            for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                double[] q = {5.0 * sx, 5.0 * sy, 11.0};
                double[] q1 = add(C, mulv(YAW, sub(q, C)));
                double[] q2 = add(G0, mulv(R, sub(q1, G0)));
                double[] w = scl(mulv(B, sub(q2, C)), s);
                out[i++] = new float[]{(float) w[0], (float) w[1], (float) w[2]};
            }
            return out;
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    /** Where your fingertips are, in the scene. */
    float[] grip() {
        try {
            double[][] B = frame(Minecraft.m_91087_());
            if (B == null) return null;
            double[] w = add(new double[]{px, py, pz}, scl(mulv(B, sub(G0, C)), scale));
            return new float[]{(float) w[0], (float) w[1], (float) w[2]};
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    /**
     * The bucket's own pose for a tilt (0..1), as in the preview: {dx, dy, dz, rotX, rotY, rotZ}. d is how far its
     * middle moves from where it'd be upright (it swings round your hand), in scene pixels for bucket size s; the
     * rotation is for NodeView.rotateTo (Diegesis turns by Y, then X, then Z, in degrees). Null if unknown.
     */
    static float[] pose(StationView st, float tilt, float s) {
        try {
            PailRig r = INSTANCE;
            r.st = st;
            double[][] B = r.frame(Minecraft.m_91087_());
            if (B == null) { poseWhy("no camera frame: " + r.frameWhy); return null; }
            double[][] R = rax(U, END * tilt);
            double[][] Pm = {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}};
            double[][] Q = mul(B, mul(R, mul(YAW, Pm)));
            double detB = B[0][0] * (B[1][1] * B[2][2] - B[1][2] * B[2][1]) - B[0][1] * (B[1][0] * B[2][2] - B[1][2] * B[2][0]) + B[0][2] * (B[1][0] * B[2][1] - B[1][1] * B[2][0]);
            if (detB < 0) {                                                // the scene is mirrored: mirror the (symmetric) bucket too
                for (int i = 0; i < 3; i++) Q[i][0] = -Q[i][0];
                if (!mirrorLogged) { mirrorLogged = true; com.handsonextras.HO.debug("[HOD-BUCKET] the scene is mirrored; pose mirrored to match"); }
            }
            double[] d = scl(mulv(B, sub(add(G0, mulv(R, sub(C, G0))), C)), s);
            double bx = Math.asin(Math.max(-1, Math.min(1, -Q[1][2])));
            double ay = Math.atan2(Q[0][2], Q[2][2]);
            double cz = Math.atan2(Q[1][0], Q[1][1]);
            return new float[]{(float) d[0], (float) d[1], (float) d[2], (float) Math.toDegrees(bx), (float) Math.toDegrees(ay), (float) Math.toDegrees(cz)};
        } catch (Throwable t) { com.handsonextras.HO.oops(t); poseWhy("error " + t); if (System.nanoTime() - poseAt < 1000) t.printStackTrace(); return null; }
    }

    private static long poseAt;
    private static boolean mirrorLogged;
    private static void poseWhy(String w) {
        if (System.nanoTime() - poseAt > 2_000_000_000L) { poseAt = System.nanoTime(); com.handsonextras.HO.debug("[HOD-BUCKET] preview pose not used: " + w); }
    }
    String frameWhy = "";

    /** The preview's axes in the scene: right, away from you (flat), up. Columns of the matrix. */
    private double[][] frame(Minecraft mc) {
        Camera cam = mc.f_91063_.m_109153_();
        Vector3f look = cam.m_253058_(), up = cam.m_253028_();
        double[] rw = {look.y * up.z - look.z * up.y, look.z * up.x - look.x * up.z, look.x * up.y - look.y * up.x};   // world right
        Vec3 o = st.toWorld(0, 0, 0), ex = st.toWorld(16, 0, 0), ey = st.toWorld(0, 16, 0), ez = st.toWorld(0, 0, 16);
        if (o == null || ex == null || ey == null || ez == null) { frameWhy = "toWorld gave nothing"; return null; }
        double[][] s2w = {
                {(ex.f_82479_ - o.f_82479_) / 16, (ey.f_82479_ - o.f_82479_) / 16, (ez.f_82479_ - o.f_82479_) / 16},
                {(ex.f_82480_ - o.f_82480_) / 16, (ey.f_82480_ - o.f_82480_) / 16, (ez.f_82480_ - o.f_82480_) / 16},
                {(ex.f_82481_ - o.f_82481_) / 16, (ey.f_82481_ - o.f_82481_) / 16, (ez.f_82481_ - o.f_82481_) / 16}};
        double[][] w2s = inv(s2w);
        if (w2s == null) { frameWhy = "scene->world can't be inverted"; return null; }
        double[] r = mulv(w2s, rw);
        r[1] = 0;                                                          // flat
        double rl = Math.sqrt(r[0] * r[0] + r[2] * r[2]);
        if (rl < 1e-6) { frameWhy = "camera right is vertical"; return null; }
        r[0] /= rl; r[2] /= rl;
        double[] u = {0, 1, 0};
        // away from you: where you look, flat (taken straight from the camera, so a mirrored scene stays right)
        double[] lw = {look.x, look.y, look.z};
        double[] f = mulv(w2s, lw);
        f[1] = 0;
        double fl = Math.sqrt(f[0] * f[0] + f[2] * f[2]);
        if (fl < 1e-6) { frameWhy = "looking straight down"; return null; }
        f[0] /= fl; f[2] /= fl;
        return new double[][]{{r[0], f[0], u[0]}, {r[1], f[1], u[1]}, {r[2], f[2], u[2]}};
    }

    // ---- small maths
    private static double[][] rz(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][]{{c, -s, 0}, {s, c, 0}, {0, 0, 1}}; }
    private static double[][] rx(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][]{{1, 0, 0}, {0, c, -s}, {0, s, c}}; }
    private static double[][] rax(double[] u, double a) {
        double c = Math.cos(a), s = Math.sin(a), x = u[0], y = u[1], z = u[2];
        return new double[][]{
                {c + x * x * (1 - c), x * y * (1 - c) - z * s, x * z * (1 - c) + y * s},
                {y * x * (1 - c) + z * s, c + y * y * (1 - c), y * z * (1 - c) - x * s},
                {z * x * (1 - c) - y * s, z * y * (1 - c) + x * s, c + z * z * (1 - c)}};
    }
    private static double[][] mul(double[][] a, double[][] b) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) r[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
        return r;
    }
    private static double[] mulv(double[][] a, double[] v) {
        return new double[]{a[0][0] * v[0] + a[0][1] * v[1] + a[0][2] * v[2], a[1][0] * v[0] + a[1][1] * v[1] + a[1][2] * v[2], a[2][0] * v[0] + a[2][1] * v[1] + a[2][2] * v[2]};
    }
    private static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
    private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double[] scl(double[] a, double k) { return new double[]{a[0] * k, a[1] * k, a[2] * k}; }
    private static double[][] inv(double[][] m) {
        double a = m[0][0], b = m[0][1], c = m[0][2], d = m[1][0], e = m[1][1], f = m[1][2], g = m[2][0], h = m[2][1], i = m[2][2];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        if (Math.abs(det) < 1e-12) return null;
        return new double[][]{
                {(e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det},
                {(f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det},
                {(d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det}};
    }
    /** A rotation matrix (orthonormal, det +1) as a quaternion. */
    private static Quaternionf quat(double[][] m) {
        double tr = m[0][0] + m[1][1] + m[2][2], x, y, z, w;
        if (tr > 0) { double s = Math.sqrt(tr + 1.0) * 2; w = 0.25 * s; x = (m[2][1] - m[1][2]) / s; y = (m[0][2] - m[2][0]) / s; z = (m[1][0] - m[0][1]) / s; }
        else if (m[0][0] > m[1][1] && m[0][0] > m[2][2]) { double s = Math.sqrt(1.0 + m[0][0] - m[1][1] - m[2][2]) * 2; w = (m[2][1] - m[1][2]) / s; x = 0.25 * s; y = (m[0][1] + m[1][0]) / s; z = (m[0][2] + m[2][0]) / s; }
        else if (m[1][1] > m[2][2]) { double s = Math.sqrt(1.0 + m[1][1] - m[0][0] - m[2][2]) * 2; w = (m[0][2] - m[2][0]) / s; x = (m[0][1] + m[1][0]) / s; y = 0.25 * s; z = (m[1][2] + m[2][1]) / s; }
        else { double s = Math.sqrt(1.0 + m[2][2] - m[0][0] - m[1][1]) * 2; w = (m[1][0] - m[0][1]) / s; x = (m[0][2] + m[2][0]) / s; y = (m[1][2] + m[2][1]) / s; z = 0.25 * s; }
        return new Quaternionf((float) x, (float) y, (float) z, (float) w);
    }
}
