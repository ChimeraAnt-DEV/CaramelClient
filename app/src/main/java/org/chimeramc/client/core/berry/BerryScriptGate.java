package org.chimeramc.client.core.berry;

import org.chimeramc.client.util.AppLog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;

/**
 * The staging gate: the one place the launcher can refuse a script.
 *
 * <p>BerryAPI's loader grants whatever the manifest declares, so the decision has to happen before
 * the game starts. This class reads the staged manifest, asks {@link BerryCapabilityPolicy}, and —
 * when the answer is no — moves the script out of the script directory into {@code refused/}, so
 * the host is pointed at an empty directory and never loads it. The reason is written beside it for
 * the Scripts screen, because a refusal the player cannot read is indistinguishable from a bug.
 *
 * <p>"First party" is decided by bytes, not by a name: the launcher writes the hash of the payload
 * it shipped to {@code berry/shipped.sha256}, and a staged payload that still matches is ours. An
 * edited or dropped-in script fails that comparison and needs approval, which is the point.
 */
public final class BerryScriptGate {

    private static final String TAG = "BerryScriptGate";

    public static final String MANIFEST = "manifest.json";
    public static final String SHIPPED_HASH = "shipped.sha256";
    public static final String REFUSED_DIR = "refused";
    public static final String REASON_FILE = "refusal.txt";

    private BerryScriptGate() {
    }

    /** What the gate decided, and what it moved. */
    public static final class Outcome {
        public final boolean allowed;
        public final boolean firstParty;
        public final BerryCapabilityPolicy.Result policy;
        public final BerryScriptManifest manifest;
        public final String reason;
        public final File refusedTo;

        Outcome(boolean allowed, boolean firstParty, BerryCapabilityPolicy.Result policy,
                BerryScriptManifest manifest, String reason, File refusedTo) {
            this.allowed = allowed;
            this.firstParty = firstParty;
            this.policy = policy;
            this.manifest = manifest;
            this.reason = reason;
            this.refusedTo = refusedTo;
        }

        /** True when the gate had nothing to decide: no manifest staged. */
        public boolean noScript() {
            return manifest == null && allowed;
        }
    }

