package org.chimeramc.client.core.cosmetics;

/**
 * Builds the cape slab into the software scene from a {@link CapeSimulator}.
 *
 * <p>The simulator is a <b>rigid</b> panel: every particle is one rotation of the rest quad about the
 * shoulder hinge, so the cloth is always planar. That means the slab can be drawn as the six faces of
 * an exact {@code 10x16x1} box rather than as a grid of independently shaded cells — the box is what
 * makes the authored artwork read as crisp pixels instead of one flat colour per grid cell, and its
 * four one-pixel rim bands sample the real edge strips of the {@code 64x32} sheet instead of a single
 * hardcoded tint.
 *
 * <p>When no authored sheet is available the slab falls back to the procedural weave, still as a
 * thick six-faced box, so an id without an image draws the same weave the texture route paints.
 *
 * <p>Pure and Android-free, so it is unit-testable.
 */
public final class PreviewCapeScene {

    /** Where the cloth hangs from, in model pixels/blocks, matching the simulator's hinge. */
    public static final float ANCHOR_Y = 24f;
    public static final float ANCHOR_Z = CosmeticLayering.CAPE_Z;

    /**
     * Model pixels per block for the cape.
     *
     * <p>A vanilla cape is a 10x16x1-pixel box: 10/16 block wide, 1 block tall, 1/16 block deep.
     * {@link SkinModel#PIXELS_TO_BLOCKS} is calibrated for a 32-pixel-tall player at 1.8 blocks,
     * which is not the cape's own scale; using it here inflated the cloth to 11.1x17.8 pixels with
     * a 1.1-pixel rim, which reads as an oversized, chunky slab next to the body.
     */
    private static final float CAPE_PIXELS_PER_BLOCK = 16f;

    /** The cape slab's thickness, in the same model pixels as {@link #ANCHOR_Y}. */
    public static final float THICKNESS_PIXELS = CapeSimulator.THICKNESS_BLOCKS * CAPE_PIXELS_PER_BLOCK;

    private PreviewCapeScene() {
    }

    /** Adds the slab to {@code scene} using the procedural weave. */
    public static void addCape(PreviewScene scene, CosmeticCatalog.Cape cape, CapeSimulator cloth) {
        addCape(scene, cape, cloth, null, 0, 0);
    }

    /** Adds the slab to {@code scene}, preferring the cape's authored artwork when it has any. */
    public static void addCape(PreviewScene scene, CosmeticCatalog.Cape cape, CapeSimulator cloth,
                               int[] atlas, int atlasW, int atlasH) {
        addCape(scene, cape, cloth, atlas, atlasW, atlasH, 0.0);
    }

    /**
     * Adds the slab to {@code scene}, applying the animated sweep when the cape carries one.
     *
     * @param scene   the scene to add to (not cleared)
     * @param cape    the equipped cape (pattern + colours)
     * @param cloth   the rigid, posed panel
     * @param atlas   the authored ARGB sheet, or null to use the procedural weave
     * @param atlasW  the atlas width in pixels
     * @param atlasH  the atlas height in pixels
     * @param seconds elapsed time, so an animated cape's light band advances across the cloth
     */
    public static void addCape(PreviewScene scene, CosmeticCatalog.Cape cape, CapeSimulator cloth,
                               int[] atlas, int atlasW, int atlasH, double seconds) {
        if (scene == null || cape == null || cloth == null) return;
        int cols = CapeSimulator.COLS;
        int rows = CapeSimulator.ROWS;
        if (cloth.size() < cols * rows) return;

        // Model-space positions of the panel's particles (the simulator works in blocks).
        float[][] p = new float[cols * rows][3];
        for (int i = 0; i < cols * rows; i++) {
            p[i][0] = cloth.x(i) * CAPE_PIXELS_PER_BLOCK;
            p[i][1] = ANCHOR_Y + cloth.y(i) * CAPE_PIXELS_PER_BLOCK;
            p[i][2] = ANCHOR_Z + cloth.z(i) * CAPE_PIXELS_PER_BLOCK;
        }
        Panel panel = Panel.from(p, cols, rows);

        boolean authored = atlas != null && atlasW > 0 && atlasH > 0
                && atlas.length >= atlasW * atlasH;
        if (authored) {
            addTexturedSlab(scene, panel, atlas, atlasW, atlasH);
        } else {
            addWeaveSlab(scene, cape, p, panel, cols, rows, seconds);
        }
    }

