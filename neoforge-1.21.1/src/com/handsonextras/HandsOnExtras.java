package com.handsonextras;

import net.neoforged.fml.common.Mod;

/**
 * Hands On Extras: an add-on for Hands-On Delight. Everything it changes in Hands-On Delight is done with mixins
 * (see com.handsonextras.mixin and handsonextras.mixins.json); its own content (the chopping blocks, the bag, the
 * board's secrets, knife tricks, ...) lives here.
 */
@Mod(HandsOnExtras.ID)
public final class HandsOnExtras {
    /** Which build this is (set by the build script): shows in the log, so you can tell builds apart. */
    public static final String BUILD = "2026-12-12_1638";

    public static final String ID = "handsonextras";

    private static net.neoforged.bus.api.IEventBus modBus;
    /** (NeoForge) our mod's own event bus: registering things, models, keys, network payloads. */
    public static net.neoforged.bus.api.IEventBus modBus() { return modBus; }

    public HandsOnExtras(net.neoforged.bus.api.IEventBus bus) {
        modBus = bus;
        com.handsonextras.forge.PackReach.boot();
        KnifeWear.register();
        Spears.register();                                       // spearfishing: a fish on the point, R takes it off                                    // knives go dull; grindstone / flint sharpen them
                // chopping blocks, their station, our network channel
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
        { com.handsonextras.client.HandCursor.init(); com.handsonextras.client.Keys.register(); com.handsonextras.client.Settings.register(); com.handsonextras.client.AxeTip.register(); }           // the hand, the bag, the board and pot extras
        System.out.println("[HandsOnExtras] loaded, build " + BUILD);
    }
}
