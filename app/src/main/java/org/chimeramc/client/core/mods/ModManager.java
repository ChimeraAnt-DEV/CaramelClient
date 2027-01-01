package org.chimeramc.client.core.mods;

import org.chimeramc.client.util.AppExecutors;
import org.chimeramc.client.util.AppLog;
import org.chimeramc.client.R;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.FileObserver;
import android.util.Log;

import androidx.lifecycle.MutableLiveData;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import org.chimeramc.client.core.berry.BerryScriptApproval;
import org.chimeramc.client.core.berry.BerryScriptGate;
import org.chimeramc.client.core.berry.BerryScriptManifest;
import org.chimeramc.client.core.versions.GameVersion;
import org.chimeramc.client.core.mods.config.ModConfigManager;
import org.chimeramc.client.preloader.BerryApi;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class ModManager {
    private static final String TAG = "ModManager";
    private static final java.util.concurrent.atomic.AtomicBoolean NATIVE_GAP_LOGGED =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Logs the first native-entry gap once; the diagnostics screen polls these, so per-call
     *  logging would flood logcat when the runtime is present but a symbol is missing. */
    private static void noteNativeGap(String what, Throwable cause) {
        if (NATIVE_GAP_LOGGED.compareAndSet(false, true)) {
            AppLog.warn(TAG, "ModManager native entry unavailable: " + what, cause);
        }
    }
    private static final String MANIFEST_FILE_NAME = "manifest.json";
    /** The manifest name of the first-party script staged from assets; also names its data dir. */
    private static final String BUNDLED_SCRIPT_NAME = "caramel-bootstrap";
    private static final String PRELOAD_NATIVE_TYPE = "preload-native";
    private static final String MINECRAFT_VERSIONS_FIELD = "minecraft_versions";
    private static final String DEFAULT_MOD_AUTHOR = "Unknown";
    private static final String DEFAULT_MOD_ICON = "";
    private static final String DEFAULT_MOD_VERSION = "1.0.0";
    private static final int COPY_BUFFER_SIZE = 8192;

    /**
     * How long the main thread waits for the native mod enable.
     *
     * <p>Generous enough that a slow-but-working load (several mods, cold page cache) is never cut
     * off, short enough that a mod that blocks forever costs seconds rather than the session. On
     * expiry the launch continues and {@link #lastEnableTimedOut()} records it.
     */
    public static final long ENABLE_BUDGET_MS = 15_000L;

    private static volatile ModManager instance;
    private static volatile boolean sweetloaderLoadAttempted;
    private static volatile boolean sweetloaderLoaded;
    private static volatile boolean enableTimedOut;
    /** One-shot gates for the bundled BerryAPI runtime, pumped from the game's frame tick. */
    private static volatile boolean berryAttachAttempted;
    private static volatile boolean berrySeamAttempted;
    /** Set once the attach attempt has run, so the per-frame pump is a single field read. */
    private static volatile boolean berryAttached;
    private static volatile java.io.File berryLogDir;
    private static volatile boolean berryLogPumpStarted;
    private File modsDir;
    private File configFile;
    private final Map<String, Boolean> enabledMap = new LinkedHashMap<>();
    private final List<String> modOrder = new ArrayList<>();
    private FileObserver modDirObserver;
    private GameVersion currentVersion;
    private final MutableLiveData<Void> modsChangedLiveData = new MutableLiveData<>();
    private final Gson gson = new Gson();
    private final Gson manifestGson = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private final ModConfigManager modConfigManager = new ModConfigManager();
    private List<ModDescriptor> descriptorCache = new ArrayList<>();
    private boolean descriptorCacheDirty = true;

    private static final class ModDescriptor {
        final String id;
        final String fileName;
        final String entryPath;
        final String displayName;
        final List<String> minecraftVersions;
        final String author;
        final String version;
        final String iconPath;
        final String manifestPath;
        final String description;
        final File modRoot;
        final File configDir;
        final int configFileCount;
        final String declaredSha256;
        final boolean verified;

        ModDescriptor(String id, String fileName, String entryPath, String displayName, List<String> minecraftVersions,
                      String author, String version, String iconPath, String manifestPath, String description,
                      File modRoot, File configDir, int configFileCount,
                      String declaredSha256, boolean verified) {
            this.id = id;
            this.fileName = fileName;
            this.entryPath = entryPath;
            this.displayName = displayName;
            this.minecraftVersions = minecraftVersions;
            this.author = author;
            this.version = version;
            this.iconPath = iconPath;
            this.manifestPath = manifestPath;
            this.description = description;
            this.modRoot = modRoot;
            this.configDir = configDir;
            this.configFileCount = configFileCount;
            this.declaredSha256 = declaredSha256;
            this.verified = verified;
        }
    }

    private ModManager() {}

    private static native boolean nativeLoadMod(String libPath, String modRootPath, Mod modObj);
    private static native void nativeEnableLoadedMods();
    private static native void nativeDisableAndUnloadLoadedMods();
    private static native boolean nativePumpGameHookInstall();
    private static native boolean nativeIsGameHookInstallPending();
    /** Deferred-install state: {state (0 not armed, 1 waiting, 2 resolved), frameTicks, attempted}. */
    private static native int[] nativeGameHookInstallState();
    /** The effective hook rule's resolved fields (which rule and slots the running build used). */
    private static native String nativeGameHookRulesSummary();
    /**
     * Per-feature hook availability, as one JSON object. "The sweetloader loaded" and "this
     * feature works" are different questions; this answers the second one so a single missing
     * signature does not read as "nothing works".
     */
    private static native String nativeFeatureAvailability();
    /**
     * Install-and-remove every hook once and report the result, as one JSON object. This
     * is the "can these hooks install on this build at all" answer, distinct from the per-feature
     * availability report above, which describes the state the real install produced.
     */
    private static native String nativeHookSelfTest();

    public static ModManager getInstance() {
        ModManager result = instance;
        if (result == null) {
            synchronized (ModManager.class) {
                result = instance;
                if (result == null) {
                    instance = result = new ModManager();
                }
            }
        }
        return result;
    }

    public static boolean ensureSweetLoaderLoaded() {
        if (sweetloaderLoaded) return true;
        if (sweetloaderLoadAttempted) return false;

        synchronized (ModManager.class) {
            if (sweetloaderLoaded) return true;
            if (sweetloaderLoadAttempted) return false;

            sweetloaderLoadAttempted = true;
            try {
                if (!org.chimeramc.client.preloader.PreloaderLibrary.load()) {
                    throw new UnsatisfiedLinkError("preloader library unavailable");
                }
                sweetloaderLoaded = true;
            } catch (UnsatisfiedLinkError e) {
                Log.e(TAG, "Failed to load the preloader in the launcher process", e);
            }
            return sweetloaderLoaded;
        }
    }

    public static boolean initializeLoadedMod(String libPath, Mod mod) {
        return initializeLoadedMod(libPath, null, mod);
    }

    public static boolean initializeLoadedMod(String libPath, String modRootPath, Mod mod) {
        if (!ensureSweetLoaderLoaded()) {
            return false;
        }

        try {
            return nativeLoadMod(libPath, modRootPath, mod);
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to invoke nativeLoadMod for " + libPath, e);
            return false;
        }
    }

    /**
     * Loads and enables the instance's mods, and arms the deferred game-hook install.
     *
     * <p>The early return when no mod is enabled was wrong: the native side of this call also arms
     * the deferred hook install, which is what captures the player's own skin and drives the native
     * cosmetics. Skipping the call for a user with zero enabled mods left those dark, with no mod to
     * blame. {@code ModManager::EnableLoadedMods()} is a no-op when nothing is loaded, so the call is
     * safe and the hook install still arms.
     *
     * <p>Fire-and-forget, never on the caller's thread. The native side {@code dlopen}s every
     * enabled mod and runs its initialiser, and native code cannot be interrupted once it is
     * running, so a mod that blocks there used to hang the launch. This used to run the enable on a
     * worker and then wait on the <em>main</em> thread for up to {@link #ENABLE_BUDGET_MS} — which
     * still froze the UI for up to fifteen seconds, and thirty with the engine enable. It now
     * returns immediately; a timer records a timeout via {@link #recordEnableTimeout()} if the
     * worker has not finished inside the budget, so a stuck mod is visible in diagnostics without
     * costing the session. The deferred hook install the native side arms is pumped from the first
     * frame tick, so nothing downstream needs this call to have completed.
     */
    public static void enableLoadedMods() {
        runBoundedOffMainThread("mod-enable", () -> {
            if (!ensureSweetLoaderLoaded()) {
                return;
            }
            nativeEnableLoadedMods();
        }, true);
    }

    /** True when the last {@link #enableLoadedMods()} hit its budget. For diagnostics and tests. */
    public static boolean lastEnableTimedOut() {
        return enableTimedOut;
    }

    private static void recordEnableTimeout() {
        enableTimedOut = true;
    }

    /**
     * Starts {@code work} on its own daemon thread and returns immediately.
     *
     * <p>A dedicated thread rather than the shared MOD pool: the pool's caller-runs policy would
     * run the task on the caller if the pool were saturated, which is exactly the main-thread hang
     * this guards against. A raw thread is guaranteed off the caller.
     *
     * @param name           thread name, so a stack trace names the operation
     * @param work           the native work, which may block indefinitely
     * @param recordTimeout  whether a miss of {@link #ENABLE_BUDGET_MS} should set
     *                       {@link #lastEnableTimedOut()}
     */
    private static void runBoundedOffMainThread(String name, Runnable work, boolean recordTimeout) {
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        AppExecutors.thread(name, () -> {
            try {
                work.run();
            } catch (UnsatisfiedLinkError e) {
                Log.e(TAG, "Native entry point unavailable for " + name, e);
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, name + ":throw", "Background native work threw", t);
            } finally {
                done.countDown();
            }
        }).start();
        AppExecutors.timer().schedule(() -> {
            if (done.getCount() == 0L) {
                return;
            }
            AppLog.warn(TAG, name + " did not finish within " + ENABLE_BUDGET_MS
                    + "ms; continuing the launch without waiting for it");
            if (recordTimeout) {
                recordEnableTimeout();
            }
        }, ENABLE_BUDGET_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /**
     * Extracts and loads the instance's enabled {@code .universe} packages into the engine runtime.
     *
     * <p>This is the load half of the lifecycle the audit found missing: the Rust loader's
     * {@code load_mods} existed and was tested but nothing called it, so an enabled engine package
     * could be listed yet never run. Like {@link #enableLoadedMods()} it is fire-and-forget on its
     * own thread: the engine {@code dlopen}s and initialises mod code, which cannot be interrupted
     * once it starts.
     *
     * @param filesDir the app's files dir; each package is extracted under {@code filesDir/universe}
     */
    public static void enableLoadedEngineMods(File filesDir) {
        if (filesDir == null) {
            return;
        }
        final File sandboxRoot = new File(filesDir, "universe");
        runBoundedOffMainThread("engine-enable", () -> {
            if (!ensureSweetLoaderLoaded()) {
                return;
            }
            org.chimeramc.client.universe.UniverseRuntime.load(sandboxRoot, getInstance().getMods());
        }, false);
    }

    /**
     * Ticks every live engine mod once with the frame's delta time.
     *
     * <p>Called from the game's frame pump. The per-frame cost is a single native atomic load and a
     * loop over the live mods once the loader is up; the loader itself refuses a re-entrant call
     * rather than deadlocking the game thread.
     */
    public static void tickEngineMods(float deltaSeconds) {
        if (!ensureSweetLoaderLoaded()) return;
        org.chimeramc.client.universe.UniverseRuntime.tick(deltaSeconds);
    }

    /** Shuts every live engine mod down. Safe when nothing is loaded, and safe to call twice. */
    public static void disableAndUnloadEngineMods() {
        if (!ensureSweetLoaderLoaded()) return;
        try {
            org.chimeramc.client.universe.UniverseRuntime.shutdown();
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "engine-shutdown:throw", "Engine mod shutdown threw", t);
        }
    }

    /**
     * Runs the deferred native hook install if the game runtime is up.
     *
     * <p>The hooks used to install from {@link #enableLoadedMods()}, which the game activity reaches
     * in {@code onCreate} before the engine's graphics backend has initialised; the RTTI/vtable
     * resolution then saw a partially mapped module and bailed, which is the diagnostics report's
     * "Hook installed: no". The install is deferred to the game's own frame tick, so this is called
     * from {@code MinecraftActivity.tick()} every frame. It is a single native atomic load once the
     * install has run, so the per-frame cost is negligible.
     *
     * @return true once the install has run (installed or given up)
     */
    public static boolean pumpGameHookInstall() {
        if (!ensureSweetLoaderLoaded()) return false;
        try {
            return nativePumpGameHookInstall();
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("pumpGameHookInstall", e);
            return false;
        }
    }

    /**
     * Starts the bundled BerryAPI runtime from the game's frame tick, at most once per process.
     *
     * <p>BerryAPI (`libBerryAPI.so`) owns the render seam, the replay surface and the performance
     * governor; every BerryAPI-backed feature is dark until it is attached and its world seam is
     * bound. Both steps were implemented and tested but never called, so a build could ship with the
     * runtime never started and nothing said so. This is that call site.
     *
     * <p>It runs from {@code MinecraftActivity.tick()} rather than {@code onCreate} for the same
     * reason the native hooks do: attaching in {@code onCreate} sees a partially mapped
     * {@code libminecraftpe.so}, so the attach or the seam bind bails. By the frame tick the module
     * is complete. Fail-closed: a missing library, a failed attach or an unbound seam simply leaves
     * the capabilities off, which Diagnostics reports; nothing here is fatal. A single boolean check
     * once both steps have been attempted, so the steady-state cost is negligible.
     */
    public static void pumpBerryRuntime(File instanceFilesDir, Context context) {
        if (!ensureSweetLoaderLoaded()) return;
        if (!berryAttachAttempted) {
            berryAttachAttempted = true;
            try {
                File scriptsDir = new File(instanceFilesDir, "berry/scripts");
                File dataDir = new File(instanceFilesDir, "berry/data");
                stageBundledScript(context, scriptsDir);
                boolean devMode = (context.getApplicationInfo().flags
                        & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
                applyScriptGate(context, scriptsDir, devMode);
                boolean attached = BerryApi.ensureAttachedWithConfig(
                        scriptsDir.getAbsolutePath(), readAnchorKey(context), devMode,
                        dataDir.getAbsolutePath(), 0L);
                if (!attached) {
                    // A library without the config entry point still starts the runtime; scripts
                    // stay off because the default inject has no script directory.
                    BerryApi.ensureAttached();
                }
                AppLog.info(TAG, "BerryAPI attach: available=" + BerryApi.isAvailable()
                        + " attached=" + BerryApi.isAttached()
                        + " scripts=" + scriptsDir.getAbsolutePath());
                writeTextFile(new File(new File(instanceFilesDir, "berry"), "native.log"),
                        BerryApi.recentLog());
                scheduleMarkerCheck(dataDir);
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "berry:attach", "BerryAPI attach failed", t);
            }
            berryAttached = BerryApi.isAttached();
            berryLogDir = new File(instanceFilesDir, "berry");
            startBerryLogPump();
        }
        if (!berrySeamAttempted) {
            // Only worth binding once the runtime reports a live hook backend; a seam bound before
            // attach would be refused and the attempt would never be retried.
            boolean attached;
            try {
                attached = BerryApi.isAttached();
            } catch (Throwable t) {
                AppLog.warn(TAG, "berry seam: isAttached failed; deferring bind", t);
                return;
            }
            if (attached) {
                berrySeamAttempted = true;
                try {
                    BerryApi.bindWorldSeam();
                } catch (Throwable t) {
                    AppLog.warnOnce(TAG, "berry:seam", "BerryAPI world seam bind failed", t);
                }
            }
        }
    }

    /** Mirrors the native log ring into {@code berry/native.log} so a post-attach run is visible. */
    private static void startBerryLogPump() {
        if (berryLogPumpStarted) return;
        berryLogPumpStarted = true;
        org.chimeramc.client.util.AppExecutors.thread("berry-log-pump", () -> {
            while (true) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    AppLog.warn(TAG, "berry log pump interrupted; stopping", e);
                    return;
                }
                java.io.File dir = berryLogDir;
                if (dir == null) continue;
                try {
                    writeTextFile(new java.io.File(dir, "native.log"), BerryApi.recentLog());
                } catch (RuntimeException e) {
                    AppLog.warnOnce(TAG, "berry:logpump", "Could not mirror the BerryAPI log", e);
                }
            }
        });
    }

    /** Pumps BerryAPI's frame and tick; a no-op until the runtime is attached. */
    public static void pumpBerryFrame(double dtSeconds) {
        if (!berryAttached) return;
        BerryApi.pumpFrame(dtSeconds);
    }

    /**
     * Stages the bundled first-party script into the instance's script directory.
     *
     * <p>An installed script wins: the bundled assets are copied only when nothing is staged, or
     * when what is staged is byte-identical to what the previous build shipped (a stale copy from
     * an older APK, which an update must replace). A payload that differs from both is someone
     * else's script or an edit, and overwriting it would delete the user's work on every launch.
     */
    private static void stageBundledScript(Context context, File scriptsDir) {
        if (context == null || scriptsDir == null) return;
        if (!scriptsDir.isDirectory() && !scriptsDir.mkdirs()) {
            AppLog.warn(TAG, "Could not create the script directory");
            return;
        }
        if (!BerryScriptGate.mayReplaceStaged(scriptsDir)) {
            AppLog.info(TAG, "berry: keeping the installed script; its payload is not the "
                    + "bundled one");
            return;
        }
        File manifest = new File(scriptsDir, BerryScriptGate.MANIFEST);
        // Both files ship in the APK, so an update replaces them; nothing else in this directory
        // is touched.
        boolean staged = copyAsset(context, "berry/scripts/manifest.json", manifest);
        staged &= copyAsset(context, "berry/scripts/main.luau", new File(scriptsDir, "main.luau"));
        // Only a complete copy may claim "this is ours": the marker is what lets a later update
        // replace the file, so recording a half-copied payload would license overwriting an edit.
        if (staged) BerryScriptGate.recordShipped(scriptsDir);
    }

    /**
     * Refuses to run a script whose capabilities the player has not approved.
     *
     * <p>This runs before the attach so a refusal is already in effect when the host is pointed at
     * the directory: the gate moves the manifest and entry into {@code berry/scripts/refused/}, and
     * the loader then finds no script. Release builds enforce; a debug build reports that its
     * loader skips the signature and cannot be a boundary.
     */
    private static void applyScriptGate(Context context, File scriptsDir, boolean devMode) {
        try {
            BerryScriptManifest manifest = BerryScriptGate.peek(scriptsDir);
            if (manifest == null) return;
            java.util.Set<String> approved = BerryScriptApproval.approved(
                    context, manifest.name, manifest.payloadId);
            // A refusal waits in refused/ for the approval that lifts it; restore first, so an
            // approval given on the Scripts screen takes effect on this launch, not the next.
            BerryScriptGate.restoreApproved(scriptsDir, approved);
            BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(scriptsDir, devMode, approved);
            if (outcome.allowed) {
                AppLog.info(TAG, "berry gate: " + outcome.reason);
            } else {
                AppLog.warn(TAG, "berry gate refused " + manifest.name + " ("
                        + BerryScriptApproval.shortId(manifest.payloadId) + "): "
                        + outcome.reason);
            }
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "berry:gate", "Could not apply the script approval gate", t);
        }
    }

    /** Copies an asset into place, leaving the previous file untouched when the asset is missing. */
    private static boolean copyAsset(Context context, String assetPath, File target) {
        File temp = new File(target.getPath() + ".staging");
        try (InputStream in = context.getAssets().open(assetPath);
             FileOutputStream out = new FileOutputStream(temp)) {
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            AppLog.warnOnce(TAG, "berry:stage:" + assetPath,
                    "Could not stage " + assetPath, e);
            return false;
        }
        return temp.renameTo(target);
    }

    /** The Ed25519 publisher key shipped in {@code res/raw}, or empty when absent. */
    private static String readAnchorKey(Context context) {
        if (context == null) return "";
        try (InputStream in = context.getResources()
                .openRawResource(R.raw.berry_script_pubkey)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[128];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString("UTF-8").trim();
        } catch (Exception e) {
            AppLog.warn(TAG, "could not read bundled berry script resource", e);
            return "";
        }
    }

    /** Logs the bootstrap script's marker once, so a device check can confirm on_load ran. */
    private static void scheduleMarkerCheck(File dataDir) {
        AppExecutors.timer().schedule(() -> {
            File marker = new File(bundledScriptDataDir(dataDir), "marker.txt");
            if (marker.isFile()) {
                AppLog.info(TAG, "BerryAPI script marker: " + readTextFile(marker));
            } else {
                AppLog.warn(TAG, "BerryAPI script marker missing: " + marker.getAbsolutePath());
            }
        }, 3, TimeUnit.SECONDS);
    }

    private static String readTextFile(File file) {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[256];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString("UTF-8").trim();
        } catch (IOException e) {
            AppLog.warn(TAG, "could not read berry script file", e);
            return "";
        }
    }

    /** BerryAPI names a script's data dir from the first 32 hex chars of sha256(manifest name). */
    private static File bundledScriptDataDir(File dataDir) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(BUNDLED_SCRIPT_NAME.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                hex.append(String.format(java.util.Locale.US, "%02x", hash[i] & 0xff));
            }
            return new File(dataDir, hex.toString());
        } catch (Exception e) {
            AppLog.warn(TAG, "could not derive bundled script path; using plain name", e);
            return new File(dataDir, BUNDLED_SCRIPT_NAME);
        }
    }

    private static void writeTextFile(File file, String text) {
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            AppLog.warn(TAG, "Could not write " + file.getName(), e);
        }
    }

    /** True while the deferred hook install is still waiting for the runtime (diagnostics). */
    public static boolean isGameHookInstallPending() {
        if (!ensureSweetLoaderLoaded()) return false;
        try {
            return nativeIsGameHookInstallPending();
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("isGameHookInstallPending", e);
            return false;
        }
    }

    /**
     * The deferred-install state for diagnostics: 0 not armed, 1 waiting, 2 resolved.
     *
     * <p>"Resolved" is only set once the install reached a terminal decision, so a state of 1 can
     * mean either "still waiting" or "attempted and gave up". {@link #gameHookInstallAttempted()}
     * tells the two apart.
     */
    public static int gameHookInstallState() {
        if (!ensureSweetLoaderLoaded()) return 0;
        try {
            int[] value = nativeGameHookInstallState();
            return value != null && value.length >= 1 ? value[0] : 0;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("gameHookInstallState", e);
            return 0;
        }
    }

    /**
     * Whether an install attempt has begun. A state of 1 with this true means the install ran and
     * could not resolve its targets; with this false it means the install has not run yet.
     */
    public static boolean gameHookInstallAttempted() {
        if (!ensureSweetLoaderLoaded()) return false;
        try {
            int[] value = nativeGameHookInstallState();
            return value != null && value.length >= 3 && value[2] != 0;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("gameHookInstallAttempted", e);
            return false;
        }
    }

    /** The frame ticks the install gate observed before deciding, or 0 when unavailable. */
    public static int gameHookInstallFrameTicks() {
        if (!ensureSweetLoaderLoaded()) return 0;
        try {
            int[] value = nativeGameHookInstallState();
            return value != null && value.length >= 2 ? value[1] : 0;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("gameHookInstallFrameTicks", e);
            return 0;
        }
    }

    /** The effective hook rule's resolved fields, or "" when unavailable. */
    public static String gameHookRulesSummary() {
        if (!ensureSweetLoaderLoaded()) return "";
        try {
            String value = nativeGameHookRulesSummary();
            return value == null ? "" : value;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("gameHookRulesSummary", e);
            return "";
        }
    }

    /**
     * The per-feature hook availability report, as a JSON object, or "" when the
     * sweetloader is not loaded. The Diagnostics screen prints this verbatim, so a bug report names
     * exactly which feature failed and why.
     */
    public static String featureAvailability() {
        if (!ensureSweetLoaderLoaded()) return "";
        try {
            String value = nativeFeatureAvailability();
            return value == null ? "" : value;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("featureAvailability", e);
            return "";
        }
    }

    /**
     * The hook self-test report, as a JSON object, or "" when the sweetloader is not
     * loaded. The round-trip is cached in the sweetloader, so calling this more than once is cheap.
     */
    public static String hookSelfTest() {
        if (!ensureSweetLoaderLoaded()) return "";
        try {
            String value = nativeHookSelfTest();
            return value == null ? "" : value;
        } catch (UnsatisfiedLinkError e) {
            noteNativeGap("hookSelfTest", e);
            return "";
        }
    }

    public static void disableAndUnloadLoadedMods() {
        if (!ensureSweetLoaderLoaded()) {
            return;
        }

        try {
            nativeDisableAndUnloadLoadedMods();
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to invoke nativeDisableAndUnloadLoadedMods", e);
        }
    }

    public synchronized void setCurrentVersion(GameVersion version) {
        if (Objects.equals(currentVersion, version)) return;

        stopFileObserver();
        currentVersion = version;
        invalidateDescriptorCache();

        if (version != null && version.modsDir != null) {
            modsDir = version.modsDir;
            modsDir.mkdirs();
            configFile = new File(modsDir, "mods_config.json");
            loadConfig();
            reconcileModsState();
            initFileObserver();
        } else {
            modsDir = null;
            configFile = null;
            enabledMap.clear();
            modOrder.clear();
            invalidateDescriptorCache();
        }
        notifyModsChanged();
    }

    public GameVersion getCurrentVersion() {
        return currentVersion;
    }

    public synchronized List<Mod> getMods() {
        if (modsDir == null) return new ArrayList<>();

        reconcileModsState();
        List<ModDescriptor> descriptors = discoverMods();
        Map<String, ModDescriptor> descriptorMap = new LinkedHashMap<>();
        for (ModDescriptor descriptor : descriptors) {
            descriptorMap.put(descriptor.id, descriptor);
        }

        List<Mod> mods = new ArrayList<>();
        java.util.Set<String> emitted = new java.util.HashSet<>();
        for (int i = 0; i < modOrder.size(); i++) {
            String modId = modOrder.get(i);
            ModDescriptor descriptor = descriptorMap.get(modId);
            if (descriptor == null) {
                continue;
            }
            emitted.add(modId);
            mods.add(toMod(descriptor, enabledMap.getOrDefault(modId, true), i));
        }
        // A discovered package must appear even when the config's order list is missing its id
        // (an older config, a repaired directory, or a write that landed between discovery and
        // save). Hiding it made the Mods tab look empty with real packages on disk.
        for (ModDescriptor descriptor : descriptors) {
            if (emitted.contains(descriptor.id)) continue;
            mods.add(toMod(descriptor, enabledMap.getOrDefault(descriptor.id, true), mods.size()));
        }

        return mods;
    }

    private static Mod toMod(ModDescriptor descriptor, boolean enabled, int order) {
        return new Mod(
                descriptor.id,
                descriptor.fileName,
                descriptor.entryPath,
                descriptor.displayName,
                descriptor.minecraftVersions,
                descriptor.author,
                descriptor.version,
                descriptor.iconPath,
                descriptor.manifestPath,
                descriptor.description,
                descriptor.modRoot.getAbsolutePath(),
                descriptor.configDir.getAbsolutePath(),
                descriptor.configFileCount > 0,
                descriptor.configFileCount,
                descriptor.declaredSha256,
                descriptor.verified,
                enabled,
                order
        );
    }

    public synchronized void setModEnabled(String modId, boolean enabled) {
        if (modsDir == null || modId == null) return;
        reconcileModsState();
        String resolved = enabledMap.containsKey(modId) ? modId : resolveModId(modId);
        if (resolved == null) return;
        enabledMap.put(resolved, enabled);
        if (!modOrder.contains(resolved)) modOrder.add(resolved);
        saveConfig();
        notifyModsChanged();
    }

    /**
     * Resolves a display name or file name to the stable id the config is keyed on.
     *
     * <p>The Compose row used to pass its display name here, so toggling a mod whose name differed
     * from its directory id silently did nothing. The row now carries the id, and this fallback
     * keeps any older caller working.
     */
    private String resolveModId(String nameOrId) {
        for (ModDescriptor descriptor : discoverMods()) {
            if (nameOrId.equals(descriptor.id)
                    || nameOrId.equals(descriptor.displayName)
                    || nameOrId.equals(descriptor.fileName)) {
                return descriptor.id;
            }
        }
        return null;
    }

    private void loadConfig() {
        enabledMap.clear();
        modOrder.clear();

        if (configFile == null || !configFile.exists()) {
            updateConfigFromDirectory();
            return;
        }

        try (FileReader reader = new FileReader(configFile)) {
            Type type = new TypeToken<List<Map<String, Object>>>() {}.getType();
            List<Map<String, Object>> configList = gson.fromJson(reader, type);

            if (configList != null) {
                for (Map<String, Object> item : configList) {
                    String name = (String) item.get("name");
                    Boolean enabled = (Boolean) item.get("enabled");
                    if (name != null && enabled != null) {
                        enabledMap.put(name, enabled);
                        modOrder.add(name);
                    }
                }
            } else {
                updateConfigFromDirectory();
            }
        } catch (Exception e) {
            AppLog.warn(TAG, "mod config update failed; rebuilding from directory", e);
            updateConfigFromDirectory();
        }
    }

    private void updateConfigFromDirectory() {
        for (ModDescriptor descriptor : discoverMods()) {
            enabledMap.put(descriptor.id, true);
            modOrder.add(descriptor.id);
        }
        saveConfig();
    }

    private void saveConfig() {
        if (configFile == null) return;
        // Write to a sibling and rename, so a crash mid-write leaves the previous config intact
        // instead of a truncated file that resets every mod to enabled on the next read.
        File tmp = new File(configFile.getParentFile(), configFile.getName() + ".tmp");
        try (FileWriter writer = new FileWriter(tmp)) {
            List<Map<String, Object>> configList = new ArrayList<>();
            for (int i = 0; i < modOrder.size(); i++) {
                String modId = modOrder.get(i);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", modId);
                item.put("enabled", enabledMap.get(modId));
                item.put("order", i);
                configList.add(item);
            }
            gson.toJson(configList, writer);
        } catch (Exception ignored) {
            AppLog.warnOnce(TAG, "ModManager:433", "Ignored a failure at ModManager:433", ignored);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        try {
            java.nio.file.Files.move(tmp.toPath(), configFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "ModManager:443", "Could not replace the mod config", e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private void initFileObserver() {
        if (modsDir == null) return;
        modDirObserver = new FileObserver(modsDir.getAbsolutePath(),
                FileObserver.CREATE | FileObserver.DELETE | FileObserver.MOVED_FROM | FileObserver.MOVED_TO) {
            @Override
            public void onEvent(int event, String path) {
                synchronized (ModManager.this) {
                    invalidateDescriptorCache();
                }
                notifyModsChanged();
            }
        };
        modDirObserver.startWatching();
    }

    private void stopFileObserver() {
        if (modDirObserver != null) {
            modDirObserver.stopWatching();
            modDirObserver = null;
        }
    }

    public synchronized void deleteMod(String modId) {
        if (modsDir == null) return;

        File modDirectory = new File(modsDir, modId);
        boolean deleted = modDirectory.isDirectory() && deleteRecursively(modDirectory);

        if (deleted) {
            invalidateDescriptorCache();
            enabledMap.remove(modId);
            modOrder.remove(modId);
            saveConfig();
            notifyModsChanged();
        }
    }

    public synchronized void reorderMods(List<Mod> reorderedMods) {
        if (modsDir == null) return;

        modOrder.clear();
        for (Mod mod : reorderedMods) {
            modOrder.add(mod.getId());
        }
        saveConfig();
        notifyModsChanged();
    }

    private void notifyModsChanged() {
        modsChangedLiveData.postValue(null);
    }

    public MutableLiveData<Void> getModsChangedLiveData() {
        return modsChangedLiveData;
    }

    public synchronized void refreshMods() {
        invalidateDescriptorCache();
        notifyModsChanged();
    }

    public synchronized List<Mod> reloadMods() {
        invalidateDescriptorCache();
        return getMods();
    }

    private void invalidateDescriptorCache() {
        descriptorCacheDirty = true;
        descriptorCache = new ArrayList<>();
    }

    private void reconcileModsState() {
        boolean changed = migrateTopLevelSoMods();
        if (changed) invalidateDescriptorCache();
        changed |= syncConfigWithDiscoveredMods(discoverMods());
        if (changed) {
            saveConfig();
        }
    }

    private List<ModDescriptor> discoverMods() {
        if (!descriptorCacheDirty) return new ArrayList<>(descriptorCache);

        List<ModDescriptor> descriptors = new ArrayList<>();
        if (modsDir != null && modsDir.exists()) {
            File[] entries = modsDir.listFiles();
            if (entries != null) {
                Arrays.sort(entries, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                for (File entry : entries) {
                    if (!entry.isDirectory()) continue;
                    ModDescriptor descriptor = parseDirectoryMod(entry);
                    if (descriptor != null) descriptors.add(descriptor);
                }
            }
        }

        descriptorCache = descriptors;
        descriptorCacheDirty = false;
        return new ArrayList<>(descriptorCache);
    }

    private boolean migrateTopLevelSoMods() {
        if (modsDir == null || !modsDir.exists()) {
            return false;
        }

        File[] looseLibraries = modsDir.listFiles(file ->
                file.isFile() && file.getName().toLowerCase().endsWith(".so"));
        if (looseLibraries == null || looseLibraries.length == 0) {
            return false;
        }

        boolean changed = false;
        Arrays.sort(looseLibraries, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File looseLibrary : looseLibraries) {
            try {
                changed |= migrateLooseSoMod(looseLibrary);
            } catch (Exception e) {
                Log.e(TAG, "Failed to migrate loose mod library: " + looseLibrary.getAbsolutePath(), e);
            }
        }
        return changed;
    }

    private boolean migrateLooseSoMod(File looseLibrary) throws IOException {
        String fileName = looseLibrary.getName();
        String displayName = deriveDisplayNameFromLibrary(fileName);
        String targetId = buildTargetId(displayName, stripExtension(fileName));
        File targetDirectory = allocateModDirectory(targetId);
        File migratedLibrary = new File(targetDirectory, fileName);

        if (!targetDirectory.exists() && !targetDirectory.mkdirs()) {
            throw new IOException("Failed to create mod directory: " + targetDirectory.getAbsolutePath());
        }

        moveFile(looseLibrary, migratedLibrary);
        writeManifest(targetDirectory, displayName, fileName);
        migrateConfigId(fileName, targetDirectory.getName());
        return true;
    }

    private void migrateConfigId(String oldId, String newId) {
        if (oldId.equals(newId)) {
            return;
        }
        if (!enabledMap.containsKey(oldId) || enabledMap.containsKey(newId)) {
            return;
        }

        Boolean enabled = enabledMap.remove(oldId);
        if (enabled == null) {
            return;
        }
        enabledMap.put(newId, enabled);

        int orderIndex = modOrder.indexOf(oldId);
        if (orderIndex >= 0) {
            modOrder.set(orderIndex, newId);
        }
    }

    private File allocateModDirectory(String preferredId) {
        File targetDirectory = new File(modsDir, preferredId);
        if (!targetDirectory.exists()) {
            return targetDirectory;
        }

        int index = 1;
        while (true) {
            File candidate = new File(modsDir, preferredId + "_" + index);
            if (!candidate.exists()) {
                return candidate;
            }
            index++;
        }
    }

    private void moveFile(File source, File target) throws IOException {
        if (source.renameTo(target)) {
            return;
        }

        copyFile(source, target);
        if (!source.delete()) {
            throw new IOException("Failed to delete original file after migration: " + source.getAbsolutePath());
        }
    }

    private void writeManifest(File modDirectory, String displayName, String entryFileName) throws IOException {
        JsonObject manifest = new JsonObject();
        manifest.addProperty("type", PRELOAD_NATIVE_TYPE);
        manifest.addProperty("name", displayName);
        manifest.addProperty("entry", entryFileName);
        manifest.addProperty("author", DEFAULT_MOD_AUTHOR);
        manifest.addProperty("icon", DEFAULT_MOD_ICON);
        manifest.addProperty("version", DEFAULT_MOD_VERSION);

        File manifestFile = new File(modDirectory, MANIFEST_FILE_NAME);
        try (FileWriter writer = new FileWriter(manifestFile)) {
            manifestGson.toJson(manifest, writer);
        }
    }

    private void copyFile(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create directory: " + parent.getAbsolutePath());
        }

        try (FileInputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[COPY_BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
    }

    private ModDescriptor parseDirectoryMod(File modDirectory) {
        File manifestFile = new File(modDirectory, MANIFEST_FILE_NAME);
        if (!manifestFile.isFile()) {
            return null;
        }

        try (FileReader reader = new FileReader(manifestFile)) {
            JsonObject manifest = gson.fromJson(reader, JsonObject.class);
            if (manifest == null || !manifest.has("type") || !manifest.get("type").isJsonPrimitive()) {
                return null;
            }

            String type = manifest.get("type").getAsString();
            ModPackageFormat format = ModPackageFormat.fromManifestType(type);
            boolean declaredEngine = format != null && format.isEnginePackage();
            if (!PRELOAD_NATIVE_TYPE.equals(type) && !declaredEngine) {
                return null;
            }

            String entryPath = manifest.has("entry") && manifest.get("entry").isJsonPrimitive()
                    ? sanitizeEntryPath(manifest.get("entry").getAsString())
                    : null;
            if (entryPath == null) {
                Log.w(TAG, "Ignoring mod with invalid entry path: " + modDirectory.getAbsolutePath());
                return null;
            }

            // The entry point, not the manifest's type string, says which runtime owns the
            // package. Older engine packs ship type "preload-native" with a .universe entry, and
            // treating those as legacy libraries made them disappear from the Mods tab.
            ModPackageFormat entryFormat = ModPackageFormat.fromFileName(entryPath);
            boolean enginePackage = entryFormat != null && entryFormat.isEnginePackage();

            File entryFile = new File(modDirectory, entryPath);
            if (!entryFile.isFile()) {
                Log.w(TAG, "Ignoring mod with missing entry file: " + entryFile.getAbsolutePath());
                return null;
            }
            if (enginePackage) {
                // An engine package's entry is the archive itself, not a library: the Rust engine
                // validates and extracts it at run time. Discovery only checks the file is present
                // and named for the format the manifest claims, so a `.universe` directory whose
                // entry was renamed to `.singularity` is refused rather than listed.
                if (declaredEngine && entryFormat != format) {
                    Log.w(TAG, "Ignoring engine package that contradicts its manifest type: "
                            + entryFile.getAbsolutePath());
                    return null;
                }
                if (!ModPackageFormat.entryMatchesFormat(entryFormat, entryFile.getName())) {
                    Log.w(TAG, "Ignoring engine package with mismatched entry: "
                            + entryFile.getAbsolutePath());
                    return null;
                }
            } else if (!entryFile.getName().endsWith(".so")) {
                Log.w(TAG, "Ignoring mod with missing entry file: " + entryFile.getAbsolutePath());
                return null;
            }

            String displayName = manifest.has("name") && manifest.get("name").isJsonPrimitive()
                    ? manifest.get("name").getAsString()
                    : modDirectory.getName();
            if (displayName == null || displayName.trim().isEmpty()) {
                displayName = modDirectory.getName();
            }

            File configDir = new File(modDirectory, ModConfigManager.CONFIG_DIR_NAME);
            int configFileCount = modConfigManager.scanConfigFiles(modDirectory).size();
            File iconFile = resolveSafeIconFile(modDirectory, parseOptionalString(manifest, "icon", DEFAULT_MOD_ICON));
            String description = parseOptionalString(manifest, "description", null);

            // Item G12: a manifest can pin the SHA-256 of its entry library. When it does, the
            // hash is computed at discovery so the Mods tab can badge the row as verified and the
            // verifier can refuse to load a file that does not match what the author shipped.
            String declaredSha256 = parseOptionalString(manifest, "sha256", "");
            boolean verified = false;
            if (!declaredSha256.isEmpty() && org.chimeramc.client.core.mods.ModHash.isValidDigest(declaredSha256)) {
                verified = org.chimeramc.client.core.mods.ModHash.matches(entryFile, declaredSha256);
            }

            return new ModDescriptor(
                    modDirectory.getName(),
                    entryFile.getName(),
                    entryPath,
                    displayName,
                    parseMinecraftVersions(manifest),
                    parseOptionalString(manifest, "author", DEFAULT_MOD_AUTHOR),
                    parseOptionalString(manifest, "version", DEFAULT_MOD_VERSION),
                    iconFile == null ? null : iconFile.getAbsolutePath(),
                    manifestFile.getAbsolutePath(),
                    description,
                    modDirectory,
                    configDir,
                    configFileCount,
                    declaredSha256,
                    verified
            );
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse mod manifest: " + manifestFile.getAbsolutePath(), e);
            return null;
        }
    }

    private List<String> parseMinecraftVersions(JsonObject manifest) {
        List<String> versions = new ArrayList<>();
        if (manifest == null || !manifest.has(MINECRAFT_VERSIONS_FIELD)) {
            return versions;
        }

        JsonElement value = manifest.get(MINECRAFT_VERSIONS_FIELD);
        if (value == null || value.isJsonNull()) {
            return versions;
        }

        if (value.isJsonArray()) {
            JsonArray array = value.getAsJsonArray();
            for (JsonElement element : array) {
                addMinecraftVersionPattern(versions, element);
            }
            return versions;
        }

        addMinecraftVersionPattern(versions, value);
        return versions;
    }

    private String parseOptionalString(JsonObject manifest, String fieldName, String fallback) {
        if (manifest == null || !manifest.has(fieldName)) {
            return fallback;
        }

        JsonElement value = manifest.get(fieldName);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return fallback;
        }

        try {
            String text = value.getAsString();
            if (text == null || text.trim().isEmpty()) {
                return fallback;
            }
            return text.trim();
        } catch (UnsupportedOperationException | IllegalStateException ignored) {
            AppLog.warn(TAG, "json value is not a string; using fallback", ignored);
            return fallback;
        }
    }

    private void addMinecraftVersionPattern(List<String> versions, JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return;
        }

        try {
            String pattern = element.getAsString();
            if (pattern != null && !pattern.trim().isEmpty()) {
                versions.add(pattern.trim());
            }
        } catch (UnsupportedOperationException | IllegalStateException ignored) {
            AppLog.warnOnce(TAG, "ModManager:786", "Ignored a failure at ModManager:786", ignored);
        }
    }

    private boolean syncConfigWithDiscoveredMods(List<ModDescriptor> descriptors) {
        Map<String, ModDescriptor> discoveredMap = new LinkedHashMap<>();
        for (ModDescriptor descriptor : descriptors) {
            discoveredMap.put(descriptor.id, descriptor);
        }

        boolean changed = false;
        for (ModDescriptor descriptor : descriptors) {
            if (enabledMap.containsKey(descriptor.id)) {
                continue;
            }

            enabledMap.put(descriptor.id, true);
            modOrder.add(descriptor.id);
            changed = true;
        }

        List<String> staleKeys = new ArrayList<>();
        for (String configKey : enabledMap.keySet()) {
            if (!discoveredMap.containsKey(configKey)) {
                staleKeys.add(configKey);
            }
        }
        for (String staleKey : staleKeys) {
            enabledMap.remove(staleKey);
            changed = true;
        }

        List<String> normalizedOrder = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String modId : modOrder) {
            if (discoveredMap.containsKey(modId) && seen.add(modId)) {
                normalizedOrder.add(modId);
            } else {
                changed = true;
            }
        }
        for (ModDescriptor descriptor : descriptors) {
            if (seen.add(descriptor.id)) {
                normalizedOrder.add(descriptor.id);
                changed = true;
            }
        }

        if (!normalizedOrder.equals(modOrder)) {
            modOrder.clear();
            modOrder.addAll(normalizedOrder);
            changed = true;
        }

        return changed;
    }

    private boolean deleteRecursively(File file) {
        if (!file.exists()) {
            return true;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursively(child)) {
                        return false;
                    }
                }
            }
        }
        return file.delete();
    }

    private String sanitizeEntryPath(String entryPath) {
        if (entryPath == null) {
            return null;
        }

        String normalized = entryPath.trim().replace('\\', '/');
        if (normalized.isEmpty() || normalized.startsWith("/")) {
            return null;
        }

        String[] parts = normalized.split("/");
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return null;
            }
        }

        return normalized;
    }

    private File resolveSafeIconFile(File modDirectory, String iconPath) {
        String safePath = sanitizeEntryPath(iconPath);
        if (safePath == null) {
            return null;
        }

        File iconFile = new File(modDirectory, safePath);
        try {
            String modRoot = modDirectory.getCanonicalPath();
            String iconCanonicalPath = iconFile.getCanonicalPath();
            if (!iconCanonicalPath.equals(modRoot) && !iconCanonicalPath.startsWith(modRoot + File.separator)) {
                return null;
            }
        } catch (IOException e) {
            AppLog.warn(TAG, "could not canonicalize mod icon path; rejecting icon", e);
            return null;
        }

        if (!iconFile.isFile() || !isSupportedIconFile(iconFile)) {
            return null;
        }
        return iconFile;
    }

    private boolean isSupportedIconFile(File iconFile) {
        String name = iconFile.getName().toLowerCase();
        return name.endsWith(".png")
                || name.endsWith(".jpg")
                || name.endsWith(".jpeg")
                || name.endsWith(".webp");
    }

    private String deriveDisplayNameFromLibrary(String fileName) {
        String baseName = stripExtension(fileName);
        if (baseName.startsWith("lib") && baseName.length() > 3) {
            baseName = baseName.substring(3);
        }
        return baseName.isEmpty() ? "mod" : baseName;
    }

    private String buildTargetId(String preferredName, String fallbackName) {
        String candidate = sanitizeDirectoryName(preferredName);
        if (!candidate.isEmpty()) {
            return candidate;
        }

        candidate = sanitizeDirectoryName(fallbackName);
        if (!candidate.isEmpty()) {
            return candidate;
        }

        return "mod_" + System.currentTimeMillis();
    }

    private String sanitizeDirectoryName(String value) {
        if (value == null) {
            return "";
        }

        String sanitized = value.trim()
                .replace('/', '_')
                .replace('\\', '_')
                .replace(':', '_')
                .replace('*', '_')
                .replace('?', '_')
                .replace('"', '_')
                .replace('<', '_')
                .replace('>', '_')
                .replace('|', '_');

        while (sanitized.endsWith(".")) {
            sanitized = sanitized.substring(0, sanitized.length() - 1);
        }
        return sanitized.trim();
    }

    private String stripExtension(String fileName) {
        if (fileName == null) {
            return "";
        }

        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex <= 0) {
            return fileName;
        }
        return fileName.substring(0, dotIndex);
    }
}
