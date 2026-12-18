package org.chimeramc.client.core.packguard;

import android.content.Context;

import org.chimeramc.client.util.AppLog;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Applies PackGuard to a game-data root.
 *
 * <p>The enforcer only edits the two files the game uses to decide which packs are active:
 * {@code minecraftpe/global_resource_packs.json} and each world's
 * {@code world_resource_packs.json}. It never deletes a pack directory. A blocked pack can therefore
 * be re-enabled by the user after they free memory or remove another pack, and a bad inspection can
 * never destroy a download.
 *
 * <p>The built-in Caramel loading pack is always exempt: it is tiny, it is the client's own UI, and
 * blocking it would turn a budget warning into an unbranded loading screen.
 */
public final class PackGuardEnforcer {
    private static final String TAG = "PackGuard";
    private static final String GLOBAL = "global_resource_packs.json";
    private static final String WORLD = "world_resource_packs.json";
    private static final String REPORT = "packguard_report.json";
    private static final String BUILT_IN_UUID = "6f2b1c8a-4d3e-4b7a-9c21-8f5e0d7a3b10";

    private PackGuardEnforcer() {
    }

    public static final class Result {
        public final int checked;
        public final int blocked;
        /** How many of {@link #checked} were inspected by the Rust core rather than Java. */
        public final int nativeChecked;
        public final long textureBytes;
        public final long textureBudget;
        public final List<String> details;

        Result(int checked, int blocked, int nativeChecked, long textureBytes, long textureBudget,
                List<String> details) {
            this.checked = checked;
            this.blocked = blocked;
            this.nativeChecked = nativeChecked;
            this.textureBytes = textureBytes;
            this.textureBudget = textureBudget;
            this.details = details;
        }

        public String summary() {
            return "checked " + checked + ", blocked " + blocked + ", textures "
                    + (textureBytes / PackGuardPolicy.MIB) + " MiB of "
                    + (textureBudget / PackGuardPolicy.MIB) + " MiB, engine " + engine();
        }

        /**
         * Which inspector answered. Named rather than inferred so a device run can prove the native
         * core is live instead of the Java fallback: retiring the fallback depends on this line.
         */
        public String engine() {
            return PackGuardReport.engineName(checked, nativeChecked);
        }
    }