    /**
     * Decides whether the staged script may run, and moves it out of the way when it may not.
     *
     * <p>Callers pass the script directory the game is about to be pointed at, so a refusal is
     * already in effect by the time the config is built. The refusal is idempotent: a second call
     * with nothing staged returns {@link Outcome#noScript()}.
     *
     * @param approved the capabilities approved for this exact payload id, or an empty set
     */
    public static Outcome enforce(File scriptsDir, boolean debugBuild, Set<String> approved) {
        File manifestFile = new File(scriptsDir, MANIFEST);
        if (!manifestFile.isFile()) {
            return new Outcome(true, false, null, null, "", null);
        }
        String manifestText;
        try {
            manifestText = new String(Files.readAllBytes(manifestFile.toPath()),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            return new Outcome(true, false, null, null, "", null);
        }
        String payloadHash = payloadHash(scriptsDir, manifestText);
        BerryScriptManifest manifest;
        try {
            manifest = BerryScriptManifest.parse(manifestText, payloadHash);
        } catch (IllegalArgumentException e) {
            // The loader refuses an unreadable manifest anyway; leave it so its own error is the
            // one the player sees, rather than a launcher refusal that hides the real reason.
            return new Outcome(true, false, null, null, e.getMessage(), null);
        }
        boolean firstParty = !payloadHash.isEmpty()
                && payloadHash.equals(shippedHash(scriptsDir));
        BerryCapabilityPolicy.Result policy =
                BerryCapabilityPolicy.evaluate(firstParty, manifest.capabilities, approved);
        if (debugBuild) {
            // The loader runs in dev_mode here and skips the signature and the source hash, so a
            // refusal would be theatre: anything could edit the script and restart. Say so instead
            // of pretending the gate is a boundary in a build that is not one.
            return new Outcome(true, firstParty, policy, manifest,
                    "Debug build: the loader skips the signature and the source hash, so this gate "
                            + "does not enforce approval here.", null);
        }
        if (policy.allowed) {
            return new Outcome(true, firstParty, policy, manifest, policy.reason(), null);
        }
        File refusedTo = new File(scriptsDir, REFUSED_DIR + "/" + stamp());
        return new Outcome(false, firstParty, policy, manifest, policy.reason(),
                move(scriptsDir, refusedTo, manifest, policy.reason()));
    }

    /**
     * sha256 of the manifest bytes followed by the entry's bytes.
     *
     * <p>Both files are hashed because a manifest alone would let a script keep its approval while
     * its code changed under it — the one thing an approval must not survive.
     */
    public static String payloadHash(File scriptsDir, String manifestText) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(manifestText.getBytes(StandardCharsets.UTF_8));
            String entry = entryOf(manifestText);
            File entryFile = new File(scriptsDir, entry);
            if (!entry.isEmpty() && entryFile.isFile()) {
                digest.update(Files.readAllBytes(entryFile.toPath()));
            }
            return hex(digest.digest());
        } catch (Exception e) {
            return "";
        }
    }

    /** The entry file named by the manifest, or empty when the manifest does not parse. */
    public static String entryOf(String manifestText) {
        try {
            return new org.json.JSONObject(manifestText).optString("entry", "");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Whether the bundled assets may replace what is staged.
     *
     * <p>Only when nothing is staged, or when the staged payload is byte-identical to the one this
     * build shipped (a stale copy from an older APK). Anything else is a dropped-in script or a
     * local edit, and an update that overwrote it would delete the player's work on every launch.
     */
    public static boolean mayReplaceStaged(File scriptsDir) {
        if (!new File(scriptsDir, MANIFEST).isFile()) return true;
        String current = stagedPayloadHash(scriptsDir);
        return current.isEmpty() || current.equals(shippedHash(scriptsDir));
    }

    /** The hash this build wrote after copying its own assets, or empty when it never did. */
    public static String shippedHash(File scriptsDir) {
        File file = new File(scriptsDir, SHIPPED_HASH);
        if (!file.isFile()) return "";
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Whether what is staged is byte-identical to what this build shipped.
     *
     * <p>Both hashes must be present: with nothing staged and no marker the two empty strings are
     * equal, and calling that first party would show a stranger's script as the client's own.
     */
    public static boolean isFirstParty(File scriptsDir) {
        String staged = stagedPayloadHash(scriptsDir);
        return !staged.isEmpty() && staged.equals(shippedHash(scriptsDir));
    }

    /** The hash of the payload staged right now, or empty when nothing is staged. */
    public static String stagedPayloadHash(File scriptsDir) {
        File manifest = new File(scriptsDir, MANIFEST);
        if (!manifest.isFile()) return "";
        try {
            return payloadHash(scriptsDir, new String(Files.readAllBytes(manifest.toPath()),
                    StandardCharsets.UTF_8));
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * The staged manifest and its payload id, without deciding anything.
     *
     * <p>The Scripts screen and {@code ModManager} need the payload id to look up approvals before
     * calling {@link #enforce}, so the parse has to be available on its own.
     */
    public static BerryScriptManifest peek(File scriptsDir) {
        BerryScriptManifest staged = readManifest(scriptsDir);
        if (staged != null) return staged;
        // A refusal moves the script out of the way, so without this the screen would show an empty
        // directory and the player could never approve the script the gate just refused.
        File refused = newestRefused(scriptsDir);
        return refused == null ? null : readManifest(refused);
    }

    /**
     * Puts the newest refused script back when its capabilities are all approved now.
     *
     * <p>Refusing is a staging decision, not a delete: the payload waits in {@code refused/} for the
     * approval that would let it run. Nothing is restored over a script that is staged again, so an
     * approval can never resurrect a payload the player has since replaced.
     *
     * @return the directory the script came back from, or null when nothing was restored.
     */
    public static File restoreApproved(File scriptsDir, Set<String> approved) {
        File from = newestRefused(scriptsDir);
        if (from == null) return null;
        BerryScriptManifest manifest = readManifest(from);
        if (manifest == null) return null;
        if (new File(scriptsDir, MANIFEST).exists()) return null;
        if (!BerryCapabilityPolicy.evaluate(false, manifest.capabilities, approved).allowed) {
            return null;
        }
        try {
            Files.move(new File(from, MANIFEST).toPath(), new File(scriptsDir, MANIFEST).toPath());
            File entry = new File(from, manifest.entry);
            if (!manifest.entry.isEmpty() && entry.isFile()) {
                Files.move(entry.toPath(), new File(scriptsDir, manifest.entry).toPath());
            }
            return from;
        } catch (IOException e) {
            AppLog.warnOnce(TAG, "berry:restore", "Could not restore the refused script", e);
            return null;
        }
    }

    private static BerryScriptManifest readManifest(File dir) {
        File manifest = new File(dir, MANIFEST);
        if (!manifest.isFile()) return null;
        try {
            String text = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
            return BerryScriptManifest.parse(text, payloadHash(dir, text));
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    /** The most recent refusal directory, or null when nothing was ever refused. */
    private static File newestRefused(File scriptsDir) {
        File[] dirs = new File(scriptsDir, REFUSED_DIR).listFiles(File::isDirectory);
        if (dirs == null || dirs.length == 0) return null;
        File newest = dirs[0];
        for (File dir : dirs) {
            if (dir.lastModified() > newest.lastModified()) newest = dir;
        }
        return newest;
    }

    /** Records the payload this build shipped, so the next launch can tell ours from a stranger. */
    public static void recordShipped(File scriptsDir) {
        File manifest = new File(scriptsDir, MANIFEST);
        if (!manifest.isFile()) return;
        try {
            String text = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
            Files.write(new File(scriptsDir, SHIPPED_HASH).toPath(),
                    payloadHash(scriptsDir, text).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // A missing marker only means "not provably ours", which asks for approval, not a
            // refusal; but it is still worth a line, because it also means an update will not be
            // able to replace the file it just copied.
            AppLog.warnOnce(TAG, "berry:shipped", "Could not record the shipped script hash", e);
        }
    }

    /** The refusal note for the Scripts screen, or empty when the last run was not refused. */
    public static String lastRefusal(File scriptsDir) {
        File newest = newestRefused(scriptsDir);
        if (newest == null) return "";
        File reason = new File(newest, REASON_FILE);
        try {
            return reason.isFile()
                    ? new String(Files.readAllBytes(reason.toPath()), StandardCharsets.UTF_8).trim()
                    : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static File move(File scriptsDir, File refusedTo, BerryScriptManifest manifest,
            String reason) {
        try {
            if (!refusedTo.isDirectory() && !refusedTo.mkdirs()) return null;
            Files.write(new File(refusedTo, REASON_FILE).toPath(),
                    reason.getBytes(StandardCharsets.UTF_8));
            Files.move(new File(scriptsDir, MANIFEST).toPath(),
                    new File(refusedTo, MANIFEST).toPath());
            File entry = new File(scriptsDir, manifest.entry);
            if (!manifest.entry.isEmpty() && entry.isFile()) {
                Files.move(entry.toPath(), new File(refusedTo, manifest.entry).toPath());
            }
            return refusedTo;
        } catch (IOException e) {
            return null;
        }
    }

    private static String stamp() {
        return String.format(Locale.US, "%d", System.currentTimeMillis());
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }
}
