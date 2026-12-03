package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pins the chain that resolves an instance's build.
 *
 * <p>The old fallback was the instance's folder name, which is a UUID for an import. A UUID fails
 * every version gate, so the launcher dropped the Microsoft libraries and the build could not sign
 * in. These tests are the guard that a UUID can never be returned as a version again.
 */
public class BuildVersionResolverTest {

    @Test
    public void aManifestVersionIsUsedAsIsIncludingItsChannel() {
        assertEquals("1.26.60.28_RC3", BuildVersionResolver.resolve("1.26.60.28_RC3", null));
        assertEquals("1.26.60.4-beta", BuildVersionResolver.resolve("1.26.60.4-beta", null));
    }

    @Test
    public void aUuidIsNeverAVersion() {
        String uuid = "f0759466-4bdb-4c2f-a590-fdbab36b96a4";
        assertFalse(BuildVersionResolver.looksLikeVersion(uuid));
        assertNull(BuildVersionResolver.resolve(uuid, null, uuid));
    }

    @Test
    public void unknownIsNeverAVersion() {
        assertFalse(BuildVersionResolver.looksLikeVersion("unknown"));
        assertNull(BuildVersionResolver.resolve("unknown", null, "unknown"));
    }

    @Test
    public void theVersionCodeIsDerivedWhenTheManifestIsUnreadable() {
        assertEquals("1.26.66.01", BuildVersionResolver.fromVersionCode(972606601L));
        assertEquals("1.26.60.04", BuildVersionResolver.fromVersionCode(972606004L));
        assertEquals("1.26.62.01", BuildVersionResolver.fromVersionCode(972606201L));
        assertEquals("1.26.66.01", BuildVersionResolver.resolve(null, 972606601L));
    }

    @Test
    public void aCodeOfAnotherEraIsNotGuessed() {
        assertNull(BuildVersionResolver.fromVersionCode(952101302L));
        assertNull(BuildVersionResolver.fromVersionCode(0L));
    }

    @Test
    public void aDottedTokenInTheNameIsTheLastResort() {
        assertEquals("1.26.62",
                BuildVersionResolver.fromName("minecraft-26-62-arm64-v8a-xbox-26.62"));
        assertEquals("1.26.62", BuildVersionResolver.resolve(null, null,
                "minecraft-26-62-arm64-v8a-xbox-26.62"));
        assertEquals("1.26.62", BuildVersionResolver.fromName("Minecraft 1.26.62"));
    }

    @Test
    public void aBareNumberIsNotADottedToken() {
        // A 9-digit version code in a folder name is not a dotted build and must not be read as one.
        assertNull(BuildVersionResolver.fromName("972606601"));
    }

    @Test
    public void normalizeAddsTheLeadingOne() {
        assertEquals("1.26.62", BuildVersionResolver.normalize("26.62"));
        assertEquals("1.26.62.01", BuildVersionResolver.normalize("1.26.62.01"));
        assertNull(BuildVersionResolver.normalize("minecraft"));
    }

    @Test
    public void theManifestWinsOverTheCodeAndHints() {
        assertEquals("1.26.60.4",
                BuildVersionResolver.resolve("1.26.60.4", 972606601L, "xbox-26.62"));
    }

    @Test
    public void aRealVersionNameIsRecognised() {
        assertTrue(BuildVersionResolver.looksLikeVersion("1.26.62.01"));
        assertTrue(BuildVersionResolver.looksLikeVersion("26.62"));
        assertTrue(BuildVersionResolver.looksLikeVersion("1.21.130.20-beta"));
        assertFalse(BuildVersionResolver.looksLikeVersion(""));
        assertFalse(BuildVersionResolver.looksLikeVersion(null));
    }
}
