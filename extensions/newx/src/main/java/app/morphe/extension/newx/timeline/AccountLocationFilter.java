package app.morphe.extension.newx.timeline;

import android.content.Context;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.StringReader;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.crimera.settings.SettingsValueValidator;
import app.morphe.extension.shared.Utils;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.CoroutineSingletons;
import kotlin.coroutines.jvm.internal.ContinuationImpl;

public final class AccountLocationFilter implements SettingsValueValidator {
    private static final String SETTING = "newx.content.blocked_account_locations";
    private static final String DEFAULT_RULES = "[\"North America\"]";
    private static final String CACHE_FILE_NAME = "nigx_account_locations.cache";
    private static final int MAX_CACHE_SIZE = 5_000;
    private static final long LOCATION_TTL = 24 * 60 * 60_000L;
    private static final long UNKNOWN_TTL = 10 * 60_000L;
    private static final long MIN_LOOKUP_INTERVAL = 5_000L;
    private static final long ERROR_COOLDOWN = 60_000L;
    private static final long SAVE_DELAY_MS = 2_000L;
    private static final Object FILE_LOCK = new Object();
    private static final Map<String, String> LABELS = locationLabels();
    private static final Map<String, Location> CACHE = new LinkedHashMap<>(64, 0.75f, true);
    private static final ScheduledExecutorService LOOKUP = Executors.newSingleThreadScheduledExecutor();
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    private static boolean cacheLoaded;
    private static boolean saveScheduled;
    private static boolean lookupScheduled;
    private static WeakReference<Object> repository = new WeakReference<>(null);
    private static String pendingId;
    private static long nextLookup;
    private static String lastInput = "[]";
    private static Set<String> lastRules = Collections.emptySet();

    private record Location(String code, long expiresAt) {}

    @Override public String errorMessage(String value) {
        try {
            parse(value);
            return null;
        } catch (IOException | IllegalArgumentException | IllegalStateException ignored) {
            return "Enter a JSON array of recognized countries or regions, for example [\"US\", \"South Asia\"].";
        }
    }

