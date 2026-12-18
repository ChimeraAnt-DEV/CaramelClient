package org.chimeramc.client.core.packguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;

public class PackGuardEnforcerTest {
    private static final String BUILT_IN = "6f2b1c8a-4d3e-4b7a-9c21-8f5e0d7a3b10";
    private static final String SMALL = "11111111-1111-1111-1111-111111111111";
    private static final String HUGE = "22222222-2222-2222-2222-222222222222";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void aBlockedPackIsRemovedFromTheGlobalAndWorldListsButItsFilesStay() throws Exception {
        File root = temp.newFolder("root");
        File minecraftPe = new File(root, "minecraftpe");
        assertTrue(minecraftPe.mkdirs());
        writeJson(new File(minecraftPe, "global_resource_packs.json"), new JSONArray()
                .put(entry(BUILT_IN))
                .put(entry(SMALL))
                .put(entry(HUGE)));

        File resourcePacks = new File(root, "resource_packs");
        writePack(resourcePacks, "builtin", BUILT_IN, 64, 64);
        writePack(resourcePacks, "small", SMALL, 64, 64);
        writePack(resourcePacks, "huge", HUGE, 100000, 100000);

        File world = new File(root, "minecraftWorlds/world");
        assertTrue(world.mkdirs());
        writeJson(new File(world, "world_resource_packs.json"),
                new JSONArray().put(entry(SMALL)).put(entry(HUGE)));

        PackGuardEnforcer.Result result = PackGuardEnforcer.enforce(null, root);

        assertTrue("the huge pack is over every budget", result.blocked >= 1);
        JSONArray global = readJson(new File(minecraftPe, "global_resource_packs.json"));
        assertTrue(contains(global, BUILT_IN));
        assertTrue(contains(global, SMALL));
        assertFalse("the over-budget pack must be disabled", contains(global, HUGE));
        assertTrue("disabling must not delete the pack files",
                new File(resourcePacks, "huge/manifest.json").isFile());

        JSONArray worldList = readJson(new File(world, "world_resource_packs.json"));
        assertFalse(contains(worldList, HUGE));
        assertTrue(contains(worldList, SMALL));
        assertEquals("the built-in UI pack must win the world list",
                BUILT_IN, worldList.getJSONObject(0).getString("pack_id"));
        assertTrue(new File(minecraftPe, "packguard_report.json").isFile());
    }

    @Test
    public void aServerPackActiveOnlyInAWorldIsStillInspected() throws Exception {
        File root = temp.newFolder("root3");
        File minecraftPe = new File(root, "minecraftpe");
        assertTrue(minecraftPe.mkdirs());
        writeJson(new File(minecraftPe, "global_resource_packs.json"),
                new JSONArray().put(entry(SMALL)));
        File resourcePacks = new File(root, "resource_packs");
        writePack(resourcePacks, "small", SMALL, 64, 64);
        writePack(resourcePacks, "server", HUGE, 100000, 100000);
        File world = new File(root, "minecraftWorlds/server");
        assertTrue(world.mkdirs());
        // A server downloads its pack into the world list, not the global list.
        writeJson(new File(world, "world_resource_packs.json"),
                new JSONArray().put(entry(SMALL)).put(entry(HUGE)));

        PackGuardEnforcer.Result result = PackGuardEnforcer.enforce(null, root);

        assertTrue("the server pack must be inspected", result.checked >= 2);
        assertTrue("the server pack must be blocked", result.blocked >= 1);
        JSONArray worldList = readJson(new File(world, "world_resource_packs.json"));
        assertFalse(contains(worldList, HUGE));
        assertTrue(contains(worldList, SMALL));
    }

    @Test
    public void theBuiltInPackIsAlwaysKept() throws Exception {
        File root = temp.newFolder("root2");
        File minecraftPe = new File(root, "minecraftpe");
        assertTrue(minecraftPe.mkdirs());
        writeJson(new File(minecraftPe, "global_resource_packs.json"),
                new JSONArray().put(entry(BUILT_IN)));
        PackGuardEnforcer.Result result = PackGuardEnforcer.enforce(null, root);
        assertEquals(0, result.checked);
        assertTrue(contains(readJson(new File(minecraftPe, "global_resource_packs.json")),
                BUILT_IN));
    }

