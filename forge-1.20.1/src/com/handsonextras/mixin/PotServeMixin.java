package com.handsonextras.mixin;

import com.handsonextras.serve.BowlServe;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.event.SceneEvent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands On Extras' bowl scoop at the pots: take a bowl, dip it into the soup, carry it out full (in 3D, soup and
 * chunks and all). If the installed Hands-On Delight ever has a bowl scoop of its own, ours stays out of the way.
 */
@Mixin(targets = "com.pockyl.handson_delight.client.PotBehavior", remap = false)
public abstract class PotServeMixin {
    @Shadow(remap = false) @Final private float brothFloor;
    @Shadow(remap = false) @Final private float brothDepth;
    @Shadow(remap = false) private float level;
    @Shadow(remap = false) private int brothColor;
    @Shadow(remap = false) private boolean stroking;
    @Shadow(remap = false) private boolean heldByClick;
    @Shadow(remap = false) private ItemStack offered;
    @Shadow(remap = false) private com.pockyl.handson_delight.client.KitchenMotions.Dip dip;
    @Shadow(remap = false) private boolean bowlOverSoup(StationView st) { return false; }

    @Unique private BowlServe hox$serve;

    @Unique private BowlServe hox$serve() { com.handsonextras.HO.live("PotServeMixin.hox$serve");
        if (com.handsonextras.HO.handsOnHasOwnScoop()) return null;
        if (hox$serve == null) hox$serve = new BowlServe();
        return hox$serve;
    }

    @Inject(method = "onSceneReady", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lcom/pockyl/handson_delight/client/PotBehavior;refresh(Lcom/pockyl/diegesis/api/client/StationView;Z)V"))
    private void hox$ready(StationView st, CallbackInfo ci) { com.handsonextras.HO.live("PotServeMixin.hox$ready");
        BowlServe s = hox$serve(); if (s != null) s.ready(st);
    }

    @Inject(method = "onClose", at = @At(value = "HEAD", remap = false), remap = false, require = 0)
    private void hox$close(StationView st, CallbackInfo ci) { com.handsonextras.HO.live("PotServeMixin.hox$close");
        BowlServe s = hox$serve(); if (s != null) s.close(st);
    }

    @Inject(method = "onEvent", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false, require = 0)
    private void hox$event(StationView st, SceneEvent e, CallbackInfo ci) { com.handsonextras.HO.live("PotServeMixin.hox$event");
        BowlServe s = hox$serve();
        if (s != null && e instanceof SceneEvent.Stroke k && "bowl".equals(k.node())) { s.stroke(st, k); ci.cancel(); }
    }

    @Inject(method = "offerBowl", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false, require = 0)
    private void hox$offer(StationView st, CallbackInfo ci) { com.handsonextras.HO.live("PotServeMixin.hox$offer");
        BowlServe s = hox$serve();
        if (!hox$bowlMeal(st)) return;                                   // (served in a bottle, or in nothing: Hands-On's own way, no bowl of ours)
        if (s != null && s.takesOver()) { this.offered = ItemStack.f_41583_; BowlServe.hideOffer(st); ci.cancel(); }
    }

    @Inject(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER, remap = false,
                    target = "Lcom/pockyl/handson_delight/client/PotBehavior;offerBowl(Lcom/pockyl/diegesis/api/client/StationView;)V"))
    private void hox$frame(StationView st, float dt, CallbackInfo ci) { com.handsonextras.HO.live("PotServeMixin.hox$frame");
        BowlServe s = hox$serve();
        if (s != null && com.handsonextras.HO.isDebug()) com.handsonextras.client.BowlLook.why(st, s, com.handsonextras.HO.onScreen(st), stroking, dip != null);
        if (s != null && !hox$bowlMeal(st)) { if (hox$wasBowl) { hox$wasBowl = false; try { s.close(st); } catch (Throwable ignored) { } } return; }   // (no bowl for this meal: ours put away)
        hox$wasBowl = true;
        if (s != null && com.handsonextras.HO.onScreen(st)) s.frame(st, dt, BowlServe.scene(brothFloor, brothDepth, level, brothColor, stroking, heldByClick, dip));
    }

