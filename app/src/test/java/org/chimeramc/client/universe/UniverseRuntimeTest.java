package org.chimeramc.client.universe;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The loader-report reading that decides whether the frame tick runs. */
public class UniverseRuntimeTest {

    @Test
    public void aLiveModIsDetectedInPrettyAndCompactReports() {
        assertTrue(UniverseRuntime.hasLiveMods(
                "{\"load\":[{\"id\":\"platinum\"}],\"live\":[\"platinum\"]}"));
        assertTrue(UniverseRuntime.hasLiveMods(
                "{\n  \"load\": [],\n  \"live\": [\n    \"platinum\"\n  ]\n}"));
    }

    @Test
    public void anEmptyOrMissingLiveListIsNotLive() {
        assertFalse(UniverseRuntime.hasLiveMods("{\"load\":[],\"live\":[]}"));
        assertFalse(UniverseRuntime.hasLiveMods("{\"load\":[]}"));
        assertFalse(UniverseRuntime.hasLiveMods(""));
        assertFalse(UniverseRuntime.hasLiveMods(null));
        assertFalse(UniverseRuntime.hasLiveMods("not json"));
    }
}
