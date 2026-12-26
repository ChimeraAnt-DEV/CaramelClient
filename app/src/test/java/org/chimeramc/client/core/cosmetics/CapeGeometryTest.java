package org.chimeramc.client.core.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/**
 * Pins the in-game cape mesh: a real {@code 10x16x1} cube on a body-parented bone, not the old empty
 * placeholder that silently drew nothing when the texture-swap seam missed.
 */
public class CapeGeometryTest {

    @Test
    public void theCapeIsATenBySixteenByOneSlabOnTheBody() throws Exception {
        JSONObject root = new JSONObject(CapeGeometry.capeGeometryJson());
        JSONObject geometry = root.getJSONArray("minecraft:geometry").getJSONObject(0);
        JSONObject description = geometry.getJSONObject("description");
        assertEquals(CapeGeometry.GEOMETRY_ID, description.getString("identifier"));
        assertEquals(64, description.getInt("texture_width"));
        assertEquals(32, description.getInt("texture_height"));

        JSONArray bones = geometry.getJSONArray("bones");
        JSONObject panel = null;
        for (int i = 0; i < bones.length(); i++) {
            JSONObject bone = bones.getJSONObject(i);
            if (CapeGeometry.BONE.equals(bone.getString("name"))) panel = bone;
        }
        assertNotNull("the cape_panel bone must exist", panel);
        assertEquals("body", panel.getString("parent"));
        assertEquals("the hinge sits at shoulder height",
                24.0, panel.getJSONArray("pivot").getDouble(1), 1e-6);

        JSONArray cubes = panel.getJSONArray("cubes");
        assertEquals("one slab cube", 1, cubes.length());
        JSONArray size = cubes.getJSONObject(0).getJSONArray("size");
        assertEquals("10 pixels wide", 10.0, size.getDouble(0), 1e-6);
        assertEquals("16 pixels tall", 16.0, size.getDouble(1), 1e-6);
        assertEquals("1 pixel deep", 1.0, size.getDouble(2), 1e-6);
        assertEquals("UV-mapped from the whole sheet",
                0.0, cubes.getJSONObject(0).getJSONArray("uv").getDouble(0), 1e-6);
    }

    @Test
    public void theEmptyCarveOutStillDrawsNothing() throws Exception {
        JSONObject root = new JSONObject(CapeGeometry.emptyGeometryJson());
        JSONArray bones = root.getJSONArray("minecraft:geometry").getJSONObject(0)
                .getJSONArray("bones");
        int cubes = 0;
        for (int i = 0; i < bones.length(); i++) {
            JSONObject bone = bones.getJSONObject(i);
            if (bone.has("cubes")) cubes += bone.getJSONArray("cubes").length();
        }
        assertEquals("the carve-out must have no cubes", 0, cubes);
        assertTrue(CapeGeometry.emptyGeometryJson().length() > 0);
    }
}
