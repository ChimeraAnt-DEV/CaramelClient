package org.chimeramc.client.core.berry;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The approvals a player has given, bound to one script payload.
 *
 * <p>The key is {@code sha256(name + "\n" + payloadId)}, where the payload id is the manifest's
 * {@code source_sha256} (or the on-disk hash for a dev script). Keying on the name alone would let
 * an update inherit an approval for capabilities the previous version never asked for, which is
 * exactly the mistake this store exists to prevent.
 */
public final class BerryScriptApproval {

    private static final String PREFS = "caramel_berry_approvals";

    private BerryScriptApproval() {
    }

    /** The capabilities approved for this exact payload; empty when nothing was approved. */
    public static Set<String> approved(Context context, String name, String payloadId) {
        String stored = prefs(context).getString(key(name, payloadId), "");
        if (stored == null || stored.isEmpty()) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<>();
        for (String part : stored.split(",")) {
            String kind = part.trim();
            if (!kind.isEmpty()) out.add(kind);
        }
        return out;
    }

    /** Records an approval. Merges with what is already there so one toggle does not revoke another. */
    public static void approve(Context context, String name, String payloadId, Set<String> kinds) {
        if (kinds == null || kinds.isEmpty()) return;
        Set<String> merged = new LinkedHashSet<>(approved(context, name, payloadId));
        merged.addAll(kinds);
        prefs(context).edit().putString(key(name, payloadId), String.join(",", merged)).apply();
    }

    /** Withdraws every approval for this payload. */
    public static void revoke(Context context, String name, String payloadId) {
        prefs(context).edit().remove(key(name, payloadId)).apply();
    }

    /** A stable key for one payload, also used as the refusal log's script id. */
    public static String key(String name, String payloadId) {
        String identity = (name == null ? "" : name) + "\n" + (payloadId == null ? "" : payloadId);
        return BerryScriptGate.hex(sha256(identity));
    }

    private static byte[] sha256(String text) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            return text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Debug label for the store, so a log line can name the payload without dumping the hash. */
    public static String shortId(String payloadId) {
        if (payloadId == null || payloadId.isEmpty()) return "none";
        return payloadId.substring(0, Math.min(12, payloadId.length())).toLowerCase(Locale.US);
    }
}
