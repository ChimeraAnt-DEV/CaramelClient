package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Home friends card is a four-row preview, so its order is a product decision, not incidental
 * list order: an accepted friend who is online must never be pushed off by an offline friend or a
 * pending request.
 */
class CaramelFriendCardOrderTest {

    private fun friend(
        name: String,
        online: Boolean = false,
        relation: CaramelFriendRelation = CaramelFriendRelation.FRIEND,
    ) = CaramelFriendInfo(
        xuid = name,
        gamertag = name,
        avatarUrl = "",
        online = online,
        presence = "",
        relation = relation,
    )

    @Test
    fun `online friends come before offline friends`() {
        val rows = listOf(friend("offline"), friend("online", online = true)).forHomeCard()
        assertEquals(listOf("online", "offline"), rows.map { it.gamertag })
    }

    @Test
    fun `requests come after every accepted friend`() {
        val rows = listOf(
            friend("request", relation = CaramelFriendRelation.REQUEST_RECEIVED),
            friend("friend"),
        ).forHomeCard()
        assertEquals(listOf("friend", "request"), rows.map { it.gamertag })
    }

    @Test
    fun `the card is capped at four rows`() {
        val rows = (1..7).map { friend("f$it") }.forHomeCard()
        assertEquals(4, rows.size)
        assertEquals(listOf("f1", "f2", "f3", "f4"), rows.map { it.gamertag })
    }

    @Test
    fun `a request cannot displace an online friend from the preview`() {
        val rows = listOf(
            friend("a", online = true),
            friend("b", online = true),
            friend("c", online = true),
            friend("d", online = true),
            friend("request", relation = CaramelFriendRelation.REQUEST_SENT),
        ).forHomeCard()
        assertEquals(listOf("a", "b", "c", "d"), rows.map { it.gamertag })
    }
}
