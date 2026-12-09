package org.chimeramc.client.core.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The two rules that decide whether a captured skin becomes the Cosmetics skin. */
public class SkinSyncTest {

    @Test
    public void aSignedInSessionWithARealSkinIsStored() {
        assertTrue(SkinSync.shouldStore(true, false));
    }

    @Test
    public void aSessionThatIsNotSignedInNeverSyncs() {
        // A guest character must not become the player's cosmetics skin. Signing in on the
        // instance is what starts the sync.
        assertFalse(SkinSync.shouldStore(false, false));
    }

    @Test
    public void aPlainDefaultSkinIsNotStored() {
        assertFalse(SkinSync.shouldStore(true, true));
        assertFalse(SkinSync.shouldStore(false, true));
    }

    @Test
    public void profileIdsBecomeSafeFileNames() {
        assertEquals("f0759466-4bdb-4c2f", SkinSync.safeName("f0759466-4bdb-4c2f"));
        assertEquals("a_b_c", SkinSync.safeName("a/b\\c"));
        assertEquals("", SkinSync.safeName(null));
    }
}
