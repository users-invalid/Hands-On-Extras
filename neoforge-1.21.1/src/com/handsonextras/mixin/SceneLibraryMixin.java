package com.handsonextras.mixin;

import com.google.gson.JsonElement;
import com.handsonextras.ScenePatches;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Diegesis reading a station's scene (its layout): our additions (the 3D bag, the bottle and bucket parts, ...)
 * are laid onto whatever scene the installed Hands-On Delight has, so they fit any version of it.
 */
@Mixin(targets = "com.pockyl.diegesis.impl.client.scene.SceneLibrary", remap = false)
public abstract class SceneLibraryMixin {
    @ModifyVariable(method = "lambda$prepare$5", at = @At(value = "STORE", remap = false), index = 5, remap = false, require = 0)
    private static ResourceLocation hox$sceneId(ResourceLocation id) { com.handsonextras.HO.live("SceneLibraryMixin.hox$sceneId"); ScenePatches.reading(id); return id; }

    @Redirect(method = "lambda$prepare$5", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false, target = "Lcom/google/gson/JsonParser;parseReader(Ljava/io/Reader;)Lcom/google/gson/JsonElement;"))
    private static JsonElement hox$scene(java.io.Reader r) { com.handsonextras.HO.live("SceneLibraryMixin.hox$scene"); return ScenePatches.patch(com.google.gson.JsonParser.parseReader(r)); }
}
