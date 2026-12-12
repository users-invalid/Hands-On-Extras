package com.handsonextras;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Our changes to Hands-On Delight's station scenes, as patches (assets/handsonextras/scene_patches/<scene>.json):
 * "nodes" are added, or replace the node with the same id; "merge" objects have their keys set (e.g. "interface");
 * "set" values replace. Nodes of the bowl you scoop soup into (bowl_bit_*, bowl_wake_*) are only added where the
 * scene has that bowl (newer Hands-On versions).
 */
public final class ScenePatches {
    private ScenePatches() { }

    private static ResourceLocation current;
    private static final Map<String, JsonObject> cache = new HashMap<>();
    private static final Set<String> missing = new HashSet<>();

    public static void reading(ResourceLocation id) { current = id; }

    public static JsonElement patch(JsonElement json) {
        ResourceLocation id = current;
        current = null;
        try {
            if (id != null && "handsonextras".equals(id.getNamespace()) && json != null && json.isJsonObject()) {   // our own stations (the chopping block): the item strip only with the bag off
                if (!Config.useBag()) return json;
                JsonObject own = json.getAsJsonObject().deepCopy();
                own.remove("inventory_drawer");
                return own;
            }
            boolean vanilla = id != null && "handson_vanilla".equals(id.getNamespace());          // Hands On Vanilla's stations: the bag too
            boolean other = id != null && !vanilla && !"handson_delight".equals(id.getNamespace()) && id.getNamespace().startsWith("handson_") && !id.getNamespace().contains("fishing");   // (Hands On Fishing: left alone)   // (every other Hands-On mod: Let's Do, Furniture...)
            if (id == null || !(vanilla || other || "handson_delight".equals(id.getNamespace())) || json == null || !json.isJsonObject()) return json;
            JsonObject p = load(vanilla ? "vanilla_" + id.getPath() : other ? id.getNamespace().substring(8) + "_" + id.getPath() : id.getPath());
            if (p == null) p = defaultBag(json.getAsJsonObject());   // (no patch of ours (Extra Delight's oven, Let's Do, Furniture...): the bag anyway)
            JsonObject scene = json.getAsJsonObject().deepCopy();
            // Hands On Extras has no item strip along the bottom of a station: your food goes in the bag.
            if (Config.useBag()) scene.remove("inventory_drawer");   // (bag off in the config: Hands-On's own strip stays)
            if (p == null) { HO.live("scene " + id + " (strip removed, no patch)"); noteGrabs(id, scene); return scene; }
            JsonArray nodes = scene.has("nodes") ? scene.getAsJsonArray("nodes") : new JsonArray();
            boolean hasBowl = false;
            for (JsonElement n : nodes) if (n.isJsonObject() && "bowl".equals(str(n.getAsJsonObject(), "id"))) hasBowl = true;
            if (p.has("nodes")) for (JsonElement n : p.getAsJsonArray("nodes"))
                if (n.isJsonObject() && "bowl".equals(str(n.getAsJsonObject(), "id"))) hasBowl = true;
            if (p.has("nodes")) for (JsonElement add : p.getAsJsonArray("nodes")) {
                if (!add.isJsonObject()) continue;
                String nid = str(add.getAsJsonObject(), "id");
                if (nid == null) continue;
                if (!hasBowl && (nid.startsWith("bowl_bit_") || nid.startsWith("bowl_wake_"))) continue;
                int at = -1;
                for (int i = 0; i < nodes.size(); i++)
                    if (nodes.get(i).isJsonObject() && nid.equals(str(nodes.get(i).getAsJsonObject(), "id"))) { at = i; break; }
                if (at >= 0 && add.getAsJsonObject().has("$add_children")) {
                    // keep Hands-On's own node (whatever its version has in it) and only add ours to its children
                    JsonObject have = nodes.get(at).getAsJsonObject();
                    JsonArray kids = have.has("children") ? have.getAsJsonArray("children") : new JsonArray();
                    Set<String> ids = new HashSet<>();
                    for (JsonElement k : kids) if (k.isJsonObject() && str(k.getAsJsonObject(), "id") != null) ids.add(str(k.getAsJsonObject(), "id"));
                    if (add.getAsJsonObject().has("children")) for (JsonElement k : add.getAsJsonObject().getAsJsonArray("children")) {
                        String kid = k.isJsonObject() ? str(k.getAsJsonObject(), "id") : null;
                        if (kid != null && !ids.contains(kid)) kids.add(k.deepCopy());
                    }
                    have.add("children", kids);
                }
                else if (at >= 0) nodes.set(at, add.deepCopy()); else nodes.add(add.deepCopy());
            }
            scene.add("nodes", nodes);
            if (p.has("merge")) for (Map.Entry<String, JsonElement> m : p.getAsJsonObject("merge").entrySet()) {
                JsonObject into = scene.has(m.getKey()) && scene.get(m.getKey()).isJsonObject() ? scene.getAsJsonObject(m.getKey()) : new JsonObject();
                for (Map.Entry<String, JsonElement> kv : m.getValue().getAsJsonObject().entrySet()) into.add(kv.getKey(), kv.getValue().deepCopy());
                scene.add(m.getKey(), into);
            }
            if (p.has("set")) for (Map.Entry<String, JsonElement> s : p.getAsJsonObject("set").entrySet()) scene.add(s.getKey(), s.getValue().deepCopy());
            HO.live("scene " + id + " patched (" + nodes.size() + " nodes, bowl=" + hasBowl + ")");
            noteGrabs(id, scene);
            return scene;
        } catch (Throwable t) { com.handsonextras.HO.oops(t);
            HO.warn("scene patch for " + id + " failed: " + t);
            return json;
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static synchronized JsonObject load(String name) {
        if (cache.containsKey(name)) return cache.get(name);
        if (missing.contains(name)) return null;
        JsonObject o = null;
        try {
            Path p = net.neoforged.fml.ModList.get().getModFileById(HandsOnExtras.ID).getFile()
                    .findResource(new String[]{"assets", "handsonextras", "scene_patches", name + ".json"});
            if (p != null && Files.exists(p)) try (Reader r = Files.newBufferedReader(p)) { o = JsonParser.parseReader(r).getAsJsonObject(); }
        } catch (Throwable t) { com.handsonextras.HO.oops(t); HO.warn("couldn't read scene patch " + name + ": " + t); }
        if (o == null) missing.add(name); else cache.put(name, o);
        return o;
    }

    /** A bag for a Hands-On station we have no patch for: left of the middle, at the height the camera looks at. */
    private static JsonObject defaultBag(JsonObject scene) {
        try {
            // (a scene that already has its own bag (our chopping block's) keeps it as it is: this used to swap it for
            // the default one, turned another way, on 1.20.1 only, where that scene sits under handson_delight)
            if (scene.has("nodes")) for (com.google.gson.JsonElement n : scene.getAsJsonArray("nodes"))
                if (n.isJsonObject() && "bag".equals(str(n.getAsJsonObject(), "id"))) return null;
            float y = 8.0F;
            if (scene.has("camera") && scene.getAsJsonObject("camera").has("target")) y = scene.getAsJsonObject("camera").getAsJsonArray("target").get(1).getAsFloat();
            JsonObject bag = JsonParser.parseString("{\"id\":\"bag\",\"pos\":[16," + y + ",4],\"rotation\":[-20,160,0],\"scale\":0.45,\"hidden\":true,"
                + "\"visual\":{\"model\":\"handson_delight:diegesis/bag/closed\"},\"collider\":{\"from\":[-6,0,-6],\"to\":[6,12,6]}}").getAsJsonObject();
            JsonObject p = new JsonObject();
            JsonArray nodes = new JsonArray();
            nodes.add(bag);
            p.add("nodes", nodes);
            return p;
        } catch (Throwable t) { return null; }
    }

    /** Every scene's nodes you take hold of (a ladle, a crank, a whisk, a handle...): scene id (and its path) -> node ids. */
    public static final Map<String, Set<String>> GRABS = new java.util.concurrent.ConcurrentHashMap<>();
    private static void noteGrabs(ResourceLocation id, JsonObject scene) {
        try {
            Set<String> ids = new HashSet<>();
            if (scene.has("nodes")) grabs(scene.getAsJsonArray("nodes"), ids);
            GRABS.put(String.valueOf(id), ids);
        } catch (Throwable t) { HO.oops(t); }
    }
    private static void grabs(JsonArray nodes, Set<String> out) {
        for (JsonElement n : nodes) {
            if (!n.isJsonObject()) continue;
            JsonObject o = n.getAsJsonObject();
            String nid = str(o, "id");
            if (nid != null && (o.has("grabbable") || o.has("control"))) out.add(nid);
            if (o.has("children")) grabs(o.getAsJsonArray("children"), out);
        }
    }
}
