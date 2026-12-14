package org.chimeramc.client.core.berry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The parts of a staged {@code manifest.json} the launcher decides with.
 *
 * <p>Only the fields the gate needs are read: the capability list, the entry name, and the payload
 * identity ({@code source_sha256} when the signer wrote one, the payload hash otherwise). Parsing
 * lives here rather than in the screen so a malformed manifest has one answer instead of two.
 */
public final class BerryScriptManifest {

    public final String name;
    public final String version;
    public final String author;
    public final String entry;
    public final List<String> capabilities;
    /** The identity an approval is bound to; never the name alone, or an update inherits it. */
    public final String payloadId;

    private BerryScriptManifest(String name, String version, String author, String entry,
            List<String> capabilities, String payloadId) {
        this.name = name;
        this.version = version;
        this.author = author;
        this.entry = entry;
        this.capabilities = Collections.unmodifiableList(new ArrayList<>(capabilities));
        this.payloadId = payloadId;
    }

    /**
     * @param json the manifest text
     * @param fallbackPayloadId the hash of the files on disk, used when the manifest carries no
     *     {@code source_sha256} (a dev-mode script)
     * @throws IllegalArgumentException when the text is not an object or the capability list is not
     *     a list of strings
     */
    public static BerryScriptManifest parse(String json, String fallbackPayloadId) {
        JSONObject object;
        try {
            object = new JSONObject(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("manifest is not valid JSON");
        }
        List<String> capabilities = new ArrayList<>();
        JSONArray array = object.optJSONArray("capabilities");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                Object value = array.opt(i);
                if (!(value instanceof String)) {
                    throw new IllegalArgumentException("capabilities must be strings");
                }
                capabilities.add((String) value);
            }
        }
        String sourceHash = object.optString("source_sha256", "").trim();
        return new BerryScriptManifest(
                object.optString("name", ""),
                object.optString("version", ""),
                object.optString("author", ""),
                object.optString("entry", ""),
                capabilities,
                sourceHash.isEmpty() ? fallbackPayloadId : sourceHash);
    }
}