    /**
     * The six faces of the cape box, each UV-mapped from its own rectangle of the {@code 64x32}
     * sheet. The front (inner) panel sits at the posed cloth corners; the back (outer) panel is the
     * inner panel pushed one pixel along the slab normal, so the box is exactly one texel thick and
     * its corners cannot flare on a fold (the old averaged-vertex-normal extrusion did).
     */
    private static void addTexturedSlab(PreviewScene scene, Panel pan,
                                        int[] atlas, int atlasW, int atlasH) {
        float t = THICKNESS_PIXELS;
        float[] btl = offset(pan.tl, pan.normal, t);
        float[] btr = offset(pan.tr, pan.normal, t);
        float[] bbl = offset(pan.bl, pan.normal, t);
        float[] bbr = offset(pan.br, pan.normal, t);

        // Inner panel (against the body, +z side): the cloth corners as seen from the front camera.
        texturedFace(scene, pan.tl, pan.tr, pan.bl, pan.br,
                CapeAtlas.FACE_INNER, atlas, atlasW, atlasH, negate(pan.normal));
        // Outer panel (visible from behind): mirrored left/right so the art reads, not reversed, when
        // the camera orbits behind the player.
        texturedFace(scene, btr, btl, bbr, bbl,
                CapeAtlas.FACE_OUTER, atlas, atlasW, atlasH, pan.normal);

        // The four rim bands wrap the silhouette in the real 1-pixel edge strips.
        texturedFace(scene, pan.tl, pan.tr, btl, btr,
                CapeAtlas.EDGE_TOP, atlas, atlasW, atlasH, negate(pan.down));
        texturedFace(scene, pan.bl, pan.br, bbl, bbr,
                CapeAtlas.EDGE_BOTTOM, atlas, atlasW, atlasH, pan.down);
        texturedFace(scene, pan.tl, btl, pan.bl, bbl,
                CapeAtlas.EDGE_LEFT, atlas, atlasW, atlasH, negate(pan.across));
        texturedFace(scene, pan.tr, btr, pan.br, bbr,
                CapeAtlas.EDGE_RIGHT, atlas, atlasW, atlasH, pan.across);
    }

    /**
     * The fallback slab: a grid of flat weave quads for the front and back sheets, plus a one-pixel
     * rim whose colour is sampled per edge (top at v=0, bottom at v=1, left at u=0, right at u=1)
     * rather than from one hardcoded centre pixel.
     */
    private static void addWeaveSlab(PreviewScene scene, CosmeticCatalog.Cape cape, float[][] p,
                                     Panel pan, int cols, int rows, double seconds) {
        int[][] cellColor = new int[rows - 1][cols - 1];
        float[][][] cellNormal = new float[rows - 1][cols - 1][];
        for (int r = 0; r + 1 < rows; r++) {
            for (int c = 0; c + 1 < cols; c++) {
                float[] e1 = sub(p[r * cols + c + 1], p[r * cols + c]);
                float[] e2 = sub(p[(r + 1) * cols + c], p[r * cols + c]);
                cellNormal[r][c] = normalize(cross(e1, e2));

                float u = (c + 0.5f) / Math.max(1f, cols - 1f);
                float v = (r + 0.5f) / Math.max(1f, rows - 1f);
                cellColor[r][c] = CapeWeave.colorAt(cape, u, v, seconds);
            }
        }

        // Rigid back sheet: every vertex pushed along the one slab normal, never a per-vertex
        // average, so the corners cannot flare into a thicker wedge.
        float t = THICKNESS_PIXELS;
        float[][] back = new float[cols * rows][3];
        for (int i = 0; i < cols * rows; i++) {
            back[i] = offset(p[i], pan.normal, t);
        }

        for (int r = 0; r + 1 < rows; r++) {
            for (int c = 0; c + 1 < cols; c++) {
                int i00 = r * cols + c, i10 = r * cols + c + 1;
                int i01 = (r + 1) * cols + c, i11 = (r + 1) * cols + c + 1;
                float[] n = cellNormal[r][c];
                addFlatQuad(scene, p[i00], p[i10], p[i01], p[i11],
                        PreviewLighting.shadeColorForNormal(cellColor[r][c], n[0], n[1], n[2]),
                        n, false);
                float[] an = negate(n);
                addFlatQuad(scene, back[i00], back[i01], back[i10], back[i11],
                        PreviewLighting.shadeColorForNormal(cellColor[r][c], an[0], an[1], an[2]),
                        an, false);
            }
        }

        // Per-edge rim, sampled from the weave at that edge so the band never collapses to one tint.
        for (int c = 0; c + 1 < cols; c++) {
            float u = (c + 0.5f) / Math.max(1f, cols - 1f);
            int topColor = CapeWeave.colorAt(cape, u, 0f, seconds);
            addFlatQuad(scene, p[c], p[c + 1], back[c + 1], back[c],
                    PreviewLighting.shadeColorForNormal(topColor, 0f, 1f, 0f),
                    new float[]{0f, 1f, 0f}, true);
            int bottomColor = CapeWeave.colorAt(cape, u, 1f, seconds);
            int top = (rows - 1) * cols + c;
            addFlatQuad(scene, back[top], back[top + 1], p[top + 1], p[top],
                    PreviewLighting.shadeColorForNormal(bottomColor, 0f, -1f, 0f),
                    new float[]{0f, -1f, 0f}, true);
        }
        for (int r = 0; r + 1 < rows; r++) {
            float v = (r + 0.5f) / Math.max(1f, rows - 1f);
            int l0 = r * cols, l1 = (r + 1) * cols;
            int leftColor = CapeWeave.colorAt(cape, 0f, v, seconds);
            addFlatQuad(scene, back[l0], back[l1], p[l1], p[l0],
                    PreviewLighting.shadeColorForNormal(leftColor, -1f, 0f, 0f),
                    new float[]{-1f, 0f, 0f}, true);
            int r0 = r * cols + cols - 1, r1 = (r + 1) * cols + cols - 1;
            int rightColor = CapeWeave.colorAt(cape, 1f, v, seconds);
            addFlatQuad(scene, p[r0], p[r1], back[r1], back[r0],
                    PreviewLighting.shadeColorForNormal(rightColor, 1f, 0f, 0f),
                    new float[]{1f, 0f, 0f}, true);
        }
    }

