package org.chimeramc.client.core.berry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.Map;

/**
 * The Diagnostics wording for the script host.
 *
 * <p>The point of these tests is that "the library is bundled" must never read as "a script is
 * running": the three states are reported separately, and a failure always wins over a load.
 */
public class ScriptHostReportTest {

    private static final String LOADED =
            "loaded=1\nsuspended=0\nname=caramel-bootstrap\nversion=1.0.0\nerror=\nticks=60\nframes=120\n";
    private static final String FAULTED =
            "loaded=1\nsuspended=0\nname=caramel-bootstrap\nversion=1.0.0\n"
                    + "error=main.luau:12: attempt to index nil\nticks=3\nframes=6\n";
    private static final String SUSPENDED =
            "loaded=1\nsuspended=1\nname=caramel-bootstrap\nversion=1.0.0\nerror=\nticks=60\nframes=120\n";
    private static final String IDLE = "loaded=0\nsuspended=0\nname=\nversion=\nerror=\nticks=0\nframes=0\n";

    @Test
    public void parseKeepsEveryKeyValuePair() {
        Map<String, String> status = ScriptHostReport.parse(LOADED);
        assertEquals("1", status.get("loaded"));
        assertEquals("caramel-bootstrap", status.get("name"));
        assertEquals("60", status.get("ticks"));
        assertTrue(status.containsKey("error"));
    }

    @Test
    public void absentLibrarySaysAbsentAndNothingElse() {
        List<String> lines = ScriptHostReport.lines(false, false, false, "");
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("not loaded in this process"));
        assertEquals(ScriptHostReport.State.ABSENT,
                ScriptHostReport.stateOf(false, false, ScriptHostReport.parse("")));
    }

    @Test
    public void aLoadedLibraryThatReportsUnavailableIsNotCalledAbsent() {
        List<String> lines = ScriptHostReport.lines(true, false, false, "");
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("loaded, reports unavailable"));
        assertFalse(lines.get(0).contains("not loaded"));
    }

    @Test
    public void allZeroStatusInTheLauncherIsNotStartedNotLoaded() {
        assertEquals(ScriptHostReport.State.NOT_STARTED,
                ScriptHostReport.stateOf(true, true, ScriptHostReport.parse(IDLE)));
        List<String> lines = ScriptHostReport.lines(true, true, true, IDLE);
        assertTrue(lines.get(1).contains("hooks: attached"));
        assertTrue(lines.get(2).contains("not started"));
    }

    @Test
    public void loadedScriptNamesItselfAndItsWork() {
        List<String> lines = ScriptHostReport.lines(true, true, true, LOADED);
        assertTrue(lines.get(2).contains("loaded"));
        assertTrue(lines.get(2).contains("caramel-bootstrap 1.0.0"));
        assertTrue(lines.get(3).contains("60 tick(s), 120 frame(s)"));
    }

    @Test
    public void failureOutranksLoaded() {
        assertEquals(ScriptHostReport.State.FAULTED,
                ScriptHostReport.stateOf(true, true, ScriptHostReport.parse(FAULTED)));
        List<String> lines = ScriptHostReport.lines(true, true, true, FAULTED);
        assertTrue(lines.get(2).contains("faulted"));
        assertTrue(lines.get(2).contains("attempt to index nil"));
    }

    @Test
    public void suspensionIsReportedAsSuspended() {
        assertEquals(ScriptHostReport.State.SUSPENDED,
                ScriptHostReport.stateOf(true, true, ScriptHostReport.parse(SUSPENDED)));
        assertTrue(ScriptHostReport.lines(true, true, true, SUSPENDED).get(2).contains("suspended"));
    }

    @Test
    public void workWithoutALoadedFlagIsAFaultNotAHealthyHost() {
        String half = "loaded=0\nticks=40\nframes=80\n";
        assertEquals(ScriptHostReport.State.FAULTED,
                ScriptHostReport.stateOf(true, true, ScriptHostReport.parse(half)));
    }

    @Test
    public void garbageCountsDoNotThrow() {
        String garbage = "loaded=1\nticks=many\nframes=?\n";
        assertTrue(ScriptHostReport.lines(true, true, true, garbage).get(3).contains("0 tick(s), 0 frame(s)"));
    }
}
