package org.chimeramc.client.core.xbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The Minecraft Services friends document, parsed without a device or a network. */
public class MinecraftFriendsTest {

    private static final String DOCUMENT = "{"
            + "\"friends\":[{\"profileId\":\"61699b2ed3274a019f1e0ea8c3f06bc6\",\"name\":\"Dinnerbone\"}],"
            + "\"incomingRequests\":[{\"profileId\":\"853c80ef3c3749fdaa49938b674adae6\",\"name\":\"jeb_\"}],"
            + "\"outgoingRequests\":[{\"profileId\":\"069a79f444e94726a5befca90e38aaf5\",\"name\":\"Notch\"}],"
            + "\"empty\":false}";

    @Test
    public void parsesFriendsAndBothRequestDirections() {
        XboxPeopleHub.Graph graph = MinecraftFriends.parse(DOCUMENT);
        assertNotNull(graph);
        assertEquals(1, graph.friends.size());
        assertEquals("Dinnerbone", graph.friends.get(0).gamertag);
        assertEquals(1, graph.incoming.size());
        assertEquals("jeb_", graph.incoming.get(0).gamertag);
        assertEquals(1, graph.outgoing.size());
        assertEquals("Notch", graph.outgoing.get(0).gamertag);
        assertTrue(graph.followersKnown);
    }

    @Test
    public void friendRowsCarryAHeadRender() {
        XboxPeopleHub.Graph graph = MinecraftFriends.parse(DOCUMENT);
        String url = graph.friends.get(0).displayPicRaw;
        assertTrue(url, url.startsWith("https://crafatar.com/avatars/61699b2ed3274a019f1e0ea8c3f06bc6"));
    }

    @Test
    public void emptyListIsAnEmptyGraphNotAFailure() {
        XboxPeopleHub.Graph graph = MinecraftFriends.parse(
                "{\"friends\":[],\"incomingRequests\":[],\"outgoingRequests\":[],\"empty\":true}");
        assertNotNull(graph);
        assertTrue(graph.friends.isEmpty());
    }

    @Test
    public void aBodyThatIsNotAFriendsDocumentAsksForTheFallback() {
        assertNull(MinecraftFriends.parse("{\"error\":\"nope\"}"));
        assertNull(MinecraftFriends.parse(""));
        assertNull(MinecraftFriends.parse("not json"));
    }

    @Test
    public void avatarUrlRejectsNonUuidIds() {
        assertEquals("", MinecraftFriends.avatarUrl(""));
        assertEquals("", MinecraftFriends.avatarUrl("not-a-uuid"));
        assertEquals("", MinecraftFriends.avatarUrl("zzzz9b2ed3274a019f1e0ea8c3f06bc6"));
        assertFalse(MinecraftFriends.avatarUrl("61699b2ed3274a019f1e0ea8c3f06bc6").isEmpty());
    }
}
