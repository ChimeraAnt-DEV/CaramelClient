package org.chimeramc.client.ui.compose.caramel.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurseForgeDescriptionTest {

    @Test
    fun blockEndsBecomeLinesAndTagsDisappear() {
        val text = htmlToPlainText("<p>First <b>bold</b> line</p><p>Second</p>")
        assertEquals("First bold line\nSecond", text)
    }

    @Test
    fun listItemsGetBullets() {
        val text = htmlToPlainText("<ul><li>One</li><li>Two</li></ul>")
        assertTrue(text.contains("• One"))
        assertTrue(text.contains("• Two"))
    }

    @Test
    fun entitiesAreDecoded() {
        assertEquals("Fish & Chips <3 \"ok\"", htmlToPlainText("Fish &amp; Chips &lt;3 &quot;ok&quot;"))
    }

    @Test
    fun scriptAndStyleBodiesAreDropped() {
        val text = htmlToPlainText("<style>p{color:red}</style>Hello<script>alert(1)</script>")
        assertEquals("Hello", text)
    }

    @Test
    fun aHugePageIsCapped() {
        val text = htmlToPlainText("<p>" + "x".repeat(20_000) + "</p>", maxChars = 100)
        assertTrue(text.length <= 101)
        assertTrue(text.endsWith("…"))
    }

    @Test
    fun blankRunsCollapse() {
        assertFalse(htmlToPlainText("a<br><br><br><br>b").contains("\n\n\n"))
    }
}
