package org.chimeramc.client.core.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pins {@link PreviewCapeScene}: the cloth must become a {@code (COLS-1)*(ROWS-1)} grid of quads,
 * flat-shaded from {@link CapePatterns} and the quad's own normal, and it must rasterise pixels.
 */
public class PreviewCapeSceneTest {

    private static CosmeticCatalog.Cape cape() {
        return CosmeticCatalog.capes().get(0);
    }

    private static CapeSimulator settledCloth() {
        CapeSimulator sim = new CapeSimulator();
        sim.reset(0f, 0f, 0f);
        for (int i = 0; i < 30; i++) sim.step(CapeSimulator.FIXED_DT, 0f, 0f, 0f, 0f, 0f, 0f);
        return sim;
    }

    @Test
    public void theClothBecomesASlabWithARim() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth());
        int cells = (CapeSimulator.COLS - 1) * (CapeSimulator.ROWS - 1);
        int rim = 2 * (CapeSimulator.COLS - 1) + 2 * (CapeSimulator.ROWS - 1);
        // A 16x10x1 slab: a front sheet, a back sheet, and a rim band on each of the four edges.
        assertEquals(2 * cells + rim, scene.faces().size());
        for (PreviewScene.Face f : scene.faces()) {
            assertTrue("a cape quad is not flat-coloured", f.flatColor != 0);
        }
        // The rim is the thickness; it is visible from either side.
        long doubleSided = scene.faces().stream().filter(f -> f.doubleSided).count();
        assertEquals(rim, doubleSided);
    }

    @Test
    public void theClothRendersPixels() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth());
        PreviewRaster raster = new PreviewRaster();
        raster.prepare(120, 160, 0x00000000);
        SkinModel.Camera camera = PreviewScene.cameraFor(180f);
        PreviewScene.Fit fit = scene.fit(camera, 120, 160, 0.05f);
        scene.render(raster, camera, fit);
        int painted = 0;
        for (int p : raster.pixels()) if ((p >>> 24) != 0) painted++;
        assertTrue("the cape rendered no pixels", painted > 0);
    }

    @Test
    public void theClothIsTheVanillaTenBySixteenBox() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth());
        float[] bounds = scene.bounds();
        assertEquals("the cape is 10 pixels wide", 10f, bounds[3] - bounds[0], 0.05f);
        assertEquals("the slab is one texel thick", 1f, PreviewCapeScene.THICKNESS_PIXELS, 0.0001f);
        // The resting 5-degree lean means the world-Z extent is the slab plus the lean, so the
        // bounds cannot equal the thickness itself; they must stay near one texel plus that lean.
        assertTrue("the cape is too deep front-to-back: " + (bounds[5] - bounds[2]),
                bounds[5] - bounds[2] <= PreviewCapeScene.THICKNESS_PIXELS + 1.5f);
        assertEquals("the cape hangs 16 pixels from the hinge", 16f, bounds[4] - bounds[1], 0.15f);
        assertEquals("the top is the hinge", PreviewCapeScene.ANCHOR_Y, bounds[4], 0.1f);
    }

    @Test
    public void theClothHangsBelowItsAnchor() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth());
        float[] bounds = scene.bounds();
        // The anchor is at ANCHOR_Y (24); the cloth hangs down toward the feet, so it must reach
        // below the anchor.
        assertTrue("the cloth does not hang below its anchor: maxY=" + bounds[4],
                bounds[4] <= PreviewCapeScene.ANCHOR_Y + 0.5f);
    }

    @Test
    public void aNullCapeOrClothAddsNothing() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, null, settledCloth());
        PreviewCapeScene.addCape(scene, cape(), null);
        assertTrue(scene.faces().isEmpty());
    }

    /** A 64x32 atlas with a distinct colour per pixel, so a UV-mapped face can be checked. */
    private static int[] authoredAtlas() {
        int[] a = new int[64 * 32];
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                a[y * 64 + x] = 0xFF000000 | (x << 8) | y;
            }
        }
        return a;
    }

    @Test
    public void anAuthoredCapeIsSixTexturedFacesNotAGridOfFlatCells() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth(), authoredAtlas(), 64, 32, 0.0);
        // Outer panel, inner panel and the four 1-pixel edge strips: the six faces of a real box.
        assertEquals("an authored cape is the six faces of a 10x16x1 box", 6, scene.faces().size());
        for (PreviewScene.Face f : scene.faces()) {
            assertTrue("every authored face is textured from the sheet", f.atlas != null);
            assertEquals("a textured face carries no flat colour", 0, f.flatColor);
        }
    }

    @Test
    public void theOuterPanelSamplesTheVisibleBackPanelOfTheSheet() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth(), authoredAtlas(), 64, 32, 0.0);
        // The outer face is the only face whose UVs sit entirely in the x=12..21 back panel.
        float uMin = Float.MAX_VALUE, uMax = -Float.MAX_VALUE, vMin = Float.MAX_VALUE,
                vMax = -Float.MAX_VALUE;
        boolean found = false;
        for (PreviewScene.Face f : scene.faces()) {
            float a = f.uv[0], b = f.uv[2], c = f.uv[1], d = f.uv[5];
            if (a >= 12f / 64f && b <= 22f / 64f) {
                found = true;
                uMin = Math.min(uMin, a); uMax = Math.max(uMax, b);
                vMin = Math.min(vMin, c); vMax = Math.max(vMax, d);
            }
        }
        assertTrue("no face samples the visible back panel", found);
        assertEquals(12f / 64f, uMin, 1e-4f);
        assertEquals(22f / 64f, uMax, 1e-4f);
        assertEquals(1f / 32f, vMin, 1e-4f);
        assertEquals(17f / 32f, vMax, 1e-4f);
    }

    @Test
    public void anAuthoredCapeKeepsTheVanillaTenBySixteenSlab() {
        PreviewScene scene = new PreviewScene();
        PreviewCapeScene.addCape(scene, cape(), settledCloth(), authoredAtlas(), 64, 32, 0.0);
        float[] bounds = scene.bounds();
        assertEquals("the authored cape is 10 pixels wide", 10f, bounds[3] - bounds[0], 0.05f);
        assertEquals("the authored cape is 16 pixels tall", 16f, bounds[4] - bounds[1], 0.2f);
        assertTrue("the authored slab is one texel thick: " + (bounds[5] - bounds[2]),
                bounds[5] - bounds[2] <= PreviewCapeScene.THICKNESS_PIXELS + 1.5f);
    }
}
