package org.chimeramc.client.core.xbox;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Parses {@code GET https://api.minecraftservices.com/friends}, the account's own friends list.
 *
 * <p>The response is {@code {"friends":[{"profileId":"…","name":"…"}],"incomingRequests":[…],
 * "outgoingRequests":[…],"empty":false}}. It is authenticated with the Minecraft Services bearer,
 * so it is the account's authoritative list rather than a social-graph inference. The read is tried
 * before PeopleHub because it is the official endpoint; PeopleHub stays as the fallback for an
 * account or a game version where the services list is not served.
 *
 * <p>Pure and unit-tested: a shape change here must degrade to "no friends" or to the fallback,
 * never take the account screen down.
 */
public final class MinecraftFriends {

    private MinecraftFriends() {
    }

    /** The endpoint the client reads. */
    public static final String URL = "https://api.minecraftservices.com/friends";

    /**
     * Parses a friends document into the same graph the PeopleHub path produces.
     *
     * @return the graph, or null when the body is not a friends document at all, which tells the
     *     caller to use the fallback rather than reporting "no friends"
     */
    public static XboxPeopleHub.Graph parse(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(json);
            if (!root.has("friends") && !root.has("incomingRequests")
                    && !root.has("outgoingRequests")) {
                return null;
            }
            List<XboxPeopleHub.Friend> friends = read(root.optJSONArray("friends"));
            List<XboxPeopleHub.Friend> incoming = read(root.optJSONArray("incomingRequests"));
            List<XboxPeopleHub.Friend> outgoing = read(root.optJSONArray("outgoingRequests"));
            return new XboxPeopleHub.Graph(friends, incoming, outgoing, true);
        } catch (JSONException e) {
            return null;
        }
    }

    private static List<XboxPeopleHub.Friend> read(JSONArray array) {
        List<XboxPeopleHub.Friend> out = new ArrayList<>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry == null) continue;
            String id = entry.optString("profileId", "");
            String name = entry.optString("name", "");
            if (id.isEmpty() && name.isEmpty()) continue;
            out.add(new XboxPeopleHub.Friend(
                    id, name, avatarUrl(id), "", "", ""));
        }
        return out;
    }

    /** A head render for a profile id, or empty when the id is not a usable UUID. */
    static String avatarUrl(String profileId) {
        if (profileId == null) return "";
        String id = profileId.replace("-", "");
        if (id.length() != 32) return "";
        for (int i = 0; i < id.length(); i++) {
            if (Character.digit(id.charAt(i), 16) < 0) return "";
        }
        return "https://crafatar.com/avatars/" + id + "?overlay&size=64";
    }
}