    /** Adds one textured quad from a UV rectangle, shaded by its normal. */
    private static void texturedFace(PreviewScene scene, float[] tl, float[] tr, float[] bl,
                                     float[] br, CapeAtlas.UvRect rect, int[] atlas,
                                     int atlasW, int atlasH, float[] normal) {
        float u0 = rect.x / (float) atlasW;
        float v0 = rect.y / (float) atlasH;
        float u1 = (rect.x + rect.w) / (float) atlasW;
        float v1 = (rect.y + rect.h) / (float) atlasH;
        float[] uv = {u0, v0, u1, v0, u0, v1, u1, v1};
        PreviewScene.Face f = scene.addQuad(new float[][]{tl, tr, bl, br}, uv, atlas, atlasW, atlasH);
        if (f == null) return;
        f.nx = normal[0]; f.ny = normal[1]; f.nz = normal[2];
        f.shade = (float) PreviewLighting.intensityForNormal(normal[0], normal[1], normal[2]);
        f.alphaTest = true;
        f.blend = true;
        f.doubleSided = false;
    }

    /** Adds one flat quad with an explicit normal, or nothing if degenerate. */
    private static void addFlatQuad(PreviewScene scene, float[] a, float[] b, float[] c, float[] d,
                                    int color, float[] normal, boolean doubleSided) {
        PreviewScene.Face f = scene.addFlatQuad(new float[][]{a, b, c, d}, color);
        if (f == null) return;
        f.nx = normal[0]; f.ny = normal[1]; f.nz = normal[2];
        f.doubleSided = doubleSided;
    }

    /** The posed slab: its four cloth corners and an orthonormal frame with the normal behind (−z). */
    private static final class Panel {
        float[] tl, tr, bl, br;
        float[] across, down, normal;

        static Panel from(float[][] p, int cols, int rows) {
            Panel pan = new Panel();
            pan.tl = p[0];
            pan.tr = p[cols - 1];
            pan.bl = p[(rows - 1) * cols];
            pan.br = p[(rows - 1) * cols + cols - 1];
            pan.across = normalize(sub(pan.tr, pan.tl));
            pan.down = normalize(sub(pan.bl, pan.tl));
            float[] n = normalize(cross(pan.across, pan.down));
            if (n[2] > 0f) n = negate(n);
            pan.normal = n;
            return pan;
        }
    }

    private static float[] offset(float[] base, float[] dir, float scale) {
        return new float[]{base[0] + dir[0] * scale, base[1] + dir[1] * scale,
                base[2] + dir[2] * scale};
    }

    private static float[] negate(float[] a) {
        return new float[]{-a[0], -a[1], -a[2]};
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] normalize(float[] a) {
        float len = (float) Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        if (len < 1e-6f) return new float[]{0f, 0f, 1f};
        return new float[]{a[0] / len, a[1] / len, a[2] / len};
    }
}
