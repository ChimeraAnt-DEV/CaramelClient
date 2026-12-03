package org.chimeramc.client.core.versions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pins the label rule: a picked package file name is not a name a player should read. */
public class ProfileDisplayNamesTest {

    private static final String UUID = "f0759466-4bdb-4c2f-a590-fdbab36b96a4";

    @Test
    public void aRawPackageNameBecomesTheBuild() {
        assertEquals("Minecraft 1.26.62", ProfileDisplayNames.of(
                "minecraft-26-62-arm64-v8a-xbox-26.62", "1.26.62", UUID));
    }

    @Test
    public void aUuidBaseBecomesTheBuild() {
        assertEquals("Minecraft 1.26.62",
                ProfileDisplayNames.of(UUID, "1.26.62", UUID));
    }

    @Test
    public void anUnresolvedRawNameDoesNotShowTheUuid() {
        assertEquals("Minecraft",
                ProfileDisplayNames.of("minecraft-26-62-arm64-v8a-xbox-26.62", "", UUID));
    }

    @Test
    public void aTypedNameIsKept() {
        assertEquals("PvP test (1.26.62)",
                ProfileDisplayNames.of("PvP test", "1.26.62", UUID));
        assertEquals("My 1.26.62 world",
                ProfileDisplayNames.of("My 1.26.62 world", "1.26.62", UUID));
    }

    @Test
    public void aTypedNameThatMentionsXboxIsNotRaw() {
        assertFalse(ProfileDisplayNames.isRawPackageName("Xbox PvP"));
        assertTrue(ProfileDisplayNames.isRawPackageName("minecraft-26-62-arm64-v8a-xbox-26.62"));
        assertTrue(ProfileDisplayNames.isRawPackageName("Minecraft 1.26.62.apk"));
        assertTrue(ProfileDisplayNames.isRawPackageName(UUID));
    }
}
