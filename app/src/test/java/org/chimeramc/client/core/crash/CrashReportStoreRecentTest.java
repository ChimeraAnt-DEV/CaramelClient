package org.chimeramc.client.core.crash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

/** The crash list reads the newest reports first and never more than asked. */
public class CrashReportStoreRecentTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void newestFirstAndCapped() throws Exception {
        File dir = folder.newFolder("crashes");
        File oldest = folder.newFile("crashes/a.log");
        File middle = folder.newFile("crashes/b.log");
        File newest = folder.newFile("crashes/c.log");
        assertTrue(oldest.setLastModified(1_000_000L));
        assertTrue(middle.setLastModified(2_000_000L));
        assertTrue(newest.setLastModified(3_000_000L));

        List<File> two = CrashReportStore.recentReportFiles(dir, 2);
        assertEquals(2, two.size());
        assertEquals("c.log", two.get(0).getName());
        assertEquals("b.log", two.get(1).getName());
    }

    @Test
    public void missingDirectoryIsEmpty() {
        assertTrue(CrashReportStore.recentReportFiles(new File(folder.getRoot(), "nope"), 3).isEmpty());
        assertTrue(CrashReportStore.recentReportFiles(null, 3).isEmpty());
    }

    @Test
    public void zeroCapReturnsNothing() throws Exception {
        File dir = folder.newFolder("crashes");
        folder.newFile("crashes/a.log");
        assertTrue(CrashReportStore.recentReportFiles(dir, 0).isEmpty());
    }
}
