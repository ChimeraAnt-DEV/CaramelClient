package org.chimeramc.client.core.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The cape atlas sampler maps the vanilla 64x32 sheet onto the cloth panel.
 *
 * <p>The preview drew the cape with the procedural weave only, so an authored cape — the whole point
 * of the hand-designed set — never appeared in the preview: the player picked artwork and saw a
 * template. This sampler reads the visible panel of the authored sheet, so the preview and the in-game
 * texture show the same art. Pure: it takes an int[] atlas and returns a colour, so it is unit-tested
 * without a device.
 */
public class CapeAtlasTest {

    /** A 64x32 atlas with a distinct colour per pixel, so a sample can be checked exactly. */
    private static int[] atlasByPosition() {
        int[] a = new int[64 * 32];
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                a[y * 64 + x] = 0xFF000000 | (x << 8) | y;
            }
        }
        return a;
    }

    @Test
    public void theSamplerReadsTheVisiblePanelNotTheWholeSheet() {
        int[] atlas = atlasByPosition();
        // u,v = 0,0 is the top-left of the visible back panel, which is x=12,y=1 in the sheet.
        assertEquals("the top-left sample must come from the panel origin",
                0xFF000000 | (12 << 8) | 1,
                CapeAtlas.sample(atlas, 64, 32, 0f, 0f));
        // u,v = 1,1 is the bottom-right of the 10x16 panel: x=21, y=16.
        assertEquals("the bottom-right sample must come from the panel end",
                0xFF000000 | (21 << 8) | 16,
                CapeAtlas.sample(atlas, 64, 32, 1f, 1f));
    }

    @Test
    public void aNullOrShortAtlasFailsClosed() {
        assertEquals("no atlas must return transparent, never throw",
                0, CapeAtlas.sample(null, 64, 32, 0.5f, 0.5f));
        assertEquals(0, CapeAtlas.sample(new int[10], 64, 32, 0.5f, 0.5f));
        assertEquals(0, CapeAtlas.sample(new int[64 * 32], 0, 32, 0.5f, 0.5f));
    }

    @Test
    public void outOfRangeCoordinatesAreClampedToThePanel() {
        int[] atlas = atlasByPosition();
        assertEquals("a u below 0 clamps to the panel's left column",
                CapeAtlas.sample(atlas, 64, 32, -1f, 0.5f),
                CapeAtlas.sample(atlas, 64, 32, 0f, 0.5f));
        assertEquals("a v above 1 clamps to the panel's bottom row",
                CapeAtlas.sample(atlas, 64, 32, 0.5f, 2f),
                CapeAtlas.sample(atlas, 64, 32, 0.5f, 1f));
    }

    @Test
    public void thePanelConstantsMatchTheVanillaLayout() {
        // The visible panel is the back panel at x=12..21, y=1..16, per CapeTexturePainter.
        assertEquals(12, CapeAtlas.PANEL_X);
        assertEquals(1, CapeAtlas.PANEL_Y);
        assertEquals(10, CapeAtlas.PANEL_WIDTH);
        assertEquals(16, CapeAtlas.PANEL_HEIGHT);
    }

    @Test
    public void anAuthoredCapeSampledAcrossThePanelIsNotOneFlatColour() {
        // Every authored cape must have visible variation across the panel; a single flat colour is
        // the "capes look like trash" report, so it is pinned rather than left to the eye.
        int[] atlas = atlasByPosition();
        assertNotEquals("the panel must not sample as one colour",
                CapeAtlas.sample(atlas, 64, 32, 0.1f, 0.1f),
                CapeAtlas.sample(atlas, 64, 32, 0.9f, 0.9f));
        assertTrue(CapeAtlas.PANEL_WIDTH > 1 && CapeAtlas.PANEL_HEIGHT > 1);
    }

    @Test
    public void theUvRectsMatchTheOfficialCapeBoxLayout() {
        // 64x32 cape box unwrap: [right 1][front 10][left 1][back 10] across, [top 1][body 16][bottom 1] down.
        assertRect(CapeAtlas.FACE_OUTER, 12, 1, 10, 16);
        assertRect(CapeAtlas.FACE_INNER, 1, 1, 10, 16);
        assertRect(CapeAtlas.EDGE_LEFT, 0, 1, 1, 16);
        assertRect(CapeAtlas.EDGE_RIGHT, 11, 1, 1, 16);
        assertRect(CapeAtlas.EDGE_TOP, 1, 0, 10, 1);
        assertRect(CapeAtlas.EDGE_BOTTOM, 11, 0, 10, 1);
    }

    @Test
    public void theEdgeStripsJoinThePanelsWithoutAColumnGap() {
        // The left panel ends at x=10 inclusive, the right strip starts at x=11, the back panel at 12.
        assertEquals(CapeAtlas.FACE_INNER.x + CapeAtlas.FACE_INNER.w, CapeAtlas.EDGE_RIGHT.x);
        assertEquals(CapeAtlas.EDGE_RIGHT.x + CapeAtlas.EDGE_RIGHT.w, CapeAtlas.FACE_OUTER.x);
        assertEquals(CapeAtlas.EDGE_LEFT.x + CapeAtlas.EDGE_LEFT.w, CapeAtlas.FACE_INNER.x);
    }

    private static void assertRect(CapeAtlas.UvRect r, int x, int y, int w, int h) {
        assertEquals(x, r.x);
        assertEquals(y, r.y);
        assertEquals(w, r.w);
        assertEquals(h, r.h);
    }
}
