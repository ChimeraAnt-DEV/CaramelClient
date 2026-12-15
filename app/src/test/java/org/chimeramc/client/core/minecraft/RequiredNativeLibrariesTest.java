package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The required-library rule for a build whose APK may not ship PairIP.
 *
 * <p>The version code alone is not enough: a repack can keep 1.26.60 while removing
 * {@code libpairipcore.so} from the package and from {@code libminecraftpe.so}'s {@code DT_NEEDED}.
 * Requiring the file there refuses a launchable instance, which is exactly the failure the
 * monster-mcpe 1.26.60.4 repack produced on a device.
 */
public class RequiredNativeLibrariesTest {

    @Test
    public void pairIpIsRequiredWhenTheBuildNeedsIt() {
        assertTrue(RequiredNativeLibraries.required("1.26.60.4", true)
                .contains("libpairipcore.so"));
    }

    @Test
    public void pairIpIsNotRequiredForAPairIpStrippedRepack() {
        assertFalse(RequiredNativeLibraries.required("1.26.60.4", false)
                .contains("libpairipcore.so"));
    }

    @Test
    public void theOtherGatedLibrariesAreStillRequired() {
        assertTrue(RequiredNativeLibraries.required("1.26.60.4", false)
                .contains("libPlayFabMultiplayer.so"));
        assertTrue(RequiredNativeLibraries.required("1.26.60.4", false)
                .contains("libmaesdk.so"));
    }

    @Test
    public void pairIpIsNotRequiredWhenNeitherTheElfNorThePackageNamesIt() {
        assertFalse(RequiredNativeLibraries.requiredFor("1.26.60.4", false, false)
                .contains("libpairipcore.so"));
    }

    @Test
    public void eitherSourceIsEnoughToRequirePairIp() {
        assertTrue(RequiredNativeLibraries.requiredFor("1.26.60.4", true, false)
                .contains("libpairipcore.so"));
        assertTrue(RequiredNativeLibraries.requiredFor("1.26.60.4", false, true)
                .contains("libpairipcore.so"));
    }
}
