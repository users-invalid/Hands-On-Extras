package com.handsonextras.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Diegesis only draws an outline asked for in code (NodeView.setOutlined) when the scene has hover outlines on, and
 * Hands-On has them on at the pan alone. The bag asks for its outline while your hand is over it, at every station:
 * this lets that one through (and nothing else: the scene's own hover outlines stay as Hands-On set them).
 */
@Mixin(targets = "com.pockyl.diegesis.impl.client.render.SceneRenderer", remap = false)
public abstract class SceneOutlineMixin {
    @Redirect(method = "renderStation", remap = false, require = 0,
            at = @At(value = "INVOKE", ordinal = 2, remap = false,
                    target = "Lcom/pockyl/diegesis/api/scene/InterfaceOptions;hoverOutline()Z"))
    private static boolean hox$codeOutline(com.pockyl.diegesis.api.scene.InterfaceOptions ui) {
        return ui.hoverOutline() || com.handsonextras.client.HandCursor.bagOutlineWanted();
    }
}
