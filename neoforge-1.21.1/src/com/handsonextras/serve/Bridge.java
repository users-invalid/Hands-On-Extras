package com.handsonextras.serve;

import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.sounds.SoundEvent;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.Optional;

/** The two bits of Hands-On Delight the bowl scoop uses that aren't public: the pot's "plop" sound and where the
 *  mouse points into the pot. */
public final class Bridge {
    private Bridge() { }

    public static final SoundEvent PLOP = plop();
    private static Method mPoint;

    private static SoundEvent plop() {
        try {
            java.lang.reflect.Field f = Class.forName("com.pockyl.handson_delight.client.PotSounds").getDeclaredField("PLOP");
            f.setAccessible(true);
            return (SoundEvent) f.get(null);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    @SuppressWarnings("unchecked")
    public static Optional<Vector3f> point(StationView st, float y, int a, int b) {
        try {
            if (mPoint == null) {
                mPoint = Class.forName("com.pockyl.handson_delight.client.FromPlayer").getDeclaredMethod("point", StationView.class, float.class, int.class, int.class);
                mPoint.setAccessible(true);
            }
            return (Optional<Vector3f>) mPoint.invoke(null, st, y, a, b);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return Optional.empty(); }
    }
}
