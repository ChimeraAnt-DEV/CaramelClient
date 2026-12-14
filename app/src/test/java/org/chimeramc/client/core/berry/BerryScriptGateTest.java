package org.chimeramc.client.core.berry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/**
 * The approval gate's rules, exercised on real files.
 *
 * <p>These are the rules that decide whether code the launcher did not write runs inside the game,
 * so each test names the mistake it prevents rather than the method it calls.
 */
public class BerryScriptGateTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final String ENTRY = "on_load(function() end)\n";

    private File stage(String capabilities, String sourceHash) throws Exception {
        File dir = temp.newFolder();
        String manifest = "{\n"
                + "  \"name\": \"third-party\",\n"
                + "  \"version\": \"2.0.0\",\n"
                + "  \"author\": \"someone\",\n"
                + "  \"entry\": \"main.luau\",\n"
                + "  \"capabilities\": [" + capabilities + "]"
                + (sourceHash == null ? "" : ",\n  \"source_sha256\": \"" + sourceHash + "\"")
                + "\n}\n";
        Files.write(new File(dir, "manifest.json").toPath(),
                manifest.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "main.luau").toPath(), ENTRY.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private File stageShipped(String capabilities) throws Exception {
        File dir = stage(capabilities, "abc123");
        BerryScriptGate.recordShipped(dir);
        return dir;
    }

    @Test
    public void aScriptWithNoApprovalIsMovedOutOfTheScriptDirectory() throws Exception {
        File dir = stage("\"fileio\"", "abc123");
        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, false, Set.of());

        assertFalse(outcome.allowed);
        assertNotNull(outcome.refusedTo);
        assertFalse("the loader must find no manifest", new File(dir, "manifest.json").exists());
        assertFalse("the entry goes with it", new File(dir, "main.luau").exists());
        assertTrue(new File(outcome.refusedTo, "manifest.json").isFile());
        assertTrue(new File(outcome.refusedTo, "refusal.txt").isFile());
    }

    @Test
    public void theRefusalSaysWhichCapabilityWasNotApproved() throws Exception {
        File dir = stage("\"fileio\", \"network:example.com\"", "abc123");
        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, false, Set.of("fileio"));

        assertFalse(outcome.allowed);
        assertEquals(List.of("network"), outcome.policy.pending);
        assertTrue(outcome.reason, outcome.reason.contains("network"));
    }

    @Test
    public void approvingEveryDeclaredCapabilityLetsTheScriptRun() throws Exception {
        File dir = stage("\"fileio\", \"hud\"", "abc123");
        BerryScriptGate.Outcome outcome =
                BerryScriptGate.enforce(dir, false, Set.of("fileio", "hud"));

        assertTrue(outcome.allowed);
        assertTrue(new File(dir, "manifest.json").isFile());
        assertNull(outcome.refusedTo);
    }

    @Test
    public void anApprovalDoesNotSurviveAnEditToTheEntry() throws Exception {
        File dir = stageShipped("\"fileio\"");
        assertTrue("the shipped payload runs with no prompt",
                BerryScriptGate.enforce(dir, false, Set.of()).firstParty);

        Files.write(new File(dir, "main.luau").toPath(),
                "os.execute('anything')\n".getBytes(StandardCharsets.UTF_8));

        BerryScriptGate.Outcome after = BerryScriptGate.enforce(dir, false, Set.of());
        assertFalse("an edit makes the payload a stranger again", after.firstParty);
        assertFalse("and a stranger needs approval", after.allowed);
        assertEquals(List.of("fileio"), after.policy.pending);
    }

    @Test
    public void theBundledPayloadRunsWithoutAPrompt() throws Exception {
        File dir = stageShipped("\"fileio\", \"hud\"");
        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, false, Set.of());

        assertTrue(outcome.allowed);
        assertTrue(outcome.firstParty);
        assertTrue(outcome.reason.contains("First-party"));
    }

    @Test
    public void anUnknownCapabilityIsRefusedEvenWhenEverythingKnownIsApproved() throws Exception {
        File dir = stage("\"fileio\", \"telepathy\"", "abc123");
        BerryScriptGate.Outcome outcome =
                BerryScriptGate.enforce(dir, false, Set.of("fileio", "telepathy"));

        assertFalse(outcome.allowed);
        assertEquals(List.of("telepathy"), outcome.policy.unknown);
        assertTrue(outcome.reason, outcome.reason.contains("does not know"));
    }

    @Test
    public void aDebugBuildSaysItsGateIsNotABoundary() throws Exception {
        File dir = stage("\"network\"", "abc123");
        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, true, Set.of());

        assertTrue(outcome.allowed);
        assertTrue(outcome.reason, outcome.reason.contains("Debug build"));
        assertTrue(new File(dir, "manifest.json").isFile());
    }

    @Test
    public void aScopeIsDescribedRatherThanDropped() {
        assertEquals("Connect to example.com.",
                BerryCapabilityPolicy.describe("network:example.com"));
        assertEquals("network", BerryCapabilityPolicy.kindOf("network:example.com"));
        assertEquals("example.com", BerryCapabilityPolicy.scopeOf("network:example.com"));
    }

    @Test
    public void firstPartyGrantsEveryDeclaredKindWithoutTouchingTheStore() {
        BerryCapabilityPolicy.Result result = BerryCapabilityPolicy.evaluate(
                true, List.of("fileio", "hud", "packets"), Set.of());

        assertTrue(result.allowed);
        assertTrue(result.pending.isEmpty());
        assertEquals(List.of("fileio", "hud", "packets"), result.declared);
    }

    @Test
    public void anUnreadableManifestIsLeftForTheLoaderToRefuse() throws Exception {
        File dir = temp.newFolder();
        Files.write(new File(dir, "manifest.json").toPath(), "not json".getBytes(
                StandardCharsets.UTF_8));

        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, false, Set.of());

        assertTrue("the loader's own error is more useful than a launcher refusal", outcome.allowed);
        assertNull(outcome.manifest);
        assertTrue(new File(dir, "manifest.json").isFile());
    }

    @Test
    public void anEmptyDirectoryIsNotFirstParty() throws Exception {
        File dir = temp.newFolder();
        assertFalse("two missing hashes are equal; that must not mean \"ours\"",
                BerryScriptGate.isFirstParty(dir));
        BerryScriptGate.enforce(dir, false, Set.of());
        assertFalse(BerryScriptGate.isFirstParty(dir));
    }

    @Test
    public void aRefusedScriptStaysVisibleSoItCanStillBeApproved() throws Exception {
        File dir = stage("\"fileio\"", "abc123");
        BerryScriptGate.enforce(dir, false, Set.of());

        BerryScriptManifest seen = BerryScriptGate.peek(dir);
        assertNotNull("the screen must still name the script it refused", seen);
        assertEquals("third-party", seen.name);
        assertTrue(BerryScriptGate.lastRefusal(dir).contains("fileio"));
    }

    @Test
    public void approvingARefusedScriptPutsItBack() throws Exception {
        File dir = stage("\"fileio\"", "abc123");
        BerryScriptGate.enforce(dir, false, Set.of());

        File from = BerryScriptGate.restoreApproved(dir, Set.of("fileio"));

        assertNotNull(from);
        assertTrue(new File(dir, "manifest.json").isFile());
        assertTrue(new File(dir, "main.luau").isFile());
        assertTrue(BerryScriptGate.enforce(dir, false, Set.of("fileio")).allowed);
    }

    @Test
    public void aPartialApprovalDoesNotRestoreAnything() throws Exception {
        File dir = stage("\"fileio\", \"hud\"", "abc123");
        BerryScriptGate.enforce(dir, false, Set.of());

        assertNull(BerryScriptGate.restoreApproved(dir, Set.of("fileio")));
        assertFalse(new File(dir, "manifest.json").exists());
    }

    @Test
    public void restoringNeverOverwritesAScriptStagedSince() throws Exception {
        File dir = stage("\"fileio\"", "abc123");
        BerryScriptGate.enforce(dir, false, Set.of());
        Files.write(new File(dir, "manifest.json").toPath(),
                "{\"name\":\"newer\",\"entry\":\"main.luau\",\"capabilities\":[]}"
                        .getBytes(StandardCharsets.UTF_8));

        assertNull(BerryScriptGate.restoreApproved(dir, Set.of("fileio")));
        assertEquals("newer", BerryScriptGate.peek(dir).name);
    }

    @Test
    public void aFreshInstanceReceivesTheBundledScript() throws Exception {
        assertTrue(BerryScriptGate.mayReplaceStaged(temp.newFolder()));
    }

    @Test
    public void anUntouchedCopyFromAnOlderBuildIsReplacedOnUpdate() throws Exception {
        File dir = stageShipped("\"hud\"");
        assertTrue(BerryScriptGate.mayReplaceStaged(dir));
    }

    @Test
    public void anEditedCopyIsNeverOverwritten() throws Exception {
        File dir = stageShipped("\"hud\"");
        Files.write(new File(dir, "main.luau").toPath(),
                "print('mine')\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(BerryScriptGate.mayReplaceStaged(dir));
    }

    @Test
    public void aScriptDroppedInWithoutAShippedHashIsNeverOverwritten() throws Exception {
        File dir = stage("\"hud\"", "abc123");
        assertFalse("the launcher has never shipped anything here",
                BerryScriptGate.mayReplaceStaged(dir));
    }

    @Test
    public void anEmptyDirectoryIsNotAScript() throws Exception {
        File dir = temp.newFolder();
        BerryScriptGate.Outcome outcome = BerryScriptGate.enforce(dir, false, Set.of());

        assertTrue(outcome.allowed);
        assertTrue(outcome.noScript());
        assertEquals("", BerryScriptGate.lastRefusal(dir));
    }
}
