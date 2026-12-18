package org.chimeramc.client.core.packguard;

import android.content.Context;

import org.chimeramc.client.util.AppExecutors;
import org.chimeramc.client.util.AppLog;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The launcher-facing PackGuard lifecycle.
 *
 * <p>It runs once before a launch, then keeps a short watch while a server join is in progress: a
 * server pack is downloaded after the join starts, so a single pre-launch scan cannot see it. The
 * watcher re-runs the enforcer for 90 seconds, which is enough to catch the download and rewrite
 * the pack lists before the next world load. It never touches the render thread and every failure
 * is logged, never thrown.
 */
public final class PackGuardRuntime {
    private static final String TAG = "PackGuard";
    private static final long JOIN_WATCH_MS = 90_000L;
    private static final long JOIN_POLL_MS = 2_000L;
    private static final AtomicBoolean WATCHING = new AtomicBoolean(false);

    private static volatile Context appContext;
    private static volatile File[] roots = new File[0];
    private static volatile PackGuardEnforcer.Result lastResult;
    private static volatile long lastFingerprint;

    private PackGuardRuntime() {
    }

    public static void init(Context context) {
        if (context != null) appContext = context.getApplicationContext();
    }

    /** Called by the runtime preparer after the bundled packs have been written. */
    public static void prepareForLaunch(Context context, File... gameDataDirs) {
        init(context);
        if (gameDataDirs != null && gameDataDirs.length > 0) roots = gameDataDirs;
        enforceNow();
    }

    public static PackGuardEnforcer.Result enforceNow() {
        File[] current = roots;
        if (current.length == 0) return new PackGuardEnforcer.Result(0, 0, 0, 0, 0, new ArrayList<>());
        // The join watcher runs every two seconds. Inspecting every texture each time would add the
        // very I/O stall PackGuard exists to prevent, so skip a scan when the pack tree and the
        // active lists are unchanged since the last one.
        long fingerprint = fingerprint(current);
        PackGuardEnforcer.Result previous = lastResult;
        if (previous != null && fingerprint == lastFingerprint) return previous;
        PackGuardEnforcer.Result result = PackGuardEnforcer.enforce(appContext, current);
        lastResult = result;
        lastFingerprint = fingerprint;
        if (result.checked > 0) {
            AppLog.info(TAG, "PackGuard " + result.summary());
        }
        return result;
    }

    /** Cheap change detector: pack directory names, mtimes and active-list mtimes. */
    private static long fingerprint(File[] roots) {
        long hash = 1125899906842597L;
        for (File root : roots) {
            File packs = new File(root, "resource_packs");
            File[] children = packs.listFiles(File::isDirectory);
            if (children != null) {
                for (File child : children) {
                    hash = 31 * hash + child.getName().hashCode();
                    hash = 31 * hash + child.lastModified();
                }
            }
            File minecraftPe = new File(root, "minecraftpe");
            hash = 31 * hash + new File(minecraftPe, "global_resource_packs.json").lastModified();
            File worlds = new File(root, "minecraftWorlds");
            File[] worldDirs = worlds.listFiles(File::isDirectory);
            if (worldDirs != null) {
                for (File world : worldDirs) {
                    hash = 31 * hash + new File(world, "world_resource_packs.json").lastModified();
                }
            }
        }
        return hash;
    }

    /** Starts the join-time watcher once. Safe to call from every launch path. */
    public static void startJoinWatch() {
        if (!WATCHING.compareAndSet(false, true)) return;
        AppExecutors.thread("caramel-packguard-watch", () -> {
            long deadline = System.currentTimeMillis() + JOIN_WATCH_MS;
            try {
                while (System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(JOIN_POLL_MS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    enforceNow();
                }
            } finally {
                WATCHING.set(false);
            }
        }).start();
    }

    /** The lines the Diagnostics screen appends. Never throws and never blocks on a scan. */
    public static List<String> diagnosticsLines(Context context) {
        List<String> lines = new ArrayList<>();
        PackGuardEnforcer.Result result = lastResult;
        if (result != null) {
            lines.add(result.summary());
        }
        File[] current = roots;
        boolean found = false;
        for (File root : current) {
            File report = new File(new File(root, "minecraftpe"), "packguard_report.json");
            if (!report.isFile()) continue;
            try {
                JSONObject json = new JSONObject(new JSONTokener(
                        new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8)));
                if (!found) {
                    int checked = json.optInt("checked", 0);
                    lines.add("Report: checked " + checked
                            + ", blocked " + json.optInt("blocked", 0)
                            + ", textures " + (json.optLong("texture_bytes", 0)
                            / PackGuardPolicy.MIB) + " MiB / "
                            + (json.optLong("texture_budget", 0) / PackGuardPolicy.MIB) + " MiB"
                            + ", engine " + PackGuardReport.engineName(checked,
                            json.optInt("native_checked", 0)));
                    found = true;
                }
                JSONArray details = json.optJSONArray("details");
                if (details != null) {
                    for (int i = 0; i < details.length() && lines.size() < 10; i++) {
                        lines.add("  - " + details.optString(i, ""));
                    }
                }
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "read-report", "Could not read the PackGuard report", t);
            }
        }
        if (lines.isEmpty()) lines.add("Not run yet; it runs before the next launch.");
        return lines;
    }
}
