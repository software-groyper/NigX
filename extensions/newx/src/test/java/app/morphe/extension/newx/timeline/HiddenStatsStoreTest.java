package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

public final class HiddenStatsStoreTest {
    @Test
    public void deduplicatesPostsAndAccountsAndPersistsAcrossReload() throws Exception {
        File dir = Files.createTempDirectory("hidden-stats-test").toFile();
        File file = new File(dir, "nigx_hidden_stats.dat");
        try {
            HiddenStatsStore.resetForTest();
            HiddenStatsStore.recordHidden("1001", "501");
            HiddenStatsStore.recordHidden("1001", "501"); // duplicate post & account
            HiddenStatsStore.recordHidden("1002", "501"); // new post, same account
            HiddenStatsStore.recordHidden("1003", "502"); // new post, new account
            HiddenStatsStore.recordHidden(null, "503");   // account only
            HiddenStatsStore.recordHidden("1004", null);  // post only

            HiddenStatsStore.Snapshot beforeSave = HiddenStatsStore.snapshot();
            assertEquals(4L, beforeSave.postsHidden);
            assertEquals(3L, beforeSave.accountsHidden);

            HiddenStatsStore.saveToFile(file);
            HiddenStatsStore.resetForTest();
            assertEquals(0L, HiddenStatsStore.snapshot().postsHidden);
            assertEquals(0L, HiddenStatsStore.snapshot().accountsHidden);

            HiddenStatsStore.loadFromFile(file);
            HiddenStatsStore.Snapshot afterReload = HiddenStatsStore.snapshot();
            assertEquals(4L, afterReload.postsHidden);
            assertEquals(3L, afterReload.accountsHidden);

            // Re-recording already-seen IDs after reload does not inflate counts
            HiddenStatsStore.recordHidden("1001", "501");
            assertEquals(4L, HiddenStatsStore.snapshot().postsHidden);
            assertEquals(3L, HiddenStatsStore.snapshot().accountsHidden);

            // New IDs increment properly after reload
            HiddenStatsStore.recordHidden("1005", "504");
            assertEquals(5L, HiddenStatsStore.snapshot().postsHidden);
            assertEquals(4L, HiddenStatsStore.snapshot().accountsHidden);
        } finally {
            HiddenStatsStore.resetForTest();
            file.delete();
            dir.delete();
        }
    }

    @Test
    public void ignoresMalformedLinesWhenLoading() throws Exception {
        File dir = Files.createTempDirectory("hidden-stats-malformed").toFile();
        File file = new File(dir, "nigx_hidden_stats.dat");
        try {
            Files.writeString(
                    file.toPath(),
                    "badline\n"
                            + "posts\tnotanumber\n"
                            + "posts\t-5\n"
                            + "posts\t12\n"
                            + "accounts\t7\n"
                            + "p\t2001\n"
                            + "a\t9001\n",
                    StandardCharsets.UTF_8
            );
            HiddenStatsStore.resetForTest();
            HiddenStatsStore.loadFromFile(file);
            HiddenStatsStore.Snapshot stats = HiddenStatsStore.snapshot();
            assertEquals(12L, stats.postsHidden);
            assertEquals(7L, stats.accountsHidden);
        } finally {
            HiddenStatsStore.resetForTest();
            file.delete();
            dir.delete();
        }
    }
}
