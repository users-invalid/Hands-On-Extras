package com.handsonextras.mixin;

import com.handsonextras.station.BoardHold;
import com.pockyl.diegesis.api.station.StationContext;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The cutting board, server side: nothing is assembled while a pour is still going; the board is kept on close. */
@Mixin(targets = "com.pockyl.handson_delight.station.BoardLogic", remap = false)
public abstract class BoardLogicMixin {
    @Redirect(method = "onClose", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/station/BoardLogic;publish(Lcom/pockyl/diegesis/api/station/StationContext;)V"))
    private void hox$closed(com.pockyl.handson_delight.station.BoardLogic self, StationContext ctx) { com.handsonextras.HO.live("BoardLogicMixin.hox$closed"); BoardHold.closed(self, ctx); }

    /** The knife sharpened on the flint at the board (KnifeTricks): its edge back (KnifeWear). */
    @org.spongepowered.asm.mixin.injection.Inject(method = "onCustomAction", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false, require = 0)
    private void hox$sharpen(StationContext ctx, Player p, String action, net.minecraft.nbt.CompoundTag tag, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (action != null && !action.startsWith("hox_") && BoardHold.pourPending(this, ctx, p)) { ci.cancel(); return; }   // (a sauce still being poured: the board takes no clicks at all until it's poured and put away)
        if ("hox_3d".equals(action)) { BoardHold.mode(this, ctx, p, tag == null || tag.getBoolean("on"), tag == null || !tag.getBoolean("nobuckets"), tag == null || !tag.getBoolean("nobread")); ci.cancel(); return; }
        if ("hox_pouring".equals(action)) { BoardHold.pouringNow(this); ci.cancel(); return; }
        if ("assemble".equals(action) && BoardHold.slamGate(this, ctx, p)) { ci.cancel(); return; }   // (Hands-On's own "assemble" after its pour: a whole sandwich still waits for your click)
        if ("hox_slam".equals(action)) { BoardHold.slam(this, ctx, p); ci.cancel(); return; }
        if ("hox_poured".equals(action)) { BoardHold.pourDone(this, ctx); ci.cancel(); return; }   // (a sauce poured: the dish is made now only if it was waiting for it)
        if (!"hox_sharpen".equals(action)) return;
        com.handsonextras.HO.live("BoardLogicMixin.hox$sharpen");
        com.handsonextras.KnifeWear.sharpenCarried(p);
        ci.cancel();
    }

    /** A cut on the board: the knife you're holding wears a little (KnifeWear). */
    @org.spongepowered.asm.mixin.injection.Inject(method = "chop", at = @At(value = "HEAD", remap = false), remap = false, require = 0)
    private void hox$chopWear(StationContext ctx, Player p, int mark, float at, float b, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.handsonextras.HO.live("BoardLogicMixin.hox$chopWear");
        com.handsonextras.KnifeWear.chopped(p);
        com.handsonextras.station.OneOnBoard.chopped(this, p);
    }

    @Redirect(method = "finishIfWanted", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/station/BoardLogic;assemble(Lcom/pockyl/diegesis/api/station/StationContext;Lnet/minecraft/world/entity/player/Player;)V"))
    private void hox$assemble(com.pockyl.handson_delight.station.BoardLogic self, StationContext ctx, Player p) { com.handsonextras.HO.live("BoardLogicMixin.hox$assemble"); BoardHold.assembleUnlessPouring(self, ctx, p); }

    /** A dish made (the board emptied): its sauces' pours are done with. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "assemble", at = @At(value = "TAIL", remap = false), remap = false, require = 0)
    private void hox$made(StationContext ctx, Player p, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { BoardHold.madeMaybe(this, ctx); }

    /** Loaves and whole fish go on the board one at a time (OneOnBoard). */
    @Redirect(method = "place", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/item/ItemStack;getMaxStackSize()I"))
    private int hox$oneLoaf(net.minecraft.world.item.ItemStack s) { return com.handsonextras.station.OneOnBoard.maxOnBoard(s, s.getMaxStackSize()); }
}
