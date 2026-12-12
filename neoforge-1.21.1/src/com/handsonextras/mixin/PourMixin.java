package com.handsonextras.mixin;

import com.handsonextras.client.HandCursor;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The pour motion: bottles and buckets held and tipped properly, their stream and colour. */
@Mixin(targets = "com.pockyl.handson_delight.client.KitchenMotions$Pour", remap = false)
public abstract class PourMixin {
    @Redirect(method = "<init>", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/handson_delight/client/KitchenLooks;liquidColor(Lnet/minecraft/world/item/ItemStack;)I"))
    private int hox$color(ItemStack s) { com.handsonextras.HO.live("PourMixin.hox$color"); return com.handsonextras.HO.foreign ? com.handsonextras.HO.liquidColor(s) : HandCursor.liquidColor(s); }

    @Redirect(method = {"<init>", "frame"}, remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/diegesis/api/client/NodeView;scaleTo(FF)V"))
    private void hox$scale(NodeView n, float s, float t) { com.handsonextras.HO.live("PourMixin.hox$scale"); if (com.handsonextras.HO.foreign) n.scaleTo(s, t); else HandCursor.bottleScale(n, s, t); }

    @Redirect(method = "frame", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/pockyl/diegesis/api/client/StationView;pourStream(Ljava/lang/String;Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;IFLjava/lang/String;)V"))
    private void hox$stream(StationView st, String id, Vector3fc from, Vector3fc to, int color, float width, String land) { com.handsonextras.HO.live("PourMixin.hox$stream");
        if (HandCursor.isCancelled(this)) return;                       // walked away: nothing more comes out
        if (com.handsonextras.HO.foreign || !com.handsonextras.HO.onScreen(st)) st.pourStream(id, from, to, color, width, land);
        else HandCursor.bottleStream(st, id, from, to, color, width, land);
    }

    @Redirect(method = "place", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false, target = "Lcom/pockyl/diegesis/api/client/NodeView;moveTo(FFFF)V"))
    private void hox$move(NodeView n, float x, float y, float z, float t) { com.handsonextras.HO.live("PourMixin.hox$move"); if (com.handsonextras.HO.foreign) n.moveTo(x, y, z, t); else HandCursor.bottleMove(n, x, y, z, t); }

    @Redirect(method = "place", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false, target = "Lcom/pockyl/diegesis/api/client/NodeView;rotateTo(FFFF)V"))
    private void hox$rot(NodeView n, float x, float y, float z, float t) { com.handsonextras.HO.live("PourMixin.hox$rot"); if (com.handsonextras.HO.foreign) n.rotateTo(x, y, z, t); else HandCursor.bottleRot(n, x, y, z, t); }
}
