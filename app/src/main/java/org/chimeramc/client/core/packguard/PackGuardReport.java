package org.chimeramc.client.core.packguard;

import org.json.JSONArray;
import org.json.JSONException;
import org.chimeramc.client.util.AppLog;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One PackGuard inspection result, as returned by the Rust core or the Java fallback. */
public final class PackGuardReport {
    /** Which implementation produced the report: the Rust core, or the Java inspector. */
    public static final String ENGINE_NATIVE = "native";
    public static final String ENGINE_JAVA = "java";

    public static final String VERDICT_KEEP = "keep";
    public static final String VERDICT_REDUCE = "reduce";
    public static final String VERDICT_BLOCK = "block";

    public final String path;
    public final String kind;
    public final String verdict;
    public final List<String> reasons;
    public final int entries;
    public final long compressedBytes;
    public final long expandedBytes;
    public final int textureCount;
    public final long textureBytes;
    public final long largestTextureBytes;
    public final int largestTextureEdge;
    public final long maxExpandedBytes;
    public final long maxTextureBytes;
    public final long perPackTextureBytes;
    public final String engine;

    public PackGuardReport(String path, String kind, String verdict, List<String> reasons,
            int entries, long compressedBytes, long expandedBytes, int textureCount,
            long textureBytes, long largestTextureBytes, int largestTextureEdge,
            long maxExpandedBytes, long maxTextureBytes, long perPackTextureBytes, String engine) {
        this.path = path == null ? "" : path;
        this.kind = kind == null ? "directory" : kind;
        this.verdict = verdict == null ? VERDICT_KEEP : verdict;
        this.reasons = reasons == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(reasons));
        this.entries = entries;
        this.compressedBytes = compressedBytes;
        this.expandedBytes = expandedBytes;
        this.textureCount = textureCount;
        this.textureBytes = textureBytes;
        this.largestTextureBytes = largestTextureBytes;
        this.largestTextureEdge = largestTextureEdge;
        this.maxExpandedBytes = maxExpandedBytes;
        this.maxTextureBytes = maxTextureBytes;
        this.perPackTextureBytes = perPackTextureBytes;
        this.engine = engine == null || engine.isEmpty() ? ENGINE_NATIVE : engine;
    }

    /**
     * Which engine a batch of reports came from, named for a human. One definition so the summary
     * line and the Diagnostics line cannot disagree about whether the native core answered.
     */
    public static String engineName(int checked, int nativeChecked) {
        if (checked <= 0) return "none";
        if (nativeChecked >= checked) return ENGINE_NATIVE;
        if (nativeChecked <= 0) return ENGINE_JAVA;
        return "mixed";
    }

    public boolean isBlocked() {
        return VERDICT_BLOCK.equals(verdict);
    }

    public boolean isReduced() {
        return VERDICT_REDUCE.equals(verdict);
    }

    /** Parses the JSON the native core emits. Returns null when the object is not a report. */
    public static PackGuardReport fromJson(JSONObject json) {
        if (json == null || json.has("error")) return null;
        JSONObject limits = json.optJSONObject("limits");
        List<String> reasons = new ArrayList<>();
        JSONArray array = json.optJSONArray("reasons");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String reason = array.optString(i, "");
                if (!reason.isEmpty()) reasons.add(reason);
            }
        }
        return new PackGuardReport(
                json.optString("path", ""),
                json.optString("kind", "directory"),
                json.optString("verdict", VERDICT_KEEP),
                reasons,
                json.optInt("entries", 0),
                json.optLong("compressed_bytes", 0),
                json.optLong("expanded_bytes", 0),
                json.optInt("texture_count", 0),
                json.optLong("texture_bytes", 0),
                json.optLong("largest_texture_bytes", 0),
                json.optInt("largest_texture_edge", 0),
                limits == null ? 0 : limits.optLong("max_expanded_bytes", 0),
                limits == null ? 0 : limits.optLong("max_texture_bytes", 0),
                limits == null ? 0 : limits.optLong("per_pack_texture_bytes", 0),
                json.optString("engine", ENGINE_NATIVE));
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("path", path);
            json.put("kind", kind);
            json.put("verdict", verdict);
            json.put("engine", engine);
            json.put("entries", entries);
            json.put("compressed_bytes", compressedBytes);
            json.put("expanded_bytes", expandedBytes);
            json.put("texture_count", textureCount);
            json.put("texture_bytes", textureBytes);
            json.put("largest_texture_bytes", largestTextureBytes);
            json.put("largest_texture_edge", largestTextureEdge);
            JSONArray array = new JSONArray();
            for (String reason : reasons) array.put(reason);
            json.put("reasons", array);
            JSONObject limits = new JSONObject();
            limits.put("max_expanded_bytes", maxExpandedBytes);
            limits.put("max_texture_bytes", maxTextureBytes);
            limits.put("per_pack_texture_bytes", perPackTextureBytes);
            json.put("limits", limits);
        } catch (JSONException error) {
            // All fields are strings, numbers and arrays; an empty object is still valid JSON.
            AppLog.warnOnce("PackGuard", "report-json", "Could not build the PackGuard report", error);
        }
        return json;
    }
}
