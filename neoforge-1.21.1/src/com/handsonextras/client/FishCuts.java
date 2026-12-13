package com.handsonextras.client;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/**
 * Hand-set cutting spots for fish the picture-reading gets wrong, read from config/handsonextras_fish_cuts.json (re-read
 * whenever it changes, no restart). Each entry is an item id with pixel spots on its item picture, (0,0) = top left:
 *   "head": the tip of its head (required), "tail": the end of its tail (required),
 *   "cut": where the head comes off (optional: just behind the eye), "belly": any pixel on its belly side (optional).
 */
public final class FishCuts {
    private FishCuts() {}
    static final File FILE = new File("config", "handsonextras_fish_cuts.json");
    private static long stamp = -1;
    private static Map<String, int[][]> map = new HashMap<>();   // id -> {head, tail, cut|null, belly|null}

    private static final String EXAMPLE = "{\n"
            + "  \"_how\": \"Hand-set cutting spots for fish. Pixels on the item picture, [x, y] with [0, 0] at the top left. head and tail are required, cut (where the head comes off) and belly (any pixel on the belly side) are optional. Saved changes apply the next time a fish is put on the board.\",\n"
            + "  \"_example\": { \"head\": [13, 3], \"tail\": [2, 13], \"cut\": [10, 5], \"belly\": [9, 10] }\n"
            + "}\n";

    /** The hand-set spots for this item id, or null. */
    static int[][] of(String id) {
        try {
            if (!FILE.exists()) {
                try { FILE.getParentFile().mkdirs(); Files.writeString(FILE.toPath(), EXAMPLE, StandardCharsets.UTF_8); } catch (Throwable ignored) { }
            }
            long m = FILE.exists() ? FILE.lastModified() : 0;
            if (m != stamp) { stamp = m; map = load(); }
            return map.get(id);
        } catch (Throwable t) { com.handsonextras.HO.oops(t); return null; }
    }

    private static Map<String, int[][]> load() {
        Map<String, int[][]> out = new HashMap<>();
        try {
            if (!FILE.exists()) return out;
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(FILE.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
                if (e.getKey().startsWith("_") || !e.getValue().isJsonObject()) continue;
                com.google.gson.JsonObject f = e.getValue().getAsJsonObject();
                int[] head = pt(f, "head"), tail = pt(f, "tail");
                if (head == null || tail == null) { com.handsonextras.HO.warn("[HOD-SLICE] fish cuts: " + e.getKey() + " needs head and tail"); continue; }
                out.put(e.getKey(), new int[][]{head, tail, pt(f, "cut"), pt(f, "belly")});
            }
            com.handsonextras.HO.debug("[HOD-SLICE] fish cuts: " + out.size() + " hand-set fish");
        } catch (Throwable t) { com.handsonextras.HO.warn("[HOD-SLICE] fish cuts file unreadable: " + t); }
        return out;
    }
    private static int[] pt(com.google.gson.JsonObject f, String k) {
        if (!f.has(k) || !f.get(k).isJsonArray() || f.getAsJsonArray(k).size() < 2) return null;
        return new int[]{f.getAsJsonArray(k).get(0).getAsInt(), f.getAsJsonArray(k).get(1).getAsInt()};
    }
}
