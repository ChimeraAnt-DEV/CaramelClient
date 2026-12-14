package org.chimeramc.client.ui.activities;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import org.chimeramc.client.BuildConfig;
import org.chimeramc.client.R;
import org.chimeramc.client.core.berry.BerryCapabilityPolicy;
import org.chimeramc.client.core.berry.BerryScriptApproval;
import org.chimeramc.client.core.berry.BerryScriptGate;
import org.chimeramc.client.core.berry.BerryScriptManifest;
import org.chimeramc.client.preloader.BerryApi;
import org.chimeramc.client.util.LocalFileOpener;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The BerryAPI script panel for one instance: what is staged, whether the game loaded it, and the
 * last lines of the runtime log.
 *
 * <p>The script host runs inside the game process, so this screen only reads the files that process
 * left behind ({@code berry/scripts}, {@code berry/data}, {@code berry/native.log}). It therefore
 * works with the game closed and never claims a load that did not happen: the status comes from the
 * last {@code BerryClient attached (script: ...)} line, not from the presence of a marker alone.
 */
public class BerryScriptsActivity extends BaseActivity {

    public static final String EXTRA_INSTANCE_FILES_DIR =
            "org.chimeramc.client.extra.BERRY_INSTANCE_FILES_DIR";

    private static final int LOG_TAIL_LINES = 40;

