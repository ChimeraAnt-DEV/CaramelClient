package org.chimeramc.client.core.xbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Friends and the two request directions are told apart.
 *
 * <p>Xbox Live keeps no friend-request object: a follow that is not returned is a request, in
 * whichever direction it was made. The launcher read only {@code /people} - the accounts the caller
 * follows - so a request from someone and a request the caller sent both drew as an ordinary friend
 * row, and a request never appeared at all. These pin the split.
 */
public class XboxPeopleHubRequestsTest {

    private static XboxPeopleHub.Friend person(String xuid) {
        return new XboxPeopleHub.Friend(xuid, "tag" + xuid, "", "", "Offline", "");
    }

    private static List<String> xuids(List<XboxPeopleHub.Friend> people) {
        List<String> out = new ArrayList<>();
        for (XboxPeopleHub.Friend f : people) out.add(f.xuid);
        return out;
    }

    @Test
    public void theFollowFlagsAreRead() {
        String json = "{\"people\":[{"
                + "\"xuid\":\"1\",\"displayName\":\"A\","
                + "\"isFollowingCaller\":true,\"isFollowedByCaller\":false}]}";
        List<XboxPeopleHub.Friend> people = XboxPeopleHub.parsePeople(json);
        assertEquals(1, people.size());
        assertTrue(people.get(0).followingCaller);
        assertFalse(people.get(0).followedByCaller);
    }

    @Test
    public void aReturnedFollowIsAFriendAndAnUnreturnedOneIsARequest() {
        XboxPeopleHub.Graph graph = XboxPeopleHub.classify(
                Arrays.asList(person("1"), person("2")),
                Arrays.asList(person("1"), person("3")),
                true);

        assertEquals(Arrays.asList("1"), xuids(graph.friends));
        assertEquals("I follow 2, they do not follow back", Arrays.asList("2"), xuids(graph.outgoing));
        assertEquals("3 follows me and I have not followed back",
                Arrays.asList("3"), xuids(graph.incoming));
        assertTrue(graph.followersKnown);
    }

    @Test
    public void aFailedFollowReadClaimsNothingAboutRequests() {
        // Offline, or the follow endpoint refused: the friend list must still be the friend list,
        // not a list of people who all "sent a request".
        List<XboxPeopleHub.Friend> following = Arrays.asList(person("1"), person("2"));
        XboxPeopleHub.Graph graph = XboxPeopleHub.classify(following, null, false);

        assertEquals(Arrays.asList("1", "2"), xuids(graph.friends));
        assertTrue(graph.outgoing.isEmpty());
        assertTrue(graph.incoming.isEmpty());
        assertFalse(graph.followersKnown);
    }

    @Test
    public void thePerEntryFlagDecidesWhenTheFollowReadIsMissing() {
        XboxPeopleHub.Friend followedMe = new XboxPeopleHub.Friend(
                "1", "A", "", "", "", "", true, true);
        XboxPeopleHub.Friend notFollowed = new XboxPeopleHub.Friend(
                "2", "B", "", "", "", "", false, true);
        XboxPeopleHub.Graph graph = XboxPeopleHub.classify(
                Arrays.asList(followedMe, notFollowed), null, false);

        assertEquals(Arrays.asList("1"), xuids(graph.friends));
    }

    @Test
    public void emptyAndMissingListsAreSafe() {
        XboxPeopleHub.Graph empty = XboxPeopleHub.classify(null, null, true);
        assertTrue(empty.friends.isEmpty());
        assertTrue(empty.incoming.isEmpty());
        assertTrue(empty.outgoing.isEmpty());

        // A blank xuid is not a person. The follow read said nobody follows "4", so "4" is a
        // request the caller sent, not a friend.
        XboxPeopleHub.Graph blank = XboxPeopleHub.classify(
                Arrays.asList(person(""), person("4")), Arrays.asList(person("")), true);
        assertTrue(blank.friends.isEmpty());
        assertEquals(Arrays.asList("4"), xuids(blank.outgoing));
        assertTrue(blank.incoming.isEmpty());
    }

    @Test
    public void theFollowListIsReadFromTheFollowersPath() {
        String followers = XboxPeopleHub.followersUrl();
        assertEquals("https://peoplehub.xboxlive.com/users/me/people/followers"
                + "/decoration/preferredColor,detail,presenceDetail", followers);
        assertEquals("the friends read keeps its own path",
                "https://peoplehub.xboxlive.com/users/me/people/social"
                        + "/decoration/preferredColor,detail,presenceDetail",
                XboxPeopleHub.friendsUrl());
    }

    /**
     * A failed follow read may only fail the card when there is nothing to draw.
     *
     * <p>Counting mutual friends alone reported a card as failed while it was drawing request rows:
     * an account whose only relationships are pending requests, plus an offline follow read, saw
     * "friends did not load" over a populated list.
     */
    @Test
    public void anyRelationshipKeepsTheCardFromFailing() {
        XboxPeopleHub.Graph friendsOnly = XboxPeopleHub.classify(
                Arrays.asList(person("1")), Arrays.asList(person("1")), true);
        assertTrue("a mutual friend is something to draw", XboxPeopleHub.anyRelationship(friendsOnly));

        XboxPeopleHub.Graph receivedOnly = XboxPeopleHub.classify(
                null, Arrays.asList(person("3")), true);
        assertTrue("a received request is something to draw",
                XboxPeopleHub.anyRelationship(receivedOnly));

        XboxPeopleHub.Graph sentOnly = XboxPeopleHub.classify(
                Arrays.asList(person("2")), Arrays.asList(person("9")), true);
        assertEquals("the follow is not returned", Arrays.asList("2"), xuids(sentOnly.outgoing));
        assertTrue("a sent request is something to draw",
                XboxPeopleHub.anyRelationship(sentOnly));

        XboxPeopleHub.Graph empty = XboxPeopleHub.classify(null, null, true);
        assertFalse("an empty graph has nothing to draw", XboxPeopleHub.anyRelationship(empty));
        assertFalse("a read that failed has nothing to draw", XboxPeopleHub.anyRelationship(null));
    }
}
