package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The in-game loading UI ships, is a real resource pack, and is installed above the default UI.
 *
 * <p>Two failures are invisible without a device: a pack whose manifest is not a resources module
 * (the game silently ignores it) and a pack placed below another active pack, which lets the
 * default loading screen win. Both are pinned against the real asset files.
 */
public class CaramelLoadingUiPackTest {

    private static final Path ROOT = findRoot();
    private static final Path PACK = ROOT.resolve("app/src/main/assets/caramel_loading_ui");
    private static final Pattern TEXTURE =
            Pattern.compile("\"textures/ui/([a-z0-9_]+)\"");

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void theBuiltInPackIsAValidResourcesModule() throws IOException {
        JsonObject manifest = JsonParser.parseString(read(PACK.resolve("manifest.json")))
                .getAsJsonObject();
        assertEquals(2, manifest.get("format_version").getAsInt());
        JsonObject header = manifest.getAsJsonObject("header");
        JsonArray modules = manifest.getAsJsonArray("modules");
        assertEquals(1, modules.size());
        JsonObject module = modules.get(0).getAsJsonObject();
        assertEquals("resources", module.get("type").getAsString());
        assertNotEquals("the module uuid must differ from the header uuid",
                header.get("uuid").getAsString(), module.get("uuid").getAsString());
        assertEquals(3, header.getAsJsonArray("version").size());
        assertEquals(3, module.getAsJsonArray("version").size());
    }

    @Test
    public void everyTextureTheScreenNamesShips() throws IOException {
        String screen = read(PACK.resolve("ui/progress_screen.json"));
        Matcher matcher = TEXTURE.matcher(screen);
        int found = 0;
        while (matcher.find()) {
            found++;
            Path texture = PACK.resolve("textures/ui/" + matcher.group(1) + ".png");
            assertTrue(matcher.group(1) + " is named by the screen but not shipped",
                    Files.isRegularFile(texture));
            assertTrue(matcher.group(1) + " is suspiciously small to be art",
                    Files.size(texture) > 500L);
        }
        assertTrue("the screen must reference the Caramel textures", found >= 4);
    }

    @Test
    public void theScreenIsOffsetFreeAndOverridesTheProgressNamespace() throws IOException {
        String screen = read(PACK.resolve("ui/progress_screen.json"));
        assertFalse("the JSON UI pack must not carry native offsets",
                screen.toLowerCase(java.util.Locale.ROOT).contains("libminecraftpe"));
        JsonObject document = JsonParser.parseString(screen).getAsJsonObject();
        // A resource pack cannot register a custom renderer. Naming one that the engine does not
        // know draws nothing (the broken loading screen), so every control uses image primitives.
        assertFalse("the pack must not name an unregistered custom renderer",
                screen.contains("gradient_renderer"));
        assertFalse("the pack must not replace vanilla's custom progress renderer with an unknown one",
                screen.contains("progress_bar_renderer"));
        assertEquals("progress", document.get("namespace").getAsString());
        JsonObject root = document.getAsJsonObject("progress_screen@common.base_screen");
        assertTrue("the loading screen must route to the Caramel content",
                root.get("$screen_content").getAsString()
                        .equals("progress.caramel_progress_content"));
        // World loading is full-screen and inherits this screen, so it gets the same branded
        // content. The small in-game modal keeps a compact layout of its own: redirecting it at the
        // full-screen content is what made the progress dialog look broken. Both screens must be
        // re-declared, because a pack replaces this file instead of merging with vanilla.
        assertTrue("the world-loading screen must use the branded content",
                document.has("world_loading_progress_screen@progress.progress_screen"));
        assertFalse("the in-game modal must not be redirected at the full-screen content",
                document.has("modal_progress_screen@progress.progress_screen"));
        assertTrue("the in-game modal must be re-declared compactly",
                document.has("modal_progress_screen@common.base_screen"));
        assertTrue("world deletion must keep a modal",
                document.has("delete_progress_screen@progress.modal_progress_screen"));
        assertTrue("the branded bars still apply to the vanilla dialogs",
                document.has("fancy_progress_loading_bars"));
        assertTrue("the in-game modal must still exist after whole-file replacement",
                document.has("modal_progress_screen@common.base_screen"));
        assertTrue(document.has("caramel_modal_content"));
        assertTrue(document.has("caramel_progress_content"));
    }

    @Test
    public void theWordmarkAndCardsAreDrawnFromTheNamedTextures() throws IOException {
        String screen = read(PACK.resolve("ui/progress_screen.json"));
        assertTrue(screen.contains("textures/ui/caramel_logo_leaf"));
        assertTrue(screen.contains("textures/ui/caramel_progress_bar"));
        assertTrue(screen.contains("textures/ui/caramel_progress_knob"));
        assertTrue(screen.contains("textures/ui/caramel_discord_card"));
        assertTrue(screen.contains("textures/ui/caramel_news_banner"));
    }

