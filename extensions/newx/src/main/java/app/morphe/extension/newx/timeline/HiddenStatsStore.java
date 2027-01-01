package app.morphe.extension.newx.timeline;

import android.content.Context;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.shared.Utils;

/**
 * Tracks all-time counts of hidden posts and unique hidden accounts across app restarts.
 * Deduplicates recently seen post IDs and account IDs so timeline recompositions do not inflate totals.
 */
public final class HiddenStatsStore {
    private static final String STATS_FILE_NAME = "nigx_hidden_stats.dat";
    private static final int MAX_SEEN_POSTS = 10_000;
    private static final int MAX_SEEN_ACCOUNTS = 50_000;
    private static final long SAVE_DELAY_MS = 2_000L;
    private static final Object FILE_LOCK = new Object();
    private static final ScheduledExecutorService DISK = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nigx-hidden-stats");
        thread.setDaemon(true);
        return thread;
    });

    private static final Set<String> SEEN_POSTS = new LinkedHashSet<>();
    private static final Set<String> SEEN_ACCOUNTS = new LinkedHashSet<>();
    private static long totalPostsHidden;
    private static long totalAccountsHidden;
    private static boolean loaded;
    private static boolean saveScheduled;

    public static final class Snapshot {
        public final long postsHidden;
        public final long accountsHidden;

        Snapshot(long postsHidden, long accountsHidden) {
            this.postsHidden = postsHidden;
            this.accountsHidden = accountsHidden;
        }
    }

    private HiddenStatsStore() {
    }

    public static synchronized void recordHidden(String postId, String authorId) {
        ensureLoaded();
        boolean changed = false;

        String cleanPostId = sanitizeId(postId);
        if (cleanPostId != null && SEEN_POSTS.add(cleanPostId)) {
            totalPostsHidden++;
            trimToLimit(SEEN_POSTS, MAX_SEEN_POSTS);
            changed = true;
        }

        String cleanAuthorId = sanitizeId(authorId);
        if (cleanAuthorId != null && SEEN_ACCOUNTS.add(cleanAuthorId)) {
            totalAccountsHidden++;
            trimToLimit(SEEN_ACCOUNTS, MAX_SEEN_ACCOUNTS);
            changed = true;
        }

        if (changed) {
            scheduleSave();
        }
    }

    public static synchronized Snapshot snapshot() {
        ensureLoaded();
        return new Snapshot(totalPostsHidden, totalAccountsHidden);
    }

    public static void reset() {
        File file;
        synchronized (HiddenStatsStore.class) {
            loaded = true;
            totalPostsHidden = 0L;
            totalAccountsHidden = 0L;
            SEEN_POSTS.clear();
            SEEN_ACCOUNTS.clear();
            saveScheduled = false;
            file = statsFile();
        }
        if (file != null) {
            saveToFile(file);
        }
    }

    private static String sanitizeId(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > 128) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '\t' || c == '\n' || c == '\r') return null;
        }
        return trimmed;
    }

    private static void trimToLimit(Set<String> set, int limit) {
        while (set.size() > limit) {
            var it = set.iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    private static void ensureLoaded() {
        if (loaded) return;
        File file = statsFile();
        if (file == null) return;
        loaded = true;
        loadFromFile(file);
    }

    private static void scheduleSave() {
        if (saveScheduled) return;
        saveScheduled = true;
        DISK.schedule(HiddenStatsStore::flush, SAVE_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private static void flush() {
        File file;
        synchronized (HiddenStatsStore.class) {
            saveScheduled = false;
            file = statsFile();
        }
        if (file != null) {
            saveToFile(file);
        }
    }

    private static File statsFile() {
        try {
            Context context = Utils.getContext();
            if (context == null) return null;
            File dir = context.getNoBackupFilesDir();
            return dir == null ? null : new File(dir, STATS_FILE_NAME);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    static synchronized void loadFromFile(File file) {
        if (file == null || !file.isFile()) return;
        synchronized (FILE_LOCK) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int tab = line.indexOf('\t');
                    if (tab <= 0 || tab + 1 >= line.length()) continue;
                    String key = line.substring(0, tab);
                    String value = line.substring(tab + 1);
                    switch (key) {
                        case "posts" -> {
                            long parsed = parseNonNegativeLong(value);
                            if (parsed >= 0L) totalPostsHidden = Math.max(totalPostsHidden, parsed);
                        }
                        case "accounts" -> {
                            long parsed = parseNonNegativeLong(value);
                            if (parsed >= 0L) totalAccountsHidden = Math.max(totalAccountsHidden, parsed);
                        }
                        case "p" -> {
                            String id = sanitizeId(value);
                            if (id != null) {
                                SEEN_POSTS.add(id);
                                trimToLimit(SEEN_POSTS, MAX_SEEN_POSTS);
                            }
                        }
                        case "a" -> {
                            String id = sanitizeId(value);
                            if (id != null) {
                                SEEN_ACCOUNTS.add(id);
                                trimToLimit(SEEN_ACCOUNTS, MAX_SEEN_ACCOUNTS);
                            }
                        }
                        default -> {
                        }
                    }
                }
                if (totalPostsHidden < SEEN_POSTS.size()) {
                    totalPostsHidden = SEEN_POSTS.size();
                }
                if (totalAccountsHidden < SEEN_ACCOUNTS.size()) {
                    totalAccountsHidden = SEEN_ACCOUNTS.size();
                }
            } catch (IOException ignored) {
            }
        }
    }

    static void saveToFile(File file) {
        if (file == null) return;
        long posts;
        long accounts;
        List<String> postIds;
        List<String> accountIds;
        synchronized (HiddenStatsStore.class) {
            posts = totalPostsHidden;
            accounts = totalAccountsHidden;
            postIds = new ArrayList<>(SEEN_POSTS);
            accountIds = new ArrayList<>(SEEN_ACCOUNTS);
        }
        synchronized (FILE_LOCK) {
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) return;
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
                    writer.write("posts\t" + posts);
                    writer.newLine();
                    writer.write("accounts\t" + accounts);
                    writer.newLine();
                    for (String id : postIds) {
                        writer.write("p\t" + id);
                        writer.newLine();
                    }
                    for (String id : accountIds) {
                        writer.write("a\t" + id);
                        writer.newLine();
                    }
                }
                if (!tmp.renameTo(file)) {
                    if (file.delete() && tmp.renameTo(file)) return;
                    tmp.delete();
                }
            } catch (IOException ignored) {
                tmp.delete();
            }
        }
    }

    private static long parseNonNegativeLong(String value) {
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0L ? parsed : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    static synchronized void resetForTest() {
        loaded = true;
        totalPostsHidden = 0L;
        totalAccountsHidden = 0L;
        SEEN_POSTS.clear();
        SEEN_ACCOUNTS.clear();
        saveScheduled = false;
    }
}
