package com.handsonextras.client;

import net.minecraft.resources.ResourceLocation;

/** Which pour stream is the bucket's (see PourStreamLookMixin), and the smooth texture it's drawn with. */
public final class StreamLook {
    public static final ResourceLocation SPRITE = com.handsonextras.HO.rl("handson_delight", "block/syrup_stream");
    static volatile String pailId;
    private static java.lang.reflect.Field keyField;
    private static boolean keyFailed, saidDrawn, saidOther;
    private StreamLook() { }

    private static String keyOf(Object stream) {
        if (keyFailed || stream == null) return null;
        try {
            if (keyField == null) { keyField = stream.getClass().getDeclaredField("key"); keyField.setAccessible(true); }
            Object k = keyField.get(stream);
            return k instanceof String s ? s : null;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            keyFailed = true;
            com.handsonextras.HO.warn("[HOD-STREAM] can't tell streams apart: " + t);
            return null;
        }
    }
    // (HandCursor, each frame with a bucket) whether you're really pouring right now: tipped over a bottle or a pot,
    // not tipped back, not moving on to the next bottle. When not, the stream stops at once instead of a second later.
    private static volatile boolean pouring = true;
    private static volatile long pouringAt;
    public static void pouring(boolean on) { pouring = on; pouringAt = System.nanoTime(); }
    /** How long a break the bucket's stream holds through before it ends. */
    public static float stale(float normal) {
        boolean fresh = System.nanoTime() - pouringAt < 300_000_000L;
        return fresh && !pouring ? 0.02F : 0.45F;
    }
    public static boolean ours(Object stream) {
        String id = pailId;
        return id != null && id.equals(keyOf(stream));
    }
    /** (log once) the bucket's stream really is being drawn with our texture. */
    public static void drawn() {
        if (!saidDrawn) { saidDrawn = true; com.handsonextras.HO.debug("[HOD-STREAM] bucket stream drawn with the smooth texture (" + pailId + ")"); }
    }
    /** (log once) a stream that isn't the bucket's: which key it has and which one we're looking for. */
    public static void other(Object stream) {
        if (!saidOther && pailId != null) { saidOther = true; com.handsonextras.HO.debug("[HOD-STREAM] a stream that isn't the bucket's: key=" + keyOf(stream) + " bucket=" + pailId); }
    }
}
