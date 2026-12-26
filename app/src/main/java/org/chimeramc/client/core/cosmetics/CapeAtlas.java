package org.chimeramc.client.core.cosmetics;

/**
 * Samples a cape's 64x32 sheet at a point on the cloth panel.
 *
 * <p>The preview drew the cape with the procedural weave only, so an authored cape — the whole point
 * of the hand-designed set — never appeared in the preview: the player picked artwork and saw a
 * template. This maps normalised cloth coordinates onto the visible panel of the sheet, so the
 * preview and the in-game texture show the same art. The panel is the back panel at
 * {@code x=12..21, y=1..16} (see {@link CapeTexturePainter}), the primary design area in the
 * Minecraft Wiki cape layout.
 *
 * <p>Pure: it takes an int[] ARGB atlas and returns a colour, so the mapping is unit-tested without a
 * device.
 */
public final class CapeAtlas {

    /** A rectangle of texels in the sheet, in pixels. */
    public static final class UvRect {
        public final int x, y, w, h;

        public UvRect(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /** The visible panel's left column in the sheet. */
    public static final int PANEL_X = 12;
    /** The visible panel's top row in the sheet. */
    public static final int PANEL_Y = 1;
    /** The panel's width in pixels (the vanilla 10-px cape). */
    public static final int PANEL_WIDTH = 10;
    /** The panel's height in pixels (the vanilla 16-px cape). */
    public static final int PANEL_HEIGHT = 16;

    /**
     * The official Minecraft 64x32 cape box UV layout, for a 10(w) x 16(h) x 1(d) box at uv [0,0]:
     * {@code [right 1][front 10][left 1][back 10]} across, {@code [top 1][body 16][bottom 1]} down.
     *
     * <p>{@link #FACE_OUTER} is the back panel — x=12..21 — which is the surface a viewer sees from
     * behind the player and the panel {@link CapeTexturePainter} paints the artwork into, so the
     * preview and the in-game texture show the same art. {@link #FACE_INNER} is the panel pressed
     * against the player's back. The four one-pixel strips wrap the slab's silhouette; sampling them
     * instead of one flat colour is what keeps the sides reading as the cape's own design rather
     * than a hardcoded tint.
     */
    public static final UvRect FACE_OUTER = new UvRect(12, 1, 10, 16);
    public static final UvRect FACE_INNER = new UvRect(1, 1, 10, 16);
    public static final UvRect EDGE_LEFT = new UvRect(0, 1, 1, 16);
    public static final UvRect EDGE_RIGHT = new UvRect(11, 1, 1, 16);
    public static final UvRect EDGE_TOP = new UvRect(1, 0, 10, 1);
    public static final UvRect EDGE_BOTTOM = new UvRect(11, 0, 10, 1);

    private CapeAtlas() {
    }

    /**
     * The colour at a normalised cloth point.
     *
     * @param atlas   the sheet as ARGB, row-major, {@code width * height} long
     * @param width   the sheet width (64 for a vanilla cape)
     * @param height  the sheet height (32 for a vanilla cape)
     * @param u       0..1 across the cloth, left to right (clamped)
     * @param v       0..1 down the cloth, top to bottom (clamped)
     * @return the ARGB colour, or 0 (transparent) when the atlas is missing or too small
     */
    public static int sample(int[] atlas, int width, int height, float u, float v) {
        if (atlas == null || width <= 0 || height <= 0) return 0;
        if (atlas.length < width * height) return 0;
        float cu = clamp01(u);
        float cv = clamp01(v);
        int px = PANEL_X + (int) (cu * (PANEL_WIDTH - 1));
        int py = PANEL_Y + (int) (cv * (PANEL_HEIGHT - 1));
        if (px < 0) px = 0;
        if (py < 0) py = 0;
        if (px >= width) px = width - 1;
        if (py >= height) py = height - 1;
        return atlas[py * width + px];
    }

    private static float clamp01(float value) {
        if (value < 0f) return 0f;
        return value > 1f ? 1f : value;
    }
}