    static synchronized Set<String> rules(Object timelineType) {
        if (!(timelineType instanceof Enum<?> type) || !SettingsRegistry.isRegistered(SETTING)) return Collections.emptySet();
        String surface = type.name();
        if (!surface.equals("FOR_YOU") && !surface.equals("FOLLOWING") && !surface.equals("RANKED_FOLLOWING")
                && !surface.equals("CONVERSATION") && !surface.equals("HIDDEN_REPLIES")
                && !surface.equals("SEARCH_TOP") && !surface.equals("SEARCH_LATEST") && !surface.equals("SEARCH_MEDIA")
                && !surface.startsWith("USER_PROFILE_")) return Collections.emptySet();
        String input = SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES);
        if (!lastInput.equals(input)) {
            try {
                lastRules = parse(input);
            } catch (IOException | IllegalArgumentException | IllegalStateException ignored) {
                lastRules = Collections.emptySet();
            }
            lastInput = input;
        }
        if (lastRules.isEmpty()) QUEUE.clear();
        return lastRules;
    }

    static synchronized boolean matches(String authorId, Set<String> rules) {
        if (authorId == null || !authorId.matches("[0-9]{1,19}") || rules.isEmpty()) return false;
        ensureCacheLoaded();
        long now = System.currentTimeMillis();
        Location location = CACHE.get(authorId);
        if (location != null && location.expiresAt > now) {
            return location.code != null && matchesLocation(location.code, rules);
        }
        if (repository.get() != null && !authorId.equals(pendingId) && QUEUE.size() < 24) {
            QUEUE.add(authorId);
            scheduleLookup();
        }
        return false;
    }

    private static synchronized void scheduleLookup() {
        if (pendingId != null || lookupScheduled || QUEUE.isEmpty() || repository.get() == null) return;
        lookupScheduled = true;
        long delay = Math.max(0, nextLookup - SystemClock.elapsedRealtime());
        LOOKUP.schedule(AccountLocationFilter::nextRequest, delay, TimeUnit.MILLISECONDS);
    }

    private static void nextRequest() {
        Object source;
        String id;
        synchronized (AccountLocationFilter.class) {
            lookupScheduled = false;
            if (!lastInput.equals(SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES))) {
                QUEUE.clear();
                return;
            }
            source = repository.get();
            if (source == null || QUEUE.isEmpty() || pendingId != null) return;
            if (SystemClock.elapsedRealtime() < nextLookup) {
                scheduleLookup();
                return;
            }
            var queued = QUEUE.iterator();
            id = queued.next();
            queued.remove();
            Location cached = CACHE.get(id);
            if (cached != null && cached.expiresAt > System.currentTimeMillis()) {
                scheduleLookup();
                return;
            }
            pendingId = id;
            nextLookup = SystemClock.elapsedRealtime() + MIN_LOOKUP_INTERVAL;
        }
        request(source, id);
    }

    public static synchronized void rememberRepository(Object instance) {
        if (repository.get() == instance) return;
        ensureCacheLoaded();
        repository = new WeakReference<>(instance);
        QUEUE.clear();
        pendingId = null;
    }

    public static synchronized void recordLocation(String authorId, String label) {
        if (authorId == null || !authorId.matches("[0-9]{1,19}")
                || "[]".equals(SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES))) return;
        ensureCacheLoaded();
        String code = locationCode(label);
        cache(authorId, code);
    }

    private static synchronized void finish(Object source, String requestedId) {
        if (repository.get() != source || !requestedId.equals(pendingId)) return;
        pendingId = null;
        Location cached = CACHE.get(requestedId);
        if (cached == null || cached.code == null || cached.expiresAt <= System.currentTimeMillis()) {
            cache(requestedId, null);
            nextLookup = Math.max(nextLookup, SystemClock.elapsedRealtime() + ERROR_COOLDOWN);
            QUEUE.clear();
        }
        scheduleLookup();
    }

    private static void cache(String id, String code) {
        long now = System.currentTimeMillis();
        CACHE.put(id, new Location(code, now + (code == null ? UNKNOWN_TTL : LOCATION_TTL)));
        while (CACHE.size() > MAX_CACHE_SIZE) CACHE.remove(CACHE.keySet().iterator().next());
        if (code != null) scheduleSave();
    }

    private static void ensureCacheLoaded() {
        if (cacheLoaded) return;
        File file = cacheFile();
        if (file == null) return;
        cacheLoaded = true;
        loadCacheFromFile(file, System.currentTimeMillis());
    }

    private static void scheduleSave() {
        if (saveScheduled) return;
        saveScheduled = true;
        LOOKUP.schedule(AccountLocationFilter::flushCache, SAVE_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private static void flushCache() {
        File file;
        synchronized (AccountLocationFilter.class) {
            saveScheduled = false;
            file = cacheFile();
        }
        if (file != null) saveCacheToFile(file, System.currentTimeMillis());
    }

    private static File cacheFile() {
        try {
            Context context = Utils.getContext();
            if (context == null) return null;
            File dir = context.getNoBackupFilesDir();
            return dir == null ? null : new File(dir, CACHE_FILE_NAME);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    static synchronized void loadCacheFromFile(File file, long now) {
        if (file == null || !file.isFile()) return;
        synchronized (FILE_LOCK) {
            try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int firstTab = line.indexOf('\t');
                    int secondTab = firstTab < 0 ? -1 : line.indexOf('\t', firstTab + 1);
                    if (firstTab <= 0 || secondTab <= firstTab + 1) continue;
                    String id = line.substring(0, firstTab);
                    String code = line.substring(firstTab + 1, secondTab);
                    if (!id.matches("[0-9]{1,19}") || !code.matches("[A-Z]{2}|[0-9]{3}")) continue;
                    long expiresAt;
                    try {
                        expiresAt = Long.parseLong(line.substring(secondTab + 1));
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    if (expiresAt <= now) continue;
                    CACHE.put(id, new Location(code, expiresAt));
                    while (CACHE.size() > MAX_CACHE_SIZE) CACHE.remove(CACHE.keySet().iterator().next());
                }
            } catch (IOException ignored) {
            }
        }
    }

    static void saveCacheToFile(File file, long now) {
        if (file == null) return;
        List<String> lines = new ArrayList<>();
        synchronized (AccountLocationFilter.class) {
            for (Map.Entry<String, Location> entry : CACHE.entrySet()) {
                Location location = entry.getValue();
                if (location == null || location.code == null || location.expiresAt <= now) continue;
                lines.add(entry.getKey() + "\t" + location.code + "\t" + location.expiresAt);
            }
        }
        synchronized (FILE_LOCK) {
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) return;
                try (BufferedWriter writer = new BufferedWriter(new FileWriter(tmp))) {
                    for (String line : lines) {
                        writer.write(line);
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

    static synchronized void putCacheForTest(String id, String code, long expiresAt) {
        CACHE.put(id, new Location(code, expiresAt));
    }

    static synchronized void clearCacheForTest() {
        CACHE.clear();
    }

    static synchronized String cachedCodeForTest(String id, long now) {
        Location location = CACHE.get(id);
        return location != null && location.expiresAt > now ? location.code : null;
    }

    private static void request(Object source, String authorId) {
        Continuation<Object> completion = new Continuation<>() {
            @Override public CoroutineContext getContext() { return EmptyCoroutineContext.INSTANCE; }
            @Override public void resumeWith(Object result) { finish(source, authorId); }
        };
        try {
            ContinuationImpl continuation = new ContinuationImpl(completion) {
                @Override protected Object invokeSuspend(Object result) { return result; }
            };
            if (lookupById(source, authorId, continuation) != CoroutineSingletons.COROUTINE_SUSPENDED) {
                finish(source, authorId);
            }
        } catch (RuntimeException | LinkageError ignored) {
            finish(source, authorId);
        }
    }

    // Replaced by the patch with a call to X's native profile repository.
    private static Object lookupById(Object source, String id, Object continuation) { return null; }

    // Replaced by the patch with typed field reads from X's native response mapper.
    public static void observeProfile(Object response, String id) {}

    private static Set<String> parse(String json) throws IOException {
        if (json == null || json.length() > 8_192) throw new IllegalArgumentException();
        Set<String> result = new LinkedHashSet<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginArray();
            while (reader.hasNext()) {
                if (reader.peek() != JsonToken.STRING) throw new IllegalArgumentException();
                String code = locationCode(reader.nextString());
                if (code == null) throw new IllegalArgumentException();
                result.add(code);
            }
            reader.endArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException();
        }
        return Collections.unmodifiableSet(result);
    }

    static boolean matchesLocation(String code, Set<String> rules) {
        if (code == null) return false;
        if (rules.contains(code)) return true;
        for (String rule : rules) {
            if (code.length() == 2 && (" " + regionMembers(rule) + " ").contains(" " + code + " ")) return true;
        }
        return false;
    }

    // Territory membership follows Unicode CLDR 48 (ICU 78).
    private static String regionMembers(String code) {
        return switch (code) {
            case "002" -> "DZ EG EH LY MA SD TN EA IC BF BJ CI CV GH GM GN GW LR ML MR NE NG SH SL SN TG AO CD CF CG CM GA GQ ST TD BI DJ ER ET IO KE KM MG MU MW MZ RE RW SC SO SS TF TZ UG YT ZM ZW BW LS NA SZ ZA";
            case "142" -> "AE AM AZ BH CY GE IL IQ JO KW LB OM PS QA SA SY TR YE TM TJ KG KZ UZ CN HK JP KP KR MN MO TW AF BD BT IN IR LK MV NP PK BN ID KH LA MM MY PH SG TH TL VN";
            case "150" -> "GG IM JE AX DK EE FI FO GB IE IS LT LV NO SE SJ CQ AT BE CH DE FR LI LU MC NL BG BY CZ HU MD PL RO RU SK UA AD AL BA ES GI GR HR IT ME MK MT RS PT SI SM VA XK";
            case "003" -> "BM CA GL PM US BZ CR GT HN MX NI PA SV AG AI AW BB BL BQ BS CU CW DM DO GD GP HT JM KN KY LC MF MQ MS PR SX TC TT VC VG VI";
            case "419" -> "BZ CR GT HN MX NI PA SV AG AI AW BB BL BQ BS CU CW DM DO GD GP HT JM KN KY LC MF MQ MS PR SX TC TT VC VG VI AR BO BR BV CL CO EC FK GF GS GY PE PY SR UY VE";
            case "005" -> "AR BO BR BV CL CO EC FK GF GS GY PE PY SR UY VE";
            case "013" -> "BZ CR GT HN MX NI PA SV";
            case "029" -> "AG AI AW BB BL BQ BS CU CW DM DO GD GP HT JM KN KY LC MF MQ MS PR SX TC TT VC VG VI";
            case "009" -> "AU CC CX HM NF NZ FJ NC PG SB VU FM GU KI MH MP NR PW UM AS CK NU PF PN TK TO TV WF WS AQ AC CP DG TA";
            case "034" -> "AF BD BT IN IR LK MV NP PK";
            case "035" -> "BN ID KH LA MM MY PH SG TH TL VN";
            case "030" -> "CN HK JP KP KR MN MO TW";
            case "143" -> "TM TJ KG KZ UZ";
            case "145" -> "AE AM AZ BH CY GE IL IQ JO KW LB OM PS QA SA SY TR YE";
            case "015" -> "DZ EG EH LY MA SD TN EA IC";
            case "202" -> "BF BJ CI CV GH GM GN GW LR ML MR NE NG SH SL SN TG AO CD CF CG CM GA GQ ST TD BI DJ ER ET IO KE KM MG MU MW MZ RE RW SC SO SS TF TZ UG YT ZM ZW BW LS NA SZ ZA";
            case "155" -> "AT BE CH DE FR LI LU MC NL";
            case "151" -> "BG BY CZ HU MD PL RO RU SK UA";
            default -> "";
        };
    }

    private static Map<String, String> locationLabels() {
        Map<String, String> labels = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            labels.put(normalize(code), code);
            Locale locale = new Locale.Builder().setRegion(code).build();
            labels.put(normalize(locale.getDisplayCountry(Locale.ENGLISH)), code);
        }
        String[][] regions = {
                {"Africa", "002"},
                {"Asia", "142"},
                {"Europe", "150"},
                {"North America", "003"},
                {"Latin America", "419"},
                {"South America", "005"},
                {"Central America", "013"},
                {"Caribbean", "029"},
                {"Oceania", "009"},
                {"South Asia", "034"},
                {"Southeast Asia", "035"},
                {"East Asia", "030"},
                {"Central Asia", "143"},
                {"Middle East", "145"},
                {"Western Asia", "145"},
                {"North Africa", "015"},
                {"Sub-Saharan Africa", "202"},
                {"Western Europe", "155"},
                {"Eastern Europe", "151"}
        };
        for (String[] region : regions) labels.put(normalize(region[0]), region[1]);
        labels.put("uk", "GB");
        labels.put("usa", "US");
        return Collections.unmodifiableMap(labels);
    }

    static String locationCode(String label) {
        return label == null ? null : LABELS.get(normalize(label));
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