    public static Result enforce(Context context, File... roots) {
        PackGuardInspector.DeviceBudget budget = PackGuardInspector.DeviceBudget.from(context);
        PackGuardPolicy.Limits limits = PackGuardPolicy.forDevice(budget.ramBytes, budget.heapBytes);
        int checked = 0;
        int blockedCount = 0;
        int nativeChecked = 0;
        long textureBytes = 0;
        List<String> details = new ArrayList<>();
        if (roots == null) {
            return new Result(0, 0, 0, 0, limits.maxTextureBytes, details);
        }
        for (File root : roots) {
            if (root == null || !root.isDirectory()) continue;
            try {
                RootResult result = enforceRoot(root, budget, limits);
                checked += result.checked;
                blockedCount += result.blocked;
                nativeChecked += result.nativeCount;
                textureBytes += result.textureBytes;
                details.addAll(result.details);
                writeReport(root, result, limits);
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "enforce-" + root.getName(), "PackGuard could not scan a root", t);
            }
        }
        return new Result(checked, blockedCount, nativeChecked, textureBytes,
                limits.maxTextureBytes, details);
    }

    private static RootResult enforceRoot(File root, PackGuardInspector.DeviceBudget budget,
            PackGuardPolicy.Limits limits) {
        RootResult result = new RootResult();
        File minecraftPe = new File(root, "minecraftpe");
        File globalFile = new File(minecraftPe, GLOBAL);
        JSONArray global = readArray(globalFile);
        Map<String, File> packDirs = indexPacks(new File(root, "resource_packs"));
        List<File> worldFiles = worldPackFiles(root);
        Set<String> blocked = new HashSet<>();
        List<Candidate> candidates = new ArrayList<>();

        // A server pack is active in world_resource_packs.json, not in the global list. Inspect the
        // union of both, or the heavy pack that arrives with a join is never seen.
        Set<String> active = new java.util.LinkedHashSet<>();
        collectPackIds(global, active);
        for (File world : worldFiles) collectPackIds(readArray(world), active);
        for (String uuid : active) {
            if (uuid.isEmpty() || BUILT_IN_UUID.equals(uuid)) continue;
            File pack = packDirs.get(uuid);
            if (pack == null) continue;
            PackGuardReport report = PackGuardInspector.inspect(pack, budget);
            if (report == null) continue;
            result.checked++;
            if (PackGuardReport.ENGINE_NATIVE.equals(report.engine)) result.nativeCount++;
            if (report.isBlocked()) {
                blocked.add(uuid);
                result.blocked++;
                result.details.add(pack.getName() + ": " + String.join("; ", report.reasons));
            } else {
                result.textureBytes += report.textureBytes;
                candidates.add(new Candidate(uuid, pack.getName(), report));
                if (report.isReduced()) {
                    result.details.add(pack.getName() + ": " + String.join("; ", report.reasons));
                }
            }
        }

        // A per-pack decision can pass while the set as a whole does not fit. Disable the largest
        // optional packs until the total is back under the device-wide texture budget.
        candidates.sort(Comparator.comparingLong((Candidate c) -> c.report.textureBytes).reversed());
        long total = result.textureBytes;
        for (Candidate candidate : candidates) {
            if (total <= limits.maxTextureBytes) break;
            blocked.add(candidate.uuid);
            total -= candidate.report.textureBytes;
            result.blocked++;
            result.details.add(candidate.name + ": disabled to keep the active pack set within "
                    + (limits.maxTextureBytes / PackGuardPolicy.MIB) + " MiB of decoded textures");
        }
        result.textureBytes = Math.max(0, total);

        if (global != null && !blocked.isEmpty()) {
            writeArray(globalFile, filter(global, blocked));
        }
        ensureBuiltInWorldPack(root, packDirs);
        for (File world : worldPackFiles(root)) {
            JSONArray array = readArray(world);
            if (array != null && !blocked.isEmpty()) {
                writeArray(world, filter(array, blocked));
            }
        }
        return result;
    }

    private static Map<String, File> indexPacks(File resourcePacks) {
        Map<String, File> result = new HashMap<>();
        File[] children = resourcePacks == null ? null : resourcePacks.listFiles(File::isDirectory);
        if (children == null) return result;
        for (File child : children) {
            File manifest = new File(child, "manifest.json");
            if (!manifest.isFile()) continue;
            String uuid = manifestUuid(manifest);
            if (!uuid.isEmpty()) result.put(uuid, child);
        }
        return result;
    }

    private static String manifestUuid(File manifest) {
        try {
            JSONObject root = new JSONObject(readFile(manifest));
            JSONObject header = root.optJSONObject("header");
            return header == null ? "" : normalise(header.optString("uuid", ""));
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Keeps the client's loading UI in every world's active list.
     *
     * <p>Bedrock lets a world or server pack override the global list, so a global-only built-in
     * pack is hidden by the server UI pack precisely on the join screens. The entry is put at the
     * top and never duplicated; the join watcher repeats this for a pack list the server rewrites
     * after the join starts.
     */
    private static void ensureBuiltInWorldPack(File root, Map<String, File> packDirs) {
        File builtIn = packDirs.get(BUILT_IN_UUID);
        if (builtIn == null) return;
        JSONArray version = manifestVersion(builtIn);
        File worlds = new File(root, "minecraftWorlds");
        File[] children = worlds.listFiles(File::isDirectory);
        if (children == null) return;
        for (File world : children) {
            File file = new File(world, WORLD);
            JSONArray existing = readArray(file);
            JSONArray output = new JSONArray();
            output.put(builtInEntry(version));
            if (existing != null) {
                for (int i = 0; i < existing.length(); i++) {
                    JSONObject entry = existing.optJSONObject(i);
                    if (entry != null && BUILT_IN_UUID.equals(
                            normalise(entry.optString("pack_id", "")))) {
                        continue;
                    }
                    Object value = existing.opt(i);
                    if (value != null) output.put(value);
                }
            }
            writeArray(file, output);
        }
    }

    private static JSONObject builtInEntry(JSONArray version) {
        JSONObject entry = new JSONObject();
        try {
            entry.put("pack_id", BUILT_IN_UUID);
            entry.put("version", version);
        } catch (Exception error) {
            // JSONObject.put is the only throwing call; an empty entry is still harmless.
            AppLog.warnOnce(TAG, "built-in-entry", "Could not build the built-in pack entry", error);
        }
        return entry;
    }

    private static JSONArray manifestVersion(File pack) {
        try {
            JSONObject root = new JSONObject(readFile(new File(pack, "manifest.json")));
            JSONObject header = root.optJSONObject("header");
            JSONArray version = header == null ? null : header.optJSONArray("version");
            if (version != null && version.length() == 3) return version;
        } catch (Throwable error) {
            // A missing or malformed manifest falls back to the format's minimum version.
            AppLog.warnOnce(TAG, "manifest-version", "Could not read a pack manifest version", error);
        }
        return new JSONArray().put(1).put(0).put(0);
    }

    private static void collectPackIds(JSONArray array, Set<String> out) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry != null) out.add(normalise(entry.optString("pack_id", "")));
        }
    }

    private static List<File> worldPackFiles(File root) {
        List<File> result = new ArrayList<>();
        File worlds = new File(root, "minecraftWorlds");
        File[] children = worlds.listFiles(File::isDirectory);
        if (children == null) return result;
        for (File child : children) {
            File file = new File(child, WORLD);
            if (file.isFile()) result.add(file);
        }
        return result;
    }

    private static JSONArray filter(JSONArray source, Set<String> blocked) {
        JSONArray result = new JSONArray();
        for (int i = 0; i < source.length(); i++) {
            JSONObject entry = source.optJSONObject(i);
            if (entry != null) {
                String uuid = normalise(entry.optString("pack_id", ""));
                if (blocked.contains(uuid)) continue;
            }
            Object value = source.opt(i);
            if (value != null) result.put(value);
        }
        return result;
    }

    private static JSONArray readArray(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            Object parsed = new JSONTokener(readFile(file)).nextValue();
            return parsed instanceof JSONArray ? (JSONArray) parsed : null;
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "read-" + file.getName(), "Could not read a pack list", t);
            return null;
        }
    }

    private static void writeArray(File file, JSONArray array) {
        try {
            String text = array.toString(2);
            if (file.isFile() && text.equals(readFile(file))) return;
            File temp = new File(file.getParentFile(), file.getName() + ".packguard_tmp");
            try (FileWriter writer = new FileWriter(temp, false)) {
                writer.write(text);
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable ignored) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "write-" + file.getName(), "Could not write a pack list", t);
        }
    }

    private static void writeReport(File root, RootResult result, PackGuardPolicy.Limits limits) {
        File minecraftPe = new File(root, "minecraftpe");
        if (!minecraftPe.isDirectory() && !minecraftPe.mkdirs()) return;
        JSONObject report = new JSONObject();
        try {
            report.put("checked", result.checked);
            report.put("blocked", result.blocked);
            report.put("native_checked", result.nativeCount);
            report.put("texture_bytes", result.textureBytes);
            report.put("texture_budget", limits.maxTextureBytes);
            report.put("per_pack_budget", limits.perPackTextureBytes);
            JSONArray details = new JSONArray();
            for (String detail : result.details) details.put(detail);
            report.put("details", details);
            File target = new File(minecraftPe, REPORT);
            File temp = new File(minecraftPe, REPORT + ".tmp");
            try (FileWriter writer = new FileWriter(temp, false)) {
                writer.write(report.toString(2));
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable ignored) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "report", "Could not write the PackGuard report", t);
        }
    }

    private static String readFile(File file) throws java.io.IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String normalise(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static final class Candidate {
        final String uuid;
        final String name;
        final PackGuardReport report;

        Candidate(String uuid, String name, PackGuardReport report) {
            this.uuid = uuid;
            this.name = name;
            this.report = report;
        }
    }

    private static final class RootResult {
        int checked;
        int blocked;
        int nativeCount;
        long textureBytes;
        final List<String> details = new ArrayList<>();
    }
}