    private File berryDir;
    private File scriptsDir;
    private File dataDir;
    private TextView infoView;
    private TextView statusView;
    private TextView approvalView;
    private LinearLayout approvalColumn;
    private TextView logView;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String extra = getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_INSTANCE_FILES_DIR);
        File instanceRoot = extra == null || extra.isEmpty() ? getFilesDir() : new File(extra);
        berryDir = new File(instanceRoot, "berry");
        scriptsDir = new File(berryDir, "scripts");
        dataDir = new File(berryDir, "data");
        setContentView(buildUi());
        refresh();
    }

    private ScrollView buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        column.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(R.string.caramel_scripts_title);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        column.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.caramel_scripts_sub);
        sub.setTextSize(14);
        sub.setPadding(0, dp(4), 0, dp(14));
        column.addView(sub);

        infoView = new TextView(this);
        infoView.setTextSize(14);
        column.addView(infoView);

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setPadding(0, dp(12), 0, dp(12));
        column.addView(statusView);

        approvalView = new TextView(this);
        approvalView.setTextSize(13);
        column.addView(approvalView);

        approvalColumn = new LinearLayout(this);
        approvalColumn.setOrientation(LinearLayout.VERTICAL);
        column.addView(approvalColumn);

        HorizontalScrollView buttons = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(R.string.caramel_scripts_reload, v -> reload()));
        row.addView(button(R.string.caramel_scripts_refresh, v -> refresh()));
        row.addView(button(R.string.caramel_scripts_open_folder, v -> openFolder()));
        row.addView(button(R.string.caramel_scripts_close, v -> finish()));
        buttons.addView(row);
        column.addView(buttons);

        TextView logTitle = new TextView(this);
        logTitle.setText(R.string.caramel_scripts_log);
        logTitle.setTextSize(14);
        logTitle.setTypeface(Typeface.DEFAULT_BOLD);
        logTitle.setPadding(0, dp(18), 0, dp(6));
        column.addView(logTitle);

        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(11);
        logView.setTextIsSelectable(true);
        column.addView(logView);

        scroll.addView(column, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private Button button(int textRes, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(textRes);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void refresh() {
        File manifest = new File(scriptsDir, "manifest.json");
        if (!manifest.isFile()) {
            infoView.setText(BerryScriptGate.peek(scriptsDir) == null
                    ? R.string.caramel_scripts_none : R.string.caramel_scripts_held_refused);
            statusView.setText(R.string.caramel_scripts_status_not_loaded);
            logView.setText(R.string.caramel_scripts_no_log);
            renderApproval();
            return;
        }

        Map<String, String> live = parseStatus(BerryApi.scriptStatus());
        boolean liveLoaded = "1".equals(live.get("loaded"));
        boolean liveSuspended = "1".equals(live.get("suspended"));
        String liveError = live.getOrDefault("error", "");
        // The launcher process always has the library auto-attached with no script, so an all-zero
        // status there is not the game's host. Only a loaded/advanced host overrides the log.
        boolean liveUsable = liveLoaded || !"0".equals(live.getOrDefault("ticks", "0"));

        String name = "";
        try {
            JSONObject json = new JSONObject(read(manifest));
            name = liveUsable ? live.getOrDefault("name", json.optString("name"))
                    : json.optString("name");
            infoView.setText(getString(R.string.caramel_scripts_info,
                    name,
                    liveUsable ? live.getOrDefault("version", json.optString("version"))
                            : json.optString("version"),
                    json.optString("author"),
                    json.optString("entry"),
                    capabilities(json.optJSONArray("capabilities"))));
        } catch (Exception e) {
            infoView.setText(getString(R.string.caramel_scripts_invalid_manifest, e.getMessage()));
        }

        File data = scriptDataDir(name);
        File marker = data == null ? null : new File(data, "marker.txt");
        File ticks = data == null ? null : new File(data, "ticks.txt");
        File log = new File(berryDir, "native.log");
        String logText = log.isFile() ? read(log) : "";

        // The live ABI is authoritative while the host is attached; the log is the fallback for a
        // closed game, where no native host exists to ask.
        boolean loaded;
        boolean failed;
        if (liveUsable) {
            loaded = liveLoaded;
            failed = !liveError.isEmpty();
        } else {
            int loadedAt = logText.lastIndexOf("BerryClient attached (script: loaded)");
            int noneAt = logText.lastIndexOf("BerryClient attached (script: none)");
            int failAt = logText.lastIndexOf("load failed:");
            failed = failAt > Math.max(loadedAt, noneAt);
            loaded = !failed && (loadedAt > noneAt
                    || (loadedAt < 0 && noneAt < 0 && marker != null && marker.isFile()));
        }

        StringBuilder status = new StringBuilder();
        if (liveSuspended) {
            status.append(getString(R.string.caramel_scripts_status_suspended));
        } else {
            status.append(getString(loaded ? R.string.caramel_scripts_status_loaded
                    : R.string.caramel_scripts_status_not_loaded));
        }
        if (marker != null && marker.isFile()) {
            status.append('\n').append(getString(R.string.caramel_scripts_marker,
                    read(marker).trim(), formatTime(marker.lastModified())));
        }
        if (liveUsable && live.containsKey("ticks")) {
            status.append('\n').append(getString(R.string.caramel_scripts_ticks, live.get("ticks")));
        } else if (ticks != null && ticks.isFile()) {
            status.append('\n').append(getString(R.string.caramel_scripts_ticks, read(ticks).trim()));
        }
        if (liveUsable && live.containsKey("frames")) {
            status.append('\n').append(getString(R.string.caramel_scripts_frames, live.get("frames")));
        }
        if (liveUsable && !liveError.isEmpty()) {
            status.append('\n').append(getString(R.string.caramel_scripts_status_error, liveError));
        }
        statusView.setText(status);

        logView.setText(logText.isEmpty() ? getString(R.string.caramel_scripts_no_log)
                : tail(logText, LOG_TAIL_LINES));
        renderApproval();
    }

    /**
     * Requests a reload in a debug build by changing the entry's bytes: the loader's revision is a
     * hash of the manifest and source, so touching the mtime alone is not a reload. A release build
     * refuses, because an edited signed script fails its source hash by design.
     */
    private void reload() {
        if (!BuildConfig.DEBUG) {
            org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this, R.string.caramel_scripts_reload_release);
            return;
        }
        File script = new File(scriptsDir, "main.luau");
        if (!script.isFile()) {
            org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this, R.string.caramel_scripts_none);
            return;
        }
        try (FileWriter writer = new FileWriter(script, true)) {
            writer.write("\n-- dev reload " + System.currentTimeMillis() + "\n");
        } catch (IOException e) {
            org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this, e.getMessage(), true);
            return;
        }
        // The host accepts the new revision on its next tick; the call also reports whether the
        // check ran now (game attached) or will run later.
        boolean accepted = BerryApi.scriptReload();
        org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this,
                accepted ? R.string.caramel_scripts_reloaded : R.string.caramel_scripts_reload_requested);
        refresh();
    }

    private void openFolder() {
        scriptsDir.mkdirs();
        if (!LocalFileOpener.openFolder(this, scriptsDir)) {
            org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this, R.string.caramel_open_folder_failed);
        }
    }

    /** Parses the bridge's `key=value` lines; empty when the library is absent. */
    private static Map<String, String> parseStatus(String text) {
        Map<String, String> out = new HashMap<>();
        if (text == null || text.isEmpty()) return out;
        for (String line : text.split("\n", -1)) {
            int eq = line.indexOf('=');
            if (eq > 0) out.put(line.substring(0, eq), line.substring(eq + 1));
        }
        return out;
    }

    /**
     * Shows what the script asks for and whether this build will let it run.
     *
     * <p>The gate is a staging refusal, not a sandbox: BerryAPI grants what the manifest declares,
     * so the launcher's only honest lever is to keep an unapproved script out of the directory the
     * host reads. The wording says that, because a padlock over a script that would run anyway is
     * worse than no padlock.
     */
    private void renderApproval() {
        approvalColumn.removeAllViews();
        BerryScriptManifest manifest = BerryScriptGate.peek(scriptsDir);
        if (manifest == null) {
            approvalView.setText("");
            return;
        }
        boolean firstParty = BerryScriptGate.isFirstParty(scriptsDir);
        Set<String> approved = BerryScriptApproval.approved(this, manifest.name,
                manifest.payloadId);
        BerryCapabilityPolicy.Result result = BerryCapabilityPolicy.evaluate(
                firstParty, manifest.capabilities, approved);

        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.caramel_scripts_capabilities_title)).append('\n');
        for (String kind : result.declared) {
            boolean isApproved = firstParty || approved.contains(kind);
            text.append(isApproved ? "\u2713 " : "\u2022 ").append(kind).append(" — ")
                    .append(BerryCapabilityPolicy.describe(kind)).append('\n');
        }
        text.append('\n').append(result.reason()).append('\n');
        if (!firstParty) {
            text.append(getString(R.string.caramel_scripts_capabilities_scope)).append('\n');
        }
        String refusal = BerryScriptGate.lastRefusal(scriptsDir);
        if (!refusal.isEmpty()) {
            text.append(getString(R.string.caramel_scripts_refused, refusal));
        }
        approvalView.setText(text.toString());

        if (!firstParty && !result.pending.isEmpty()) {
            Button approve = new Button(this);
            approve.setText(getString(R.string.caramel_scripts_approve, result.pending.size()));
            approve.setOnClickListener(v -> {
                BerryScriptApproval.approve(this, manifest.name, manifest.payloadId,
                        new LinkedHashSet<>(manifest.capabilities.stream()
                                .map(BerryCapabilityPolicy::kindOf)
                                .collect(java.util.stream.Collectors.toList())));
                // A refused script sits in refused/; approval is what brings it back, so the
                // screen must not leave it there until the next launch.
                BerryScriptGate.restoreApproved(scriptsDir,
                        BerryScriptApproval.approved(this, manifest.name, manifest.payloadId));
                org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus.post(this,
                        R.string.caramel_scripts_approved);
                refresh();
            });
            approvalColumn.addView(approve);
        }
        if (!approved.isEmpty()) {
            Button revoke = new Button(this);
            revoke.setText(R.string.caramel_scripts_revoke);
            revoke.setOnClickListener(v -> {
                BerryScriptApproval.revoke(this, manifest.name, manifest.payloadId);
                refresh();
            });
            approvalColumn.addView(revoke);
        }
    }

    private static String capabilities(JSONArray caps) {
        if (caps == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < caps.length(); i++) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(caps.optString(i));
        }
        return sb.toString();
    }

    /** The same directory name the client derives: the first 32 hex characters of sha256(name). */
    private File scriptDataDir(String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(name.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) hex.append(String.format(Locale.US, "%02x", digest[i]));
            return new File(dataDir, hex.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatTime(long millis) {
        return DateFormat.format("HH:mm:ss", millis).toString();
    }

    private static String tail(String text, int lines) {
        String[] all = text.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, all.length - lines); i < all.length; i++) {
            sb.append(all[i]).append('\n');
        }
        return sb.toString();
    }

    private static String read(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int off = 0;
            int n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) {
                off += n;
            }
            return new String(data, 0, off, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
