package org.chimeramc.client.core.berry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The script host's state, as the Diagnostics screen prints it.
 *
 * <p>Three separate facts were being conflated: whether the bundled library loaded, whether a hook
 * backend attached, and whether a script is actually running. They are reported separately, because
 * "BerryAPI is bundled" says nothing about a script having loaded, and an all-zero status in the
 * launcher process is normal — the host only starts with a game session.
 *
 * <p>Pure: the caller passes what {@code BerryApi} returned, so the wording is unit-testable
 * without a device.
 */
public final class ScriptHostReport {

    /** What the host is doing, in the only states the library can report. */
    public enum State {
        /** The bundled library did not load at all. */
        ABSENT,
        /** The library loaded but no script host is running in this process. */
        NOT_STARTED,
        /** A script loaded and is running. */
        LOADED,
        /** A script loaded and the host suspended it. */
        SUSPENDED,
        /** A script failed; the host refuses further calls until a reload. */
        FAULTED
    }

    private ScriptHostReport() {
    }

    /** Splits the `key=value` lines the JNI returns; unknown keys are kept as they arrive. */
    public static Map<String, String> parse(String statusLines) {
        Map<String, String> out = new LinkedHashMap<>();
        if (statusLines == null || statusLines.isEmpty()) return out;
        for (String line : statusLines.split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) out.put(line.substring(0, eq), line.substring(eq + 1));
        }
        return out;
    }

    /**
     * Decides the state. A failure outranks a suspension, which outranks "loaded", so a host that
     * faulted after loading is never reported as healthy.
     */
    public static State stateOf(boolean available, boolean attached, Map<String, String> status) {
        if (!available) return State.ABSENT;
        boolean loaded = "1".equals(status.get("loaded"));
        boolean suspended = "1".equals(status.get("suspended"));
        String error = status.getOrDefault("error", "").trim();
        long ticks = parseLong(status.get("ticks"));
        long frames = parseLong(status.get("frames"));
        if (!error.isEmpty()) return State.FAULTED;
        if (loaded && suspended) return State.SUSPENDED;
        if (loaded) return State.LOADED;
        // No script and no work done: the host was never started in this process.
        if (ticks == 0 && frames == 0) return State.NOT_STARTED;
        return State.FAULTED;
    }

    /**
     * The lines the Diagnostics screen prints under its "BerryAPI" heading.
     *
     * <p>The library's presence in *this* process is stated separately from whether it is usable:
     * conflating the two made the launcher print "libBerryAPI.so did not load" on every device,
     * because the launcher process never loads it — the sweetloader does that at session start.
     */
    public static List<String> lines(boolean loadedInProcess, boolean available, boolean attached,
            String statusLines) {
        Map<String, String> status = parse(statusLines);
        State state = stateOf(available, attached, status);
        List<String> out = new ArrayList<>();
        out.add(libraryLine(loadedInProcess, available));
        if (available) {
            out.add("hooks: " + (attached ? "attached" : "not attached"));
        }
        String name = status.getOrDefault("name", "").trim();
        String version = status.getOrDefault("version", "").trim();
        switch (state) {
            case ABSENT:
                break;
            case NOT_STARTED:
                out.add("script host: not started (it starts with a game session)");
                break;
            case LOADED:
                out.add("script host: loaded" + describe(name, version));
                break;
            case SUSPENDED:
                out.add("script host: suspended" + describe(name, version));
                break;
            case FAULTED:
                String error = status.getOrDefault("error", "").trim();
                out.add("script host: faulted"
                        + (error.isEmpty() ? " (no reason reported)" : " — " + error));
                break;
            default:
                break;
        }
        if (state == State.LOADED || state == State.SUSPENDED) {
            out.add("script work: " + parseLong(status.get("ticks")) + " tick(s), "
                    + parseLong(status.get("frames")) + " frame(s)");
        }
        return out;
    }

    /** One line stating whether the library is in this process and, if so, whether it is usable. */
    public static String libraryLine(boolean loadedInProcess, boolean available) {
        if (available) return "library: loaded";
        if (loadedInProcess) return "library: loaded, reports unavailable";
        return "library: not loaded in this process (the host loads with a game session)";
    }

    private static String describe(String name, String version) {
        if (name.isEmpty()) return "";
        return version.isEmpty() ? " — " + name : " — " + name + " " + version;
    }

    private static long parseLong(String value) {
        if (value == null) return 0L;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
