package org.chimeramc.client.core.mods.inbuilt.catalog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Holds the bundled Luau macro to the Java oracle.
 *
 * <p>{@code PotionMacroPlan} is the schedule both paths must produce, but the script carries its own
 * copies of the constants — Luau cannot read Java — so the two drifted once already: the script
 * rested for {@code throws × cadence} after a burst where the plan rests for the span between the
 * first and last press, and its default cadence was 130 ms against the plan's 120 ms. Neither shows
 * up as an error; the burst is simply a little longer and the rest a little shorter than the oracle
 * says. This test reads the script's literals and the rest expression and fails when they part.
 */
public class PotionMacroScriptParityTest {

    private static final String SCRIPT = "src/main/assets/berry/scripts/main.luau";

    private static String script() throws IOException {
        for (File f : new File[]{
                new File(SCRIPT), new File("../app/" + SCRIPT), new File("app/" + SCRIPT)}) {
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new IOException("the bundled script is not at " + SCRIPT);
    }

    private static int intConstant(String source, String name) {
        Matcher m = Pattern.compile("^local " + name + " = (\\d+)$", Pattern.MULTILINE)
                .matcher(source);
        assertTrue("the script no longer declares " + name, m.find());
        return Integer.parseInt(m.group(1));
    }

    @Test
    public void theScriptClampsAreThePlansClamps() throws IOException {
        String source = script();
        assertEquals(PotionMacroPlan.MAX_THROWS, intConstant(source, "MAX_THROWS"));
        assertEquals(PotionMacroPlan.MIN_CADENCE_MS, intConstant(source, "MIN_CADENCE_MS"));
        assertEquals(PotionMacroPlan.MAX_CADENCE_MS, intConstant(source, "MAX_CADENCE_MS"));
        assertEquals(PotionMacroPlan.DEFAULT_CADENCE_MS, intConstant(source, "DEFAULT_CADENCE_MS"));
        assertEquals(PotionMacroPlan.restAfter(PotionMacroPlan.plan(1, 1, 120)),
                intConstant(source, "REST_MS"));
    }

    @Test
    public void theSliderDefaultIsThePlansDefault() throws IOException {
        Matcher m = Pattern.compile(
                "add_slider\\(handle, \"cadence\", \"Cadence \\(ms\\)\", MIN_CADENCE_MS, "
                        + "MAX_CADENCE_MS, (\\w+)\\)").matcher(script());
        assertTrue("the cadence slider is gone", m.find());
        assertEquals("DEFAULT_CADENCE_MS", m.group(1));
    }

    @Test
    public void theRestIsTheSpanBetweenPressesNotTheWholeBurst() throws IOException {
        Matcher m = Pattern.compile("macro\\.rest = math\\.max\\(REST_MS / 1000, (.+)\\)\\n")
                .matcher(script());
        assertTrue("the rest after a burst is gone", m.find());
        String expression = m.group(1);
        assertTrue("the rest must span (total - 1) cadences, as restAfter does: " + expression,
                expression.contains("(macro.total - 1) * macro.cadence"));
        assertTrue("the rest must be the plan's 1.5x, not another factor: " + expression,
                expression.contains("* 1.5"));
    }

    @Test
    public void aOneThrowBurstRestsTheFloorOnBothPaths() {
        long planRest = PotionMacroPlan.restAfter(PotionMacroPlan.plan(1, 1, 120));
        long scriptRest = Math.max(400L, (1 - 1) * 120L * 3 / 2);
        assertEquals(planRest, scriptRest);
    }
}