    @Redirect(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lcom/pockyl/handson_delight/client/PotBehavior;bowlOverSoup(Lcom/pockyl/diegesis/api/client/StationView;)Z"))
    private boolean hox$over(com.pockyl.handson_delight.client.PotBehavior self, StationView st) { com.handsonextras.HO.live("PotServeMixin.hox$over");
        BowlServe s = hox$serve();
        return this.bowlOverSoup(st) || (s != null && hox$bowlMeal(st) && com.handsonextras.HO.onScreen(st) && s.overSoup());
    }

    /** No splash in the pot from the scoop while our bowl is doing it. */
    @ModifyConstant(method = "onEffect", remap = false, require = 0, constant = @Constant(floatValue = 1.0F, ordinal = 0))
    private float hox$splash(float was) { com.handsonextras.HO.live("PotServeMixin.hox$splash");
        BowlServe s = hox$serve();
        return s != null && s.busy() ? 1.0e9F : was;
    }

    /** No "take back" offer while our bowl is busy. */
    @ModifyConstant(method = "offerTakeBack", remap = false, require = 0, constant = @Constant(floatValue = 0.35F, ordinal = 0))
    private float hox$takeBack(float was) { com.handsonextras.HO.live("PotServeMixin.hox$takeBack");
        BowlServe s = hox$serve();
        return s != null && s.busy() ? 1.0e9F : was;
    }

    @Unique private boolean hox$wasBowl = true;
    @Unique private long hox$askedAt; @Unique private boolean hox$bowl = true;
    /** Is the meal in this pot served in a bowl? (a juice or jelly in a bottle, or a meal with no container: no) */
    @Unique private boolean hox$bowlMeal(StationView st) {
        long now = System.nanoTime();
        if (now - hox$askedAt < 250_000_000L) return hox$bowl;
        hox$askedAt = now;
        try {
            Object level = st.level(), pos = st.pos(), be = null;
            for (java.lang.reflect.Method m : level.getClass().getMethods())
                if ((m.getName().equals("getBlockEntity") || m.getName().equals("m_7702_")) && m.getParameterCount() == 1) { be = m.invoke(level, pos); break; }
            if (be == null) return hox$bowl = true;
            java.lang.reflect.Method meal = null, valid = null;
            for (java.lang.reflect.Method m : be.getClass().getMethods()) {
                if (m.getName().equals("handson$meal") && m.getParameterCount() == 0) meal = m;
                if (m.getName().equals("handson$isContainerValid") && m.getParameterCount() == 1) valid = m;
            }
            if (valid == null) return hox$bowl = true;
            if (meal != null) { Object ml = meal.invoke(be); if (ml instanceof ItemStack ms && hox$empty(ms)) return hox$bowl = true; }   // (nothing cooked yet: as before)
            Class<?> items = Class.forName("net.minecraft.world.item.Items");
            Object bowlItem = null;
            for (String n : new String[]{"BOWL", "f_42399_"}) try { bowlItem = items.getField(n).get(null); break; } catch (NoSuchFieldException ignored) { }
            if (bowlItem == null) return hox$bowl = true;
            ItemStack bowl = null;
            for (java.lang.reflect.Constructor<?> c : ItemStack.class.getConstructors())
                if (c.getParameterCount() == 1 && c.getParameterTypes()[0].getSimpleName().equals("ItemLike")) { bowl = (ItemStack) c.newInstance(bowlItem); break; }
            return hox$bowl = bowl == null || (Boolean) valid.invoke(be, bowl);
        } catch (Throwable t) { return hox$bowl = true; }
    }
    @Unique private static boolean hox$empty(ItemStack s) {
        for (String n : new String[]{"isEmpty", "m_41619_"}) try { return (Boolean) ItemStack.class.getMethod(n).invoke(s); } catch (Throwable ignored) { }
        return false;
    }
}