    @Test
    public void theSummaryNamesTheEngineThatAnswered() throws Exception {
        File root = temp.newFolder("root3");
        File minecraftPe = new File(root, "minecraftpe");
        assertTrue(minecraftPe.mkdirs());
        writeJson(new File(minecraftPe, "global_resource_packs.json"),
                new JSONArray().put(entry(SMALL)));
        writePack(new File(root, "resource_packs"), "small", SMALL, 64, 64);

        PackGuardEnforcer.Result result = PackGuardEnforcer.enforce(null, root);
        assertEquals(1, result.checked);
        // libcaramel_packguard.so is not on java.library.path in a JVM test, so the Java
        // inspector answers; the point is that the summary says which one did.
        assertEquals(PackGuardReport.ENGINE_JAVA, result.engine());
        assertTrue(result.summary(), result.summary().contains("engine java"));

        JSONObject written = new JSONObject(new String(java.nio.file.Files.readAllBytes(
                new File(minecraftPe, "packguard_report.json").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1, written.optInt("checked"));
        assertEquals(0, written.optInt("native_checked"));
    }

    @Test
    public void theEngineNameCoversNoneNativeJavaAndMixed() {
        assertEquals("none", PackGuardReport.engineName(0, 0));
        assertEquals(PackGuardReport.ENGINE_NATIVE, PackGuardReport.engineName(4, 4));
        assertEquals(PackGuardReport.ENGINE_JAVA, PackGuardReport.engineName(4, 0));
        assertEquals("mixed", PackGuardReport.engineName(4, 1));
    }

    private static JSONObject entry(String uuid) throws Exception {
        JSONObject entry = new JSONObject();
        entry.put("pack_id", uuid);
        entry.put("version", new JSONArray().put(1).put(0).put(0));
        return entry;
    }

    private static void writePack(File root, String name, String uuid, int width, int height)
            throws Exception {
        File dir = new File(root, name);
        assertTrue(dir.mkdirs());
        JSONObject manifest = new JSONObject();
        JSONObject header = new JSONObject();
        header.put("uuid", uuid);
        header.put("version", new JSONArray().put(1).put(0).put(0));
        manifest.put("format_version", 2);
        manifest.put("header", header);
        writeJson(new File(dir, "manifest.json"), manifest);

        File textures = new File(dir, "textures/ui");
        assertTrue(textures.mkdirs());
        byte[] png = new byte[24];
        png[0] = (byte) 0x89;
        png[1] = 'P';
        png[2] = 'N';
        png[3] = 'G';
        png[4] = 0x0d;
        png[5] = 0x0a;
        png[6] = 0x1a;
        png[7] = 0x0a;
        png[12] = 'I';
        png[13] = 'H';
        png[14] = 'D';
        png[15] = 'R';
        writeInt(png, 16, width);
        writeInt(png, 20, height);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(textures, "one.png"))) {
            out.write(png);
        }
    }

    private static void writeInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >>> 24);
        bytes[offset + 1] = (byte) (value >>> 16);
        bytes[offset + 2] = (byte) (value >>> 8);
        bytes[offset + 3] = (byte) value;
    }

    private static void writeJson(File file, Object value) throws Exception {
        try (FileWriter writer = new FileWriter(file, false)) {
            writer.write(value.toString());
        }
    }

    private static JSONArray readJson(File file) throws Exception {
        String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        Object parsed = new org.json.JSONTokener(text).nextValue();
        return parsed instanceof JSONArray ? (JSONArray) parsed : new JSONArray();
    }

    private static boolean contains(JSONArray array, String uuid) {
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry != null && uuid.equals(entry.optString("pack_id"))) return true;
        }
        return false;
    }
}