    @Test
    public void theProgressWidgetsAreCentredAndTheBarHasNoFixedEndKnob() throws IOException {
        JsonObject document = JsonParser.parseString(
                read(PACK.resolve("ui/progress_screen.json"))).getAsJsonObject();
        JsonObject spinner = document.getAsJsonObject("progress_loading_spinner");
        assertEquals("center", spinner.get("anchor_from").getAsString());
        assertEquals("center", spinner.get("anchor_to").getAsString());
        JsonObject bars = document.getAsJsonObject("progress_loading_bars");
        assertEquals("center", bars.get("anchor_from").getAsString());
        assertEquals("center", bars.get("anchor_to").getAsString());
        // A knob anchored to the bar's right edge sits at 100% even at 0%, which is the broken
        // look this pins. The progress_bar_renderer and the clipped fill draw the real position.
        assertFalse("the branded bar must not pin a knob to its end",
                containsControlNamed(document, "knob"));
        assertTrue("the file must still declare the branded bar",
                document.has("fancy_progress_loading_bars"));
        // A 1024x48 bar stretched into a 12px-tall row reads as a flat smear. The image keeps its
        // ratio, and the indeterminate bar keeps vanilla's #bar_animation_visible binding.
        JsonObject dialogBar = document.getAsJsonObject("fancy_progress_loading_bars");
        JsonObject fill = dialogBar.getAsJsonArray("controls").get(1).getAsJsonObject()
                .getAsJsonObject("fill");
        assertTrue("the progress fill must preserve its aspect", fill.get("keep_ratio").getAsBoolean());
        JsonObject indeterminate = document.getAsJsonObject("progress_loading_bars");
        assertTrue(indeterminate.getAsJsonArray("bindings").toString()
                .contains("#bar_animation_visible"));
    }

    @Test
    public void theBuiltInPackInstallsAndSitsAboveUserPacks() throws Exception {
        File root = temp.newFolder("root");
        File minecraftPe = new File(root, "minecraftpe");
        assertTrue(minecraftPe.mkdirs());
        String userUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
        Files.write(new File(minecraftPe, "global_resource_packs.json").toPath(),
                ("[{\"pack_id\":\"" + userUuid + "\",\"version\":[1,0,0]}]")
                        .getBytes(StandardCharsets.UTF_8));
        File world = new File(root, "minecraftWorlds/world");
        assertTrue(world.mkdirs());
        Files.write(new File(world, "world_resource_packs.json").toPath(),
                ("[{\"pack_id\":\"" + userUuid + "\",\"version\":[1,0,0]}]")
                        .getBytes(StandardCharsets.UTF_8));

        BundledResourcePackInstaller.Result result = BundledResourcePackInstaller
                .syncWithBuiltInPack(PACK.toFile(), Collections.emptyList(),
                        Collections.emptySet(), root);

        assertTrue(result.isComplete());
        assertEquals("the client's loading UI must install even with no mods", 1, result.packCount);

        JsonArray entries = JsonParser.parseString(
                read(new File(minecraftPe, "global_resource_packs.json").toPath()))
                .getAsJsonArray();
        assertEquals(2, entries.size());
        String builtIn = entries.get(0).getAsJsonObject().get("pack_id").getAsString();
        assertNotEquals("the built-in pack must have its own entry", userUuid, builtIn);
        // global_resource_packs.json is top-first: the first entry has the highest priority. The
        // client's loading UI sits first so neither vanilla nor a user UI pack covers it.
        assertEquals(builtIn, entries.get(0).getAsJsonObject().get("pack_id").getAsString());
        assertEquals("the user's entry must be kept below the built-in pack", userUuid,
                entries.get(1).getAsJsonObject().get("pack_id").getAsString());
        assertTrue("the pack must be copied under a managed name",
                new File(root, "resource_packs/chimeralauncher_rp_" + builtIn).isDirectory());
        assertTrue(new File(root, "resource_packs/chimeralauncher_rp_" + builtIn
                + "/ui/progress_screen.json").isFile());

        // A world or server pack overrides the global list on Bedrock, so the built-in pack must
        // also lead the world's own list or a server UI pack hides the branded screen on join.
        JsonArray worldEntries = JsonParser.parseString(
                read(new File(world, "world_resource_packs.json").toPath())).getAsJsonArray();
        assertEquals(builtIn, worldEntries.get(0).getAsJsonObject().get("pack_id").getAsString());
        assertEquals("the world's own pack must be kept below the built-in pack", userUuid,
                worldEntries.get(1).getAsJsonObject().get("pack_id").getAsString());
    }

    /** True when a JSON UI object tree contains a control key with this name. */
    private static boolean containsControlNamed(JsonElement element, String name) {
        if (element == null) return false;
        if (element.isJsonObject()) {
            for (java.util.Map.Entry<String, JsonElement> entry
                    : element.getAsJsonObject().entrySet()) {
                if (name.equals(entry.getKey())) return true;
                if (containsControlNamed(entry.getValue(), name)) return true;
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (containsControlNamed(child, name)) return true;
            }
        }
        return false;
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static Path findRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("settings.gradle"))) return p;
        }
        return dir;
    }
}
