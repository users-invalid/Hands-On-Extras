package com.handsonextras.compat;

/**
 * JEI: keeps its item list out from under the food bag (and its open sack) at a station, so the bag is on top and can be
 * clicked and dragged. Loaded by JEI only when JEI is installed.
 */
@mezz.jei.api.JeiPlugin
public final class JeiBag implements mezz.jei.api.IModPlugin {
    @Override public net.minecraft.resources.ResourceLocation getPluginUid() { return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("handsonextras", "bag"); }
    @Override public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration r) {
        r.addGlobalGuiHandler(new mezz.jei.api.gui.handlers.IGlobalGuiHandler() {
            @Override public java.util.Collection<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas() {
                java.util.List<net.minecraft.client.renderer.Rect2i> out = new java.util.ArrayList<>();
                try { for (int[] a : com.handsonextras.client.HandCursor.bagAreas()) out.add(new net.minecraft.client.renderer.Rect2i(a[0], a[1], a[2], a[3])); }
                catch (Throwable t) { com.handsonextras.HO.oops(t); }
                return out;
            }
        });
    }
}
