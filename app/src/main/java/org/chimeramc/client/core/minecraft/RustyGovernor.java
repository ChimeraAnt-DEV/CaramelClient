package org.chimeramc.client.core.minecraft;

/**
 * The Java mirror of the Rust live governor ({@code app/src/main/rust/rusty/src/governor.rs}).
 *
 * <p>The Rust version is the source of truth. This mirror keeps Rusty mode working when the
 * library is absent (a 32-bit build, a failed load), and {@code RustyGovernorTest} pins the two to
 * the same rule. Pure and Android-free.
 *
 * <p>The governor answers a "shed level" from 0 to 3 from a once-a-second measurement. The launcher
 * applies the level to the work it owns (its overlay tick rate and its background refresh). It
 * does not, and cannot, change the game's renderer.
 */
public final class RustyGovernor {

    public static final int MAX_LEVEL = 3;
    static final long DROP_SUSTAIN_MS = 3_000L;
    static final long RESTORE_SUSTAIN_MS = 12_000L;
    static final long MIN_DWELL_MS = 4_000L;
    private static final long[] OVERLAY_MS = {-1L, 66L, 120L, 250L};
    private static final long[] BACKGROUND_MS = {-1L, 4_000L, 10_000L, 30_000L};

    private RustyGovernor() {
    }

    /** Everything remembered between measurements. */
    public static final class State {
        public int level;
        public long belowSinceMs;
        public long aboveSinceMs;
        public long lastChangeMs;
        public int changes;

        public State copy() {
            State s = new State();
            s.level = level;
            s.belowSinceMs = belowSinceMs;
            s.aboveSinceMs = aboveSinceMs;
            s.lastChangeMs = lastChangeMs;
            s.changes = changes;
            return s;
        }
    }

    /** One measurement. A negative cadence in the answer means "no override". */
    public static final class Sample {
        public int fps;
        public int lowFps;
        public int thermal;
        public int targetFps = 60;
        public long nowMs;
    }

    /** The answer. */
    public static final class Decision {
        public State state = new State();
        public long overlayMs = -1L;
        public long backgroundMs = -1L;
        public String reason = "steady";
    }

    private static int thermalFloor(int thermal) {
        if (thermal >= 3) return 3;
        if (thermal == 2) return 2;
        return 0;
    }

    /** Advances the governor by one measurement. Does not modify {@code in}. */
    public static Decision step(State in, Sample s) {
        State st = in.copy();
        long target = Math.max(30, Math.min(240, s.targetFps));
        st.level = Math.max(0, Math.min(MAX_LEVEL, st.level));
        String reason = "steady";

        if (s.fps > 0) {
            long fps = s.fps;
            long low = Math.max(0, s.lowFps);
            boolean struggling = fps * 100 < target * 85 || low * 100 < target * 50;
            boolean dwellOk = st.lastChangeMs == 0 || s.nowMs - st.lastChangeMs >= MIN_DWELL_MS;
            if (struggling) {
                st.aboveSinceMs = 0;
                if (st.belowSinceMs == 0) st.belowSinceMs = s.nowMs;
                if (dwellOk && s.nowMs - st.belowSinceMs >= DROP_SUSTAIN_MS && st.level < MAX_LEVEL) {
                    st.level++;
                    st.lastChangeMs = s.nowMs;
                    st.changes++;
                    st.belowSinceMs = s.nowMs;
                    reason = "sustained low frame rate";
                }
            } else {
                st.belowSinceMs = 0;
                if (st.aboveSinceMs == 0) st.aboveSinceMs = s.nowMs;
                if (dwellOk && s.nowMs - st.aboveSinceMs >= RESTORE_SUSTAIN_MS && st.level > 0) {
                    st.level--;
                    st.lastChangeMs = s.nowMs;
                    st.changes++;
                    st.aboveSinceMs = s.nowMs;
                    reason = "frame rate recovered";
                }
            }
        }

        int floor = thermalFloor(s.thermal);
        if (st.level < floor) {
            st.level = floor;
            st.lastChangeMs = s.nowMs;
            st.changes++;
            reason = "device is hot";
        }

        Decision d = new Decision();
        d.state = st;
        d.overlayMs = OVERLAY_MS[st.level];
        d.backgroundMs = BACKGROUND_MS[st.level];
        d.reason = reason;
        return d;
    }

    /** The wire form the Rust governor reads. */
    public static String encode(State st, Sample s) {
        return "level=" + st.level + ";below=" + st.belowSinceMs + ";above=" + st.aboveSinceMs
                + ";last=" + st.lastChangeMs + ";changes=" + st.changes + ";fps=" + s.fps
                + ";low=" + s.lowFps + ";thermal=" + s.thermal + ";target=" + s.targetFps
                + ";now=" + s.nowMs;
    }

    /** Parses the Rust governor's answer, or null when it is unreadable. */
    public static Decision decode(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            Decision d = new Decision();
            for (String part : text.split(";")) {
                int eq = part.indexOf('=');
                if (eq < 0) continue;
                String key = part.substring(0, eq).trim();
                String value = part.substring(eq + 1).trim();
                switch (key) {
                    case "level": d.state.level = Integer.parseInt(value); break;
                    case "below": d.state.belowSinceMs = Long.parseLong(value); break;
                    case "above": d.state.aboveSinceMs = Long.parseLong(value); break;
                    case "last": d.state.lastChangeMs = Long.parseLong(value); break;
                    case "changes": d.state.changes = Integer.parseInt(value); break;
                    case "overlay": d.overlayMs = Long.parseLong(value); break;
                    case "background": d.backgroundMs = Long.parseLong(value); break;
                    case "reason": d.reason = value; break;
                    default: break;
                }
            }
            if (d.state.level < 0 || d.state.level > MAX_LEVEL) return null;
            return d;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
