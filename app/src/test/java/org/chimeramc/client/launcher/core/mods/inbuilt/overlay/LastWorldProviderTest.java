package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The three decisions behind the last-world card that a screenshot would not reveal. */
public class LastWorldProviderTest {

    private static LastWorldProvider.WorldEntry world(String name, long saved) {
        return new LastWorldProvider.WorldEntry(new File(name), name, saved);
    }

    @Test
    public void theMostRecentlySavedWorldWins() {
        List<LastWorldProvider.WorldEntry> list = new ArrayList<>();
        list.add(world("old", 100));
        LastWorldProvider.WorldEntry newest = world("new", 900);
        list.add(newest);
        list.add(world("mid", 500));
        assertSame(newest, LastWorldProvider.newest(list));
    }

    @Test
    public void noWorldsMeansNoCard() {
        assertNull(LastWorldProvider.newest(new ArrayList<>()));
        assertNull(LastWorldProvider.newest(null));
    }

    @Test
    public void aTieKeepsTheFirstSoTheCardDoesNotFlicker() {
        LastWorldProvider.WorldEntry first = world("a", 10);
        List<LastWorldProvider.WorldEntry> list = new ArrayList<>();
        list.add(first);
        list.add(world("b", 10));
        assertSame(first, LastWorldProvider.newest(list));
    }

    @Test
    public void aNullEntryIsSkippedNotACrash() {
        List<LastWorldProvider.WorldEntry> list = new ArrayList<>();
        list.add(null);
        LastWorldProvider.WorldEntry real = world("real", 5);
        list.add(real);
        assertSame(real, LastWorldProvider.newest(list));
    }

    @Test
    public void theNameIsTheFirstLineTrimmed() {
        assertEquals("My World", LastWorldProvider.readableName("  My World  \nsecond line", "fallback"));
        assertEquals("Windows", LastWorldProvider.readableName("Windows\r\n", "fallback"));
    }

    @Test
    public void aBlankNameFallsBackToTheFolder() {
        assertEquals("abc123=", LastWorldProvider.readableName("", "abc123="));
        assertEquals("abc123=", LastWorldProvider.readableName("   \n", "abc123="));
        assertEquals("abc123=", LastWorldProvider.readableName(null, "abc123="));
    }

    @Test
    public void aVeryLongNameIsCapped() {
        StringBuilder long80 = new StringBuilder();
        for (int i = 0; i < 80; i++) long80.append('x');
        assertEquals(48, LastWorldProvider.readableName(long80.toString(), "f").length());
    }

    @Test
    public void pixelsAreLaidOutAsRgbaNotArgb() {
        // Android's int is 0xAARRGGBB; the GL texture wants bytes R, G, B, A.
        byte[] out = LastWorldProvider.rgbaFromArgb(new int[]{0x80FF4020});
        assertEquals((byte) 0xFF, out[0]);
        assertEquals((byte) 0x40, out[1]);
        assertEquals((byte) 0x20, out[2]);
        assertEquals((byte) 0x80, out[3]);
    }

    @Test
    public void everyPixelBecomesFourBytes() {
        assertEquals(4 * 6, LastWorldProvider.rgbaFromArgb(new int[6]).length);
    }
}
