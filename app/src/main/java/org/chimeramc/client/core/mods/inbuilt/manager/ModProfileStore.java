package org.chimeramc.client.core.mods.inbuilt.manager;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The mod profiles of one instance: named sets of enabled modules.
 *
 * <p>The in-game Mod Menu's Profiles column used to be three hardcoded names that changed a local
 * integer and nothing else, so every instance showed "Default" and picking "PvP" did nothing. A
 * profile here is what the column claims: a saved set of enabled modules, stored per instance and
 * applied to the instance's modules when it is picked.
 */
public final class ModProfileStore {

    private static final String PREFS_NAME = "mod_profiles";
    private static final String KEY_PROFILES = "profiles";
    private static final String KEY_ACTIVE = "active";
    /** The profile every instance starts with; it holds whatever the modules were before any save. */
    public static final String DEFAULT_PROFILE = "Default";

    private final SharedPreferences prefs;
    private final String instanceId;

    public ModProfileStore(Context context, String instanceId) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.instanceId = instanceId == null ? "" : instanceId;
    }

    /** The profiles saved for this instance, in the order they were created. */
    public List<String> names() {
        JSONObject all = read();
        JSONObject mine = all.optJSONObject(instanceId);
        List<String> out = new ArrayList<>();
        if (mine != null) {
            for (java.util.Iterator<String> it = mine.keys(); it.hasNext(); ) {
                out.add(it.next());
            }
        }
        if (out.isEmpty()) out.add(DEFAULT_PROFILE);
        return out;
    }

    /** The active profile's name; {@link #DEFAULT_PROFILE} when none was picked yet. */
    public String active() {
        String name = prefs.getString(KEY_ACTIVE + "." + instanceId, "");
        return name == null || name.isEmpty() ? DEFAULT_PROFILE : name;
    }

    /** The index of {@link #active()} in {@link #names()}, or 0 when it is not there. */
    public int activeIndex() {
        int index = names().indexOf(active());
        return index < 0 ? 0 : index;
    }

    /** Records that {@code name} is the profile this instance runs. */
    public void setActive(String name) {
        prefs.edit().putString(KEY_ACTIVE + "." + instanceId, name == null ? "" : name).apply();
    }

    /** The modules {@code name} enables; empty for a profile that does not exist. */
    public Set<String> enabledKeys(String name) {
        JSONObject all = read();
        JSONObject mine = all.optJSONObject(instanceId);
        JSONArray keys = mine == null ? null : mine.optJSONArray(name);
        Set<String> out = new LinkedHashSet<>();
        if (keys == null) return out;
        for (int i = 0; i < keys.length(); i++) {
            String key = keys.optString(i, "");
            if (!key.isEmpty()) out.add(key);
        }
        return out;
    }

    /**
     * Saves {@code enabledKeys} as {@code name}, replacing any profile of that name, and makes it the
     * active profile.
     */
    public void save(String name, Collection<String> enabledKeys) {
        if (name == null || name.trim().isEmpty()) return;
        JSONObject all = read();
        JSONObject mine = all.optJSONObject(instanceId);
        if (mine == null) mine = new JSONObject();
        JSONArray keys = new JSONArray();
        for (String key : enabledKeys) {
            if (key != null && !key.isEmpty()) keys.put(key);
        }
        try {
            mine.put(name, keys);
            all.put(instanceId, mine);
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString(KEY_PROFILES, all.toString())
                .putString(KEY_ACTIVE + "." + instanceId, name)
                .apply();
    }

    /** The first free "Profile N" name, so saving from the menu never needs a keyboard. */
    public String nextName() {
        List<String> taken = names();
        for (int i = 1; i < 1000; i++) {
            String candidate = "Profile " + i;
            if (!taken.contains(candidate)) return candidate;
        }
        return "Profile";
    }

    private JSONObject read() {
        String raw = prefs.getString(KEY_PROFILES, "");
        if (raw == null || raw.isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /** The stored names, for tests and diagnostics. */
    List<String> namesOf(String id) {
        JSONObject all = read();
        JSONObject mine = all.optJSONObject(id == null ? "" : id);
        if (mine == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (java.util.Iterator<String> it = mine.keys(); it.hasNext(); ) out.add(it.next());
        return out;
    }
}
