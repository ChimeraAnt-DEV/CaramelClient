package org.chimeramc.client.core.berry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pins the bundled BerryAPI script against the loader's rules, on the JVM.
 *
 * <p>The loader refuses a script whose {@code source_sha256} does not match the entry file or whose
 * Ed25519 signature does not verify against the key shipped in {@code res/raw}. Both failures look
 * like "the HUD silently disappeared" on a device, because the game then runs with no script and no
 * error the user ever sees. Editing {@code main.luau} without re-running
 * {@code tools/berry-sign.py} therefore fails here instead.
 */
public class BundledBerryScriptTest {

    private static final String SCRIPTS = "src/main/assets/berry/scripts";
    private static final String PUBKEY = "src/main/res/raw/berry_script_pubkey.txt";

    private static File dir() {
        for (File f : new File[]{
                new File(SCRIPTS), new File("../app/" + SCRIPTS), new File("app/" + SCRIPTS)}) {
            if (f.isDirectory()) return f;
        }
        return null;
    }

    private static File pubkeyFile() {
        for (File f : new File[]{
                new File(PUBKEY), new File("../app/" + PUBKEY), new File("app/" + PUBKEY)}) {
            if (f.isFile()) return f;
        }
        return null;
    }

    private static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static List<String> capabilities(String json) {
        Matcher m = Pattern.compile("\"capabilities\"\\s*:\\s*\\[([^\\]]*)\\]", Pattern.DOTALL)
                .matcher(json);
        if (!m.find()) return null;
        List<String> out = new ArrayList<>();
        Matcher item = Pattern.compile("\"([^\"]+)\"").matcher(m.group(1));
        while (item.find()) out.add(item.group(1));
        Collections.sort(out);
        return out;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** The X.509 SubjectPublicKeyInfo prefix for Ed25519 (RFC 8410, id-Ed25519 OID). */
    private static PublicKey ed25519PublicKey(String hexKey) throws Exception {
        byte[] raw = unhex(hexKey);
        byte[] prefix = unhex("302a300506032b6570032100");
        byte[] der = new byte[prefix.length + raw.length];
        System.arraycopy(prefix, 0, der, 0, prefix.length);
        System.arraycopy(raw, 0, der, prefix.length, raw.length);
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
    }

    @Test
    public void bundledScriptIsSignedByTheShippedKey() throws Exception {
        File dir = dir();
        File pub = pubkeyFile();
        assumeTrue("bundled script or publisher key missing", dir != null && pub != null);

        String json = new String(Files.readAllBytes(new File(dir, "manifest.json").toPath()),
                StandardCharsets.UTF_8);
        String entry = field(json, "entry");
        String sourceHash = field(json, "source_sha256");
        String payloadHash = field(json, "payload_hash");
        String signature = field(json, "signature");
        List<String> caps = capabilities(json);

        assertEquals("ed25519", field(json, "signature_algo"));
        assertTrue("entry file must exist", new File(dir, entry).isFile());
        assertTrue("a manifest without a source hash is refused by the loader",
                sourceHash != null && sourceHash.length() == 64);
        assertTrue("the HUD needs the hud capability", caps != null && caps.contains("hud"));
        assertTrue(caps != null && caps.contains("fileio"));

        byte[] source = Files.readAllBytes(new File(dir, entry).toPath());
        assertEquals("source_sha256 does not match the entry file: re-run tools/berry-sign.py",
                sha256Hex(source), sourceHash);

        StringBuilder payload = new StringBuilder("berry-manifest-v1\n");
        payload.append("name=").append(field(json, "name")).append('\n');
        payload.append("version=").append(field(json, "version")).append('\n');
        payload.append("entry=").append(entry).append('\n');
        payload.append("author=").append(field(json, "author")).append('\n');
        payload.append("capabilities=").append(String.join(",", caps)).append('\n');
        payload.append("source_sha256=").append(sourceHash).append('\n');
        String apiVersion = field(json, "api_version");
        if (apiVersion != null) payload.append("api_version=").append(apiVersion).append('\n');

        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(payload.toString().getBytes(StandardCharsets.UTF_8));
        assertEquals("payload_hash does not match the canonical payload", hex(digest), payloadHash);

        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(ed25519PublicKey(new String(Files.readAllBytes(pub.toPath()),
                StandardCharsets.UTF_8).trim()));
        verifier.update(digest);
        assertTrue("signature does not verify against res/raw/berry_script_pubkey: re-sign it",
                verifier.verify(unhex(signature)));
    }

    @Test
    public void hudScriptSurvivesAMissingArmourFractionAndARaisingBinding() throws Exception {
        File dir = dir();
        assumeTrue("bundled script missing", dir != null);
        String source = new String(Files.readAllBytes(new File(dir, "main.luau").toPath()),
                StandardCharsets.UTF_8);
        // The host derives `fraction`, but a build may report only the durability pair; comparing
        // the derived field directly faults the frame when it is absent.
        assertTrue(source.contains("piece.max_durability"));
        assertFalse(source.contains("piece.fraction < "));
        assertTrue("a raising binding must not kill the HUD", source.contains("pcall(update)"));
        assertTrue(source.contains("return {"));
    }
}
