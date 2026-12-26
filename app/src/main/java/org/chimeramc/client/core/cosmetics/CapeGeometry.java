package org.chimeramc.client.core.cosmetics;

/**
 * The cape geometry: one {@code 10x16x1} slab hinged at the shoulders.
 *
 * <p>The cape also reaches the game as a texture swap at the engine's image loader (see
 * {@link NativeCosmeticsBridge#publishCapeTexture}), but relying on that seam alone meant a cape
 * that missed the swap vanished with nothing drawn. The geometry blob therefore carries a real cape
 * mesh again so the render hook always has a slab to texture; {@link #emptyGeometryJson()} remains as
 * a valid carve-out for a build that wants the id without the mesh.
 */
public final class CapeGeometry {

    /**
     * The cape geometry's identifier.
     *
     * <p>It used to live on the deleted resource-pack builder; the geometry blob is the only
     * consumer now, so the id belongs with the geometry it names.
     */
    public static final String GEOMETRY_ID = "geometry.chimera_cape";

    /** The bone the cape hangs from. */
    public static final String BONE = "cape_panel";

    private CapeGeometry() {
    }

    /**
     * The real cape slab: one {@code 10x16x1} cube hinged at the shoulders on a body-parented bone,
     * UV-mapped from the whole {@code 64x32} sheet so the official cape layout (back panel, inside
     * panel and the four 1-pixel edge strips) is available to the shader.
     *
     * <p>This replaces the old {@link #emptyGeometryJson()} placeholder. An empty mesh meant the
     * in-game cape could only appear if a separate byte-swap seam happened to land; when that seam
     * missed, the cape silently vanished. Drawing the slab from the geometry blob gives the render
     * hook something real to draw regardless of the texture route.
     */
    public static String capeGeometryJson() {
        return "{\n"
                + "  \"format_version\": \"1.12.0\",\n"
                + "  \"minecraft:geometry\": [\n"
                + "    {\n"
                + "      \"description\": {\n"
                + "        \"identifier\": \"" + GEOMETRY_ID + "\",\n"
                + "        \"texture_width\": 64,\n"
                + "        \"texture_height\": 32,\n"
                + "        \"visible_bounds_width\": 3,\n"
                + "        \"visible_bounds_height\": 4,\n"
                + "        \"visible_bounds_offset\": [0.0, 1.0, 0.0]\n"
                + "      },\n"
                + "      \"bones\": [\n"
                + "        {\n"
                + "          \"name\": \"body\",\n"
                + "          \"pivot\": [0.0, 24.0, 0.0]\n"
                + "        },\n"
                + "        {\n"
                + "          \"name\": \"" + BONE + "\",\n"
                + "          \"parent\": \"body\",\n"
                + "          \"pivot\": [0.0, 24.0, 2.0],\n"
                + "          \"cubes\": [\n"
                + "            {\n"
                + "              \"origin\": [-5.0, 8.0, 2.0],\n"
                + "              \"size\": [10.0, 16.0, 1.0],\n"
                + "              \"uv\": [0.0, 0.0]\n"
                + "            }\n"
                + "          ]\n"
                + "        }\n"
                + "      ]\n"
                + "    }\n"
                + "  ]\n"
                + "}\n";
    }

    /**
     * A cape geometry that resolves but draws nothing.
     *
     * <p>Kept for callers that want the identifier valid without drawing (and for the native parser
     * that expects the entry). {@link NativeCosmeticsBridge} now publishes {@link #capeGeometryJson()}
     * instead, but an empty mesh is still a valid fallback shape.
     */
    public static String emptyGeometryJson() {
        return "{\n"
                + "  \"format_version\": \"1.12.0\",\n"
                + "  \"minecraft:geometry\": [\n"
                + "    {\n"
                + "      \"description\": {\n"
                + "        \"identifier\": \"" + GEOMETRY_ID + "\",\n"
                + "        \"texture_width\": 64,\n"
                + "        \"texture_height\": 32\n"
                + "      },\n"
                + "      \"bones\": [\n"
                + "        {\n"
                + "          \"name\": \"body\",\n"
                + "          \"pivot\": [0.0, 24.0, 0.0],\n"
                + "          \"cubes\": []\n"
                + "        }\n"
                + "      ]\n"
                + "    }\n"
                + "  ]\n"
                + "}\n";
    }
}
