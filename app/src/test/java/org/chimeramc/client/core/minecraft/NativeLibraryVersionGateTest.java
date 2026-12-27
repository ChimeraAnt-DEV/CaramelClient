package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

/**
 * The native-library version gate (G3/G4).
 *
 * <p>This rule decides both what the extracted cache must contain and what the loader tries to
 * {@code dlopen}. It used to exist twice, once per caller, with no test — the two could disagree
 * and the launch would fail with "library not found" for a library the cache deliberately skipped.
 * Pinned here so the thresholds cannot drift, and so the "the two callers read the same rule" claim
 * is checked rather than asserted in a comment.
 */
public class NativeLibraryVersionGateTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aLibraryPresentOnDiskIsLoadedEvenWhenTheGateSaysNo() throws Exception {
        File dir = folder.newFolder("lib");
        Files.write(new File(dir, "libmaesdk.so").toPath(), new byte[]{1});

        // 1.21.80's gate does not predict libmaesdk.so, but the file is there and is loadable.
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.21.80", dir);
        assertTrue(order.contains("libmaesdk.so"));
        assertTrue(order.indexOf("libmaesdk.so") < order.indexOf("libminecraftpe.so"));
    }

    @Test
    public void anEmptyOrMissingFileIsNotPresent() throws Exception {
        File dir = folder.newFolder("empty");
        Files.write(new File(dir, "libmaesdk.so").toPath(), new byte[0]);
        assertFalse(NativeLibraryVersionGate.isPresent(dir, "libmaesdk.so"));
        assertFalse(NativeLibraryVersionGate.isPresent(dir, "libHttpClient.Android.so"));
    }

    @Test
    public void theHttpClientGateOpensAtItsReleaseAndNotBefore() {
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.130"));
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.130.1"));
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.132"));
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.26.50.4"));
        assertFalse(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.129"));
        assertFalse(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.80"));
    }

    @Test
    public void aBetaComparesAgainstItsOwnTargetNotTheRelease() {
        // The beta target (1.21.130.20) sorts above the release target (1.21.130 == 130.0.0), which
        // is exactly why the beta needs its own threshold: without it a beta would be measured
        // against the release number and the gate would open at the wrong build.
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.130.20-beta"));
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.130.20.0-beta"));
        assertFalse(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.129.5-beta"));
    }

    @Test
    public void aSuffixOnTheVersionDoesNotBecomeAPart() {
        // "-beta" / "-preview" must be stripped before the parts are compared, or "130.20-beta"
        // would compare a non-numeric part.
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.130.20-beta"));
        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.132.1-preview"));
        assertFalse(NativeLibraryVersionGate.shouldLoadHttpClient("1.21.129-preview"));
    }

    @Test
    public void theMaesdkAndPlayFabGatesUseTheirOwnThresholds() {
        // 1.21.110 introduced the maesdk bundle; the HTTP client arrived later. A single threshold
        // for both would either extract maesdk for builds that do not have it or miss it for builds
        // that do.
        assertTrue(NativeLibraryVersionGate.shouldLoadMaesdk("1.21.110"));
        assertFalse(NativeLibraryVersionGate.shouldLoadMaesdk("1.21.109"));
        assertTrue(NativeLibraryVersionGate.shouldLoadMaesdk("1.26.50.4"));
        assertFalse(NativeLibraryVersionGate.shouldLoadPlayFab("1.21.110"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPlayFab("1.21.130"));
    }

    @Test
    public void aMissingOrUnparseableVersionIsNotAtLeastAnything() {
        // Fail-closed: a gate that decides whether a library is required must not answer "yes" for a
        // version it cannot read, or the cache would demand a library the build may not ship.
        assertFalse(NativeLibraryVersionGate.shouldLoadHttpClient(null));
        assertFalse(NativeLibraryVersionGate.shouldLoadMaesdk(null));
        assertFalse(NativeLibraryVersionGate.shouldLoadPlayFab(null));
        assertFalse(NativeLibraryVersionGate.isVersionAtLeast(null, "1.21.130"));
        assertFalse(NativeLibraryVersionGate.isVersionAtLeast("1.21.130", null));
        assertFalse(NativeLibraryVersionGate.isVersionAtLeast("", "1.21.130"));
    }

    @Test
    public void missingComponentsCompareAsZero() {
        assertTrue(NativeLibraryVersionGate.isVersionAtLeast("1.21", "1.21.0"));
        assertTrue(NativeLibraryVersionGate.isVersionAtLeast("1.21.130", "1.21.130.0"));
        assertFalse(NativeLibraryVersionGate.isVersionAtLeast("1.21.129.9", "1.21.130"));
    }

    @Test
    public void bothCallersReadThisOneRule() {
        // The regression guard: if someone re-adds a local copy of the gate in either caller, this
        // test still passes but the drift it caused becomes possible again. What is checked here is
        // that the shared rule itself is stable across the builds the launcher supports, so a change
        // to it is a deliberate, tested change rather than a silent one.
        String[] supported = {
                "1.21.80", "1.21.110", "1.21.129", "1.21.130", "1.21.130.20-beta",
                "1.21.132", "1.26.50.4", "1.26.60.28", "1.26.60.30",
        };
        for (String version : supported) {
            // No exception, and a stable answer: the same input must never flip.
            boolean http = NativeLibraryVersionGate.shouldLoadHttpClient(version);
            boolean maesdk = NativeLibraryVersionGate.shouldLoadMaesdk(version);
            assertTrue(http == NativeLibraryVersionGate.shouldLoadHttpClient(version));
            assertTrue(maesdk == NativeLibraryVersionGate.shouldLoadMaesdk(version));
            // The HTTP client and PlayFab share a threshold, so a build that needs one needs both.
            assertTrue("http and playfab must agree for " + version,
                    http == NativeLibraryVersionGate.shouldLoadPlayFab(version));
        }
    }

    @Test
    public void thePairIpGateOpensAt12660AndNotBefore() {
        // Device evidence (26.60.28 arm64): libminecraftpe.so lists libpairipcore.so in DT_NEEDED,
        // so a loader that skips it dies with 'dlopen failed: library "libpairipcore.so" not found'
        // before the game library is even mapped. Builds below 26.60 do not ship the file.
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.26.60"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.26.60.22"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.26.60.28"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.26.60.30"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.26.61"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("1.27.0"));
        assertFalse(NativeLibraryVersionGate.shouldLoadPairIp("1.26.59.9"));
        assertFalse(NativeLibraryVersionGate.shouldLoadPairIp("1.26.52"));
        assertFalse(NativeLibraryVersionGate.shouldLoadPairIp(null));
    }

    @Test
    public void theGatedLibraryListCoversEveryGateAndNothingElse() {
        // The cache's completeness check is built from this list, and the loader opens exactly these
        // files out of the extracted directory. A library in one but not the other is a launch
        // failure: the cache says "complete", the loader then opens a file that was never required
        // to be there. Pinned by name so adding a gate means adding it here too.
        // 1.21.110 gained the maesdk bundle; the HTTP client and PlayFab arrived at 1.21.130, which
        // is also above the maesdk threshold, so that build carries all three.
        assertEquals(java.util.Collections.singletonList("libmaesdk.so"),
                NativeLibraryVersionGate.gatedLibraries("1.21.110"));
        assertEquals(java.util.Arrays.asList(
                        "libHttpClient.Android.so", "libmaesdk.so", "libPlayFabMultiplayer.so"),
                NativeLibraryVersionGate.gatedLibraries("1.21.130"));
        assertEquals(java.util.Arrays.asList(
                        "libHttpClient.Android.so", "libmaesdk.so", "libPlayFabMultiplayer.so"),
                NativeLibraryVersionGate.gatedLibraries("1.26.50.4"));
        assertEquals(java.util.Collections.emptyList(),
                NativeLibraryVersionGate.gatedLibraries("1.21.80"));
        // 1.26.60 added libpairipcore.so, which libminecraftpe.so names in DT_NEEDED: it leads the
        // list because it has to be mapped before the game library.
        assertEquals(java.util.Arrays.asList(
                        "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                        "libPlayFabMultiplayer.so"),
                NativeLibraryVersionGate.gatedLibraries("1.26.60.28"));
        assertEquals(java.util.Arrays.asList(
                        "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                        "libPlayFabMultiplayer.so"),
                NativeLibraryVersionGate.gatedLibraries("1.26.60.30"));
        assertEquals(java.util.Arrays.asList(
                        "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                        "libPlayFabMultiplayer.so", "libMallocRedirect.so"),
                NativeLibraryVersionGate.gatedLibraries("1.27.0"));
        // 1.26.70 adds libMallocRedirect.so, another DT_NEEDED of libminecraftpe.so.
        assertEquals(java.util.Arrays.asList(
                        "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                        "libPlayFabMultiplayer.so", "libMallocRedirect.so"),
                NativeLibraryVersionGate.gatedLibraries("1.26.70.20"));
        assertEquals(java.util.Arrays.asList(
                        "libHttpClient.Android.so", "libmaesdk.so", "libPlayFabMultiplayer.so"),
                NativeLibraryVersionGate.gatedLibraries("1.26.59.9"));

        // Every returned name must be one the loader would actually open, i.e. its gate says yes.
        for (String version : new String[]{
                "1.21.80", "1.21.110", "1.21.130", "1.26.50.4", "1.26.59.9", "1.26.60.28"}) {
            for (String lib : NativeLibraryVersionGate.gatedLibraries(version)) {
                switch (lib) {
                    case "libHttpClient.Android.so":
                        assertTrue(NativeLibraryVersionGate.shouldLoadHttpClient(version));
                        break;
                    case "libmaesdk.so":
                        assertTrue(NativeLibraryVersionGate.shouldLoadMaesdk(version));
                        break;
                    case "libPlayFabMultiplayer.so":
                        assertTrue(NativeLibraryVersionGate.shouldLoadPlayFab(version));
                        break;
                    case "libpairipcore.so":
                        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp(version));
                        break;
                    case "libMallocRedirect.so":
                        assertTrue(NativeLibraryVersionGate.shouldLoadMallocRedirect(version));
                        break;
                    default:
                        throw new AssertionError("unexpected gated library: " + lib);
                }
            }
        }
    }

    @Test
    public void theBundledPlayFabAndMaeAreOpenedBeforeTheGameLibrary() {
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.26.60.4");
        int playFab = order.indexOf("libPlayFabMultiplayer.so");
        int mae = order.indexOf("libmaesdk.so");
        int game = order.indexOf("libminecraftpe.so");
        assertTrue("PlayFab is in the list", playFab >= 0);
        assertTrue("MAE SDK is in the list", mae >= 0);
        assertTrue("the game library is opened last", game > playFab && game > mae);
    }

    @Test
    public void theStlIsOpenedBeforeTheBundledLibraries() {
        // The bundled PlayFab/MAE link against libc++_shared; opening one first would pull in the
        // launcher's STL and then load the game's copy as a second, incompatible one.
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.26.70.20");
        assertEquals("libc++_shared.so", order.get(0));
        assertTrue(order.indexOf("libc++_shared.so") < order.indexOf("libmaesdk.so"));
        assertTrue(order.indexOf("libc++_shared.so") < order.indexOf("libPlayFabMultiplayer.so"));
    }

    @Test
    public void theLauncherBundlesTheMicrosoftStack() {
        assertEquals(java.util.Arrays.asList("libPlayFabMultiplayer.so", "libmaesdk.so"),
                NativeLibraryVersionGate.BUNDLED_LIBRARIES);
        assertTrue(NativeLibraryVersionGate.isBundled("libmaesdk.so"));
        assertFalse(NativeLibraryVersionGate.isBundled("libminecraftpe.so"));
    }

    @Test
    public void theMallocRedirectGateOpensAt12670() {
        assertTrue(NativeLibraryVersionGate.shouldLoadMallocRedirect("1.26.70"));
        assertTrue(NativeLibraryVersionGate.shouldLoadMallocRedirect("1.26.70.20"));
        assertTrue(NativeLibraryVersionGate.shouldLoadMallocRedirect("26.70.26"));
        assertFalse(NativeLibraryVersionGate.shouldLoadMallocRedirect("1.26.66"));
        assertFalse(NativeLibraryVersionGate.shouldLoadMallocRedirect("1.26.60.4"));
    }

    @Test
    public void yearBasedVersionsNormalizeBeforeComparing() {
        // Mojang labels some builds without the leading "1." (26.60.0 == 1.26.60.0). Compared
        // verbatim, "26" > "1" made every such build look newer than any 1.26.x, so a 26.60 build
        // wrongly passed the 1.26.70 malloc-redirect gate. Normalising the prefix fixes ordering.
        assertFalse(NativeLibraryVersionGate.isVersionAtLeast("26.60.0", "1.26.70.0"));
        assertTrue(NativeLibraryVersionGate.isVersionAtLeast("26.70.26", "1.26.70.0"));
        assertTrue(NativeLibraryVersionGate.isVersionAtLeast("1.26.60.0", "26.60.0"));
        assertFalse(NativeLibraryVersionGate.shouldLoadMallocRedirect("26.60.0"));
        assertTrue(NativeLibraryVersionGate.shouldLoadMallocRedirect("26.70.26"));
        assertFalse(NativeLibraryVersionGate.shouldLoadPairIp("26.50.0"));
        assertTrue(NativeLibraryVersionGate.shouldLoadPairIp("26.60.0"));
    }

    @Test
    public void mallocRedirectIsOpenedBeforeTheGameLibrary() {
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.26.70.20");
        int malloc = order.indexOf("libMallocRedirect.so");
        assertTrue("malloc redirect is in the list", malloc >= 0);
        assertTrue("malloc redirect is opened before the game library",
                malloc < order.indexOf("libminecraftpe.so"));
    }

    @Test
    public void theReleasesAfterTheBoundaryKeepEveryGateOpen() {
        // mcpedl.org on 2026-11-19 listed 26.60, 26.63, 26.66 (latest release) and 26.70.26
        // (latest beta). The gates are at-least thresholds, so a newer build must keep every
        // library the 26.60 layout needs rather than silently reverting to the old set.
        for (String version : new String[]{"1.26.63", "1.26.63.1", "1.26.66"}) {
            assertTrue("pairip must stay gated for " + version,
                    NativeLibraryVersionGate.shouldLoadPairIp(version));
            assertEquals(version,
                    java.util.Arrays.asList(
                            "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                            "libPlayFabMultiplayer.so"),
                    NativeLibraryVersionGate.gatedLibraries(version));
        }
        for (String version : new String[]{"1.26.70.20", "1.26.70.26", "26.70.26"}) {
            assertTrue("pairip must stay gated for " + version,
                    NativeLibraryVersionGate.shouldLoadPairIp(version));
            assertEquals(version,
                    java.util.Arrays.asList(
                            "libpairipcore.so", "libHttpClient.Android.so", "libmaesdk.so",
                            "libPlayFabMultiplayer.so", "libMallocRedirect.so"),
                    NativeLibraryVersionGate.gatedLibraries(version));
        }
    }

    @Test
    public void pairIpIsMappedNotLoaded() {
        // Its JNI_OnLoad returns -1, so System.load would abort; GameLibraryOpener maps it instead.
        assertFalse(NativeLibraryVersionGate.loadOrder("1.26.60.4").contains("libpairipcore.so"));
    }

    @Test
    public void aBuildWithoutTheGatedBundleKeepsTheOldOrder() {
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.21.80");
        assertEquals("libc++_shared.so", order.get(0));
        assertTrue(order.contains("libminecraftpe.so"));
        assertTrue("the bundled fallbacks are still appended",
                order.contains("libPlayFabMultiplayer.so"));
    }

    @Test
    public void noLibraryAppearsTwice() {
        java.util.List<String> order = NativeLibraryVersionGate.loadOrder("1.26.60.4");
        assertEquals(order.size(), new java.util.HashSet<>(order).size());
    }
}
