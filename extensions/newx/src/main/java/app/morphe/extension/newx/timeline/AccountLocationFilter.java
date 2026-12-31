package app.morphe.extension.newx.timeline;

import android.content.Context;
import android.os.SystemClock;
import android.util.JsonReader;
import android.util.JsonToken;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.crimera.settings.SettingsValueValidator;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.settings.StringSetting;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.CoroutineSingletons;
import kotlin.coroutines.jvm.internal.ContinuationImpl;

public final class AccountLocationFilter implements SettingsValueValidator {
    private static final String SETTING = "newx.content.blocked_account_locations";
    private static final String DEFAULT_RULES = "[]";
    private static final String CLOUD_CACHE_URL = "https://location-cache.nigx-cache.workers.dev";
    private static final String CACHE_FILE_NAME = "nigx_account_locations.cache";
    private static final int MAX_CACHE_SIZE = 50_000;
    private static final int MAX_QUEUE_SIZE = 200;
    private static final int MAX_CLOUD_LOOKUP_BATCH = 90;
    private static final int MAX_CLOUD_REPORT_BATCH = 50;
    private static final int MAX_CLOUD_MISSES = 10_000;
    private static final int CLOUD_TIMEOUT_MS = 5_000;
    private static final long LOCATION_TTL = 60L * 24 * 60 * 60_000L;
    private static final long UNKNOWN_TTL = 10 * 60_000L;
    private static final long MIN_LOOKUP_INTERVAL = 5_000L;
    private static final long PENDING_TIMEOUT_MS = 20_000L;
    private static final long ERROR_COOLDOWN = 60_000L;
    private static final long CLOUD_ERROR_COOLDOWN = 60_000L;
    private static final long SAVE_DELAY_MS = 2_000L;
    private static final long CLOUD_LOOKUP_DELAY_MS = 1_500L;
    private static final long CLOUD_REPORT_DELAY_MS = 5_000L;
    private static final Object FILE_LOCK = new Object();
    private static final String GLOBE_EMOJI = "\uD83C\uDF10";
    private static final String[][] CANONICAL_REGIONS = {
            {"Africa", "002"},
            {"Asia", "142"},
            {"Caribbean", "029"},
            {"Central America", "013"},
            {"Central Asia", "143"},
            {"East Asia", "030"},
            {"Eastern Europe", "151"},
            {"Europe", "150"},
            {"Latin America", "419"},
            {"North Africa", "015"},
            {"North America", "003"},
            {"Oceania", "009"},
            {"South America", "005"},
            {"South Asia", "034"},
            {"Southeast Asia", "035"},
            {"Sub-Saharan Africa", "202"},
            {"Western Asia", "145"},
            {"Western Europe", "155"}
    };
    private static final Map<String, String> REGION_NAMES = regionNames();
    private static final Map<String, String> LABELS = locationLabels();
    private static final List<LocationOption> CATALOG = buildLocationCatalog();
    private static final Map<String, Location> CACHE = new LinkedHashMap<>(64, 0.75f, true);
    private static final ScheduledExecutorService LOOKUP = daemonExecutor("nigx-loc-lookup");
    private static final ScheduledExecutorService CLOUD = daemonExecutor("nigx-loc-cloud");
    private static final ScheduledExecutorService DISK = daemonExecutor("nigx-loc-disk");
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    private static final Set<String> CLOUD_QUEUE = new LinkedHashSet<>();
    private static final Set<String> CLOUD_PENDING = new LinkedHashSet<>();
    private static final Set<String> CLOUD_MISSES = new LinkedHashSet<>();
    private static final Map<String, String> CLOUD_REPORT_QUEUE = new LinkedHashMap<>();
    private static boolean cacheLoaded;
    private static boolean saveScheduled;
    private static boolean cloudLookupScheduled;
    private static boolean cloudReportScheduled;
    private static boolean lookupScheduled;
    private static Object repository;
    private static CoroutineContext emptyContext;
    private static String pendingId;
    private static boolean pendingObserved;
    private static long pendingGeneration;
    private static long nextLookup;
    private static long cloudNextAttempt;
    private static String lastInput = "[]";
    private static Set<String> lastRules = Collections.emptySet();

    private static ScheduledExecutorService daemonExecutor(String name) {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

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
        if (lastRules.isEmpty()) {
            QUEUE.clear();
            CLOUD_QUEUE.clear();
        }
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
        boolean cloudCoolingDown = SystemClock.elapsedRealtime() < cloudNextAttempt;
        if (!cloudCoolingDown && !CLOUD_MISSES.contains(authorId) && !CLOUD_PENDING.contains(authorId)
                && CLOUD_QUEUE.size() < 500) {
            CLOUD_QUEUE.add(authorId);
            scheduleCloudLookup();
        } else if ((cloudCoolingDown || CLOUD_MISSES.contains(authorId))
                && !authorId.equals(pendingId) && QUEUE.size() < MAX_QUEUE_SIZE) {
            QUEUE.add(authorId);
            scheduleLookup();
        }
        return false;
    }

    private static synchronized void scheduleLookup() {
        if (pendingId != null || lookupScheduled || QUEUE.isEmpty() || repository == null) return;
        lookupScheduled = true;
        long delay = Math.max(0, nextLookup - SystemClock.elapsedRealtime());
        LOOKUP.schedule(AccountLocationFilter::nextRequest, delay, TimeUnit.MILLISECONDS);
    }

    private static void nextRequest() {
        Object source;
        String id;
        long generation;
        synchronized (AccountLocationFilter.class) {
            lookupScheduled = false;
            if (isDisabledInput(SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES))) {
                QUEUE.clear();
                return;
            }
            source = repository;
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
            pendingObserved = false;
            generation = ++pendingGeneration;
            nextLookup = SystemClock.elapsedRealtime() + MIN_LOOKUP_INTERVAL;
            LOOKUP.schedule(() -> onPendingTimeout(source, id, generation), PENDING_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        }
        request(source, id);
    }

    private static synchronized void onPendingTimeout(Object source, String id, long generation) {
        if (pendingGeneration != generation || !id.equals(pendingId)) return;
        finish(source, id, true);
    }

    public static synchronized void rememberRepository(Object instance) {
        if (instance == null || repository == instance) return;
        ensureCacheLoaded();
        repository = instance;
        pendingId = null;
        pendingObserved = false;
        pendingGeneration++;
        scheduleLookup();
    }

    static boolean isDisabledInput(String value) {
        if (value == null) return true;
        int len = value.length();
        int i = 0;
        while (i < len && Character.isWhitespace(value.charAt(i))) i++;
        if (i >= len || value.charAt(i) != '[') return false;
        i++;
        while (i < len && Character.isWhitespace(value.charAt(i))) i++;
        if (i >= len || value.charAt(i) != ']') return false;
        i++;
        while (i < len && Character.isWhitespace(value.charAt(i))) i++;
        return i == len;
    }

    public static synchronized void recordLocation(String authorId, String label) {
        if (authorId == null || !authorId.matches("[0-9]{1,19}")
                || isDisabledInput(SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES))) return;
        ensureCacheLoaded();
        if (authorId.equals(pendingId)) pendingObserved = true;
        String code = locationCode(label);
        cache(authorId, code);
    }

    static boolean shouldPauseOnFinish(boolean failed, boolean observed) {
        return failed || !observed;
    }

    private static synchronized void finish(Object source, String requestedId, boolean failed) {
        if (repository != source || !requestedId.equals(pendingId)) return;
        boolean observed = pendingObserved;
        pendingId = null;
        pendingObserved = false;
        pendingGeneration++;
        if (shouldPauseOnFinish(failed, observed)) {
            cache(requestedId, null, true);
            nextLookup = Math.max(nextLookup, SystemClock.elapsedRealtime() + ERROR_COOLDOWN);
        }
        scheduleLookup();
    }

    private static void cache(String id, String code) {
        cache(id, code, false);
    }

    private static void cache(String id, String code, boolean fromCloud) {
        long now = System.currentTimeMillis();
        CACHE.put(id, new Location(code, now + (code == null ? UNKNOWN_TTL : LOCATION_TTL)));
        while (CACHE.size() > MAX_CACHE_SIZE) CACHE.remove(CACHE.keySet().iterator().next());
        if (code != null) {
            CLOUD_MISSES.remove(id);
            scheduleSave();
            if (!fromCloud && CLOUD_REPORT_QUEUE.size() < 500) {
                CLOUD_REPORT_QUEUE.put(id, code);
                scheduleCloudReport();
            }
        }
    }

    private static synchronized void scheduleCloudLookup() {
        if (cloudLookupScheduled || CLOUD_QUEUE.isEmpty()) return;
        cloudLookupScheduled = true;
        long delay = Math.max(CLOUD_LOOKUP_DELAY_MS, cloudNextAttempt - SystemClock.elapsedRealtime());
        CLOUD.schedule(AccountLocationFilter::runCloudLookup, delay, TimeUnit.MILLISECONDS);
    }

    private static void runCloudLookup() {
        List<String> batch = new ArrayList<>();
        synchronized (AccountLocationFilter.class) {
            cloudLookupScheduled = false;
            if (SystemClock.elapsedRealtime() < cloudNextAttempt) {
                scheduleCloudLookup();
                return;
            }
            var it = CLOUD_QUEUE.iterator();
            while (it.hasNext() && batch.size() < MAX_CLOUD_LOOKUP_BATCH) {
                String id = it.next();
                it.remove();
                Location cached = CACHE.get(id);
                if (cached != null && cached.expiresAt > System.currentTimeMillis()) continue;
                batch.add(id);
                CLOUD_PENDING.add(id);
            }
        }
        if (batch.isEmpty()) return;

        Map<String, String> found = Collections.emptyMap();
        boolean cloudOk = false;
        try {
            StringBuilder body = new StringBuilder("{\"ids\":[");
            for (int i = 0; i < batch.size(); i++) {
                if (i > 0) body.append(',');
                body.append('"').append(batch.get(i)).append('"');
            }
            body.append("]}");
            String response = postJson(CLOUD_CACHE_URL + "/v1/lookup", body.toString());
            if (response != null) {
                found = parseLookupResponse(response);
                cloudOk = true;
            }
        } catch (IOException | RuntimeException ignored) {
        }

        synchronized (AccountLocationFilter.class) {
            if (!cloudOk) {
                cloudNextAttempt = Math.max(cloudNextAttempt, SystemClock.elapsedRealtime() + CLOUD_ERROR_COOLDOWN);
            }
            for (String id : batch) {
                CLOUD_PENDING.remove(id);
                String code = found.get(id);
                if (code != null) {
                    cache(id, code, true);
                } else {
                    if (cloudOk) {
                        if (CLOUD_MISSES.size() >= MAX_CLOUD_MISSES) {
                            var oldest = CLOUD_MISSES.iterator();
                            if (oldest.hasNext()) {
                                oldest.next();
                                oldest.remove();
                            }
                        }
                        CLOUD_MISSES.add(id);
                    }
                    if (!id.equals(pendingId) && QUEUE.size() < MAX_QUEUE_SIZE) {
                        QUEUE.add(id);
                    }
                }
            }
            scheduleLookup();
            scheduleCloudLookup();
        }
    }

    private static synchronized void scheduleCloudReport() {
        if (cloudReportScheduled || CLOUD_REPORT_QUEUE.isEmpty()) return;
        cloudReportScheduled = true;
        long delay = Math.max(CLOUD_REPORT_DELAY_MS, cloudNextAttempt - SystemClock.elapsedRealtime());
        CLOUD.schedule(AccountLocationFilter::runCloudReport, delay, TimeUnit.MILLISECONDS);
    }

    private static void runCloudReport() {
        List<Map.Entry<String, String>> batch = new ArrayList<>();
        synchronized (AccountLocationFilter.class) {
            cloudReportScheduled = false;
            if (SystemClock.elapsedRealtime() < cloudNextAttempt) {
                scheduleCloudReport();
                return;
            }
            var it = CLOUD_REPORT_QUEUE.entrySet().iterator();
            while (it.hasNext() && batch.size() < MAX_CLOUD_REPORT_BATCH) {
                batch.add(it.next());
                it.remove();
            }
        }
        if (batch.isEmpty()) return;

        boolean reportOk = false;
        try {
            StringBuilder body = new StringBuilder("{\"entries\":[");
            for (int i = 0; i < batch.size(); i++) {
                if (i > 0) body.append(',');
                Map.Entry<String, String> entry = batch.get(i);
                body.append("{\"id\":\"").append(entry.getKey())
                        .append("\",\"code\":\"").append(entry.getValue()).append("\"}");
            }
            body.append("]}");
            reportOk = postJson(CLOUD_CACHE_URL + "/v1/report", body.toString()) != null;
        } catch (IOException | RuntimeException ignored) {
        }

        synchronized (AccountLocationFilter.class) {
            if (!reportOk) {
                cloudNextAttempt = Math.max(cloudNextAttempt, SystemClock.elapsedRealtime() + CLOUD_ERROR_COOLDOWN);
            }
            scheduleCloudReport();
        }
    }

    private static String postJson(String endpoint, String jsonBody) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CLOUD_TIMEOUT_MS);
            conn.setReadTimeout(CLOUD_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", "NigX/3.13.0");
            byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) return null;
            InputStream stream = conn.getInputStream();
            if (stream == null) return null;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) out.append(line);
                return out.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static final Pattern LOCATION_PAIR = Pattern.compile("\"([0-9]{1,19})\"\\s*:\\s*\"([A-Z]{2}|[0-9]{3})\"");

    static Map<String, String> parseLookupResponse(String json) {
        Map<String, String> result = new HashMap<>();
        if (json == null || json.isEmpty()) return result;
        int key = json.indexOf("\"locations\"");
        if (key < 0) return result;
        int colon = json.indexOf(':', key + 11);
        if (colon < 0) return result;
        int open = json.indexOf('{', colon + 1);
        if (open < 0) return result;
        int close = json.indexOf('}', open + 1);
        if (close < 0) return result;
        Matcher matcher = LOCATION_PAIR.matcher(json.substring(open + 1, close));
        while (matcher.find()) {
            result.put(matcher.group(1), matcher.group(2));
        }
        return result;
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
        DISK.schedule(AccountLocationFilter::flushCache, SAVE_DELAY_MS, TimeUnit.MILLISECONDS);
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
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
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
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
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

    private static CoroutineContext emptyCoroutineContext() {
        if (emptyContext != null) return emptyContext;
        try {
            for (Field field : EmptyCoroutineContext.class.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && field.getType() == EmptyCoroutineContext.class) {
                    field.setAccessible(true);
                    Object value = field.get(null);
                    if (value instanceof CoroutineContext ctx) {
                        emptyContext = ctx;
                        return ctx;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return EmptyCoroutineContext.INSTANCE;
    }

    private static void request(Object source, String authorId) {
        final CoroutineContext context = emptyCoroutineContext();
        Continuation<Object> completion = new Continuation<>() {
            @Override public CoroutineContext getContext() { return context; }
            @Override public void resumeWith(Object result) {
                boolean failed = result != null && result.getClass().getName().endsWith("Result$Failure");
                finish(source, authorId, failed);
            }
        };
        try {
            ContinuationImpl continuation = new ContinuationImpl(completion) {
                @Override protected Object invokeSuspend(Object result) { return result; }
            };
            Object ret = lookupById(source, authorId, continuation);
            if (!(ret instanceof CoroutineSingletons)) {
                finish(source, authorId, false);
            }
        } catch (RuntimeException | LinkageError ignored) {
            finish(source, authorId, true);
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

    static final class LocationOption {
        final String code;
        final String displayName;
        final String emoji;
        final boolean region;
        final String searchText;

        LocationOption(String code, String displayName, String emoji, boolean region, String searchText) {
            this.code = code;
            this.displayName = displayName;
            this.emoji = emoji;
            this.region = region;
            this.searchText = searchText;
        }
    }

    static List<LocationOption> locationCatalog() {
        return CATALOG;
    }

    static String flagEmoji(String code) {
        if (code != null && code.length() == 2) {
            char first = code.charAt(0);
            char second = code.charAt(1);
            if (first >= 'A' && first <= 'Z' && second >= 'A' && second <= 'Z') {
                int cp1 = 0x1F1E6 + (first - 'A');
                int cp2 = 0x1F1E6 + (second - 'A');
                return new String(Character.toChars(cp1)) + new String(Character.toChars(cp2));
            }
        }
        return GLOBE_EMOJI;
    }

    static Set<String> readBlockedCodes() {
        if (!SettingsRegistry.isLoaded()) {
            SettingsRegistry.load();
        }
        return parseBlockedCodes(SettingsRegistry.getStringOrDefault(SETTING, DEFAULT_RULES));
    }

    static void writeBlockedCodes(Set<String> codes) {
        if (!SettingsRegistry.isLoaded()) {
            SettingsRegistry.load();
        }
        Setting<?> setting = SettingsRegistry.settingOrNull(SETTING);
        if (setting instanceof StringSetting text) {
            text.save(serializeBlockedCodes(codes));
        }
    }

    static Set<String> parseBlockedCodes(String json) {
        try {
            return new LinkedHashSet<>(parse(json));
        } catch (IOException | IllegalArgumentException | IllegalStateException ignored) {
            return new LinkedHashSet<>();
        }
    }

    static String serializeBlockedCodes(Set<String> codes) {
        if (codes == null || codes.isEmpty()) return DEFAULT_RULES;
        StringBuilder out = new StringBuilder("[");
        boolean first = true;
        for (String code : codes) {
            String value = serializationValue(code);
            if (value == null) continue;
            if (!first) out.append(',');
            first = false;
            out.append('"').append(value).append('"');
        }
        out.append(']');
        return out.toString();
    }

    private static String serializationValue(String code) {
        if (code == null) return null;
        String regionName = REGION_NAMES.get(code);
        if (regionName != null) return regionName;
        if (code.length() == 2 && code.equals(LABELS.get(normalize(code)))) {
            return code;
        }
        return null;
    }

    private static Map<String, String> regionNames() {
        Map<String, String> names = new LinkedHashMap<>();
        for (String[] region : CANONICAL_REGIONS) {
            names.put(region[1], region[0]);
        }
        return Collections.unmodifiableMap(names);
    }

    private static List<LocationOption> buildLocationCatalog() {
        Map<String, StringBuilder> aliasesByCode = new HashMap<>();
        for (Map.Entry<String, String> entry : LABELS.entrySet()) {
            aliasesByCode.computeIfAbsent(entry.getValue(), ignored -> new StringBuilder())
                    .append(' ')
                    .append(entry.getKey());
        }

        List<LocationOption> regions = new ArrayList<>(CANONICAL_REGIONS.length);
        for (String[] region : CANONICAL_REGIONS) {
            String canonicalName = region[0];
            String code = region[1];
            String displayName = "145".equals(code) ? "Western Asia (Middle East)" : canonicalName;
            String search = buildSearchText(displayName, code, aliasesByCode.get(code));
            regions.add(new LocationOption(code, displayName, GLOBE_EMOJI, true, search));
        }
        regions.sort((left, right) -> left.displayName.compareToIgnoreCase(right.displayName));

        String[] isoCountries = Locale.getISOCountries();
        List<LocationOption> countries = new ArrayList<>(isoCountries.length);
        for (String code : isoCountries) {
            Locale locale = new Locale.Builder().setRegion(code).build();
            String displayName = locale.getDisplayCountry(Locale.ENGLISH);
            if (displayName.isEmpty()) displayName = code;
            String search = buildSearchText(displayName, code, aliasesByCode.get(code));
            countries.add(new LocationOption(code, displayName, flagEmoji(code), false, search));
        }
        countries.sort((left, right) -> left.displayName.compareToIgnoreCase(right.displayName));

        List<LocationOption> all = new ArrayList<>(regions.size() + countries.size());
        all.addAll(regions);
        all.addAll(countries);
        return Collections.unmodifiableList(all);
    }

    private static String buildSearchText(String displayName, String code, StringBuilder aliases) {
        StringBuilder search = new StringBuilder();
        search.append(normalize(displayName)).append(' ').append(normalize(code));
        if (aliases != null) {
            search.append(aliases);
        }
        return search.toString();
    }

    private static Map<String, String> locationLabels() {
        Map<String, String> labels = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            labels.put(normalize(code), code);
            Locale locale = new Locale.Builder().setRegion(code).build();
            labels.put(normalize(locale.getDisplayCountry(Locale.ENGLISH)), code);
        }
        for (String[] region : CANONICAL_REGIONS) {
            labels.put(normalize(region[0]), region[1]);
        }
        String[][] regionAliases = {
                {"Middle East", "145"},
                {"West Asia", "145"},
                {"South East Asia", "035"},
                {"West Europe", "155"},
                {"East Europe", "151"}
        };
        for (String[] region : regionAliases) labels.put(normalize(region[0]), region[1]);
        String[][] aliases = {
                {"uk", "GB"},
                {"usa", "US"},
                {"united states", "US"},
                {"united kingdom", "GB"},
                {"myanmar", "MM"},
                {"burma", "MM"},
                {"palestine", "PS"},
                {"state of palestine", "PS"},
                {"democratic republic of the congo", "CD"},
                {"dr congo", "CD"},
                {"drc", "CD"},
                {"congo", "CG"},
                {"republic of the congo", "CG"},
                {"ivory coast", "CI"},
                {"cote d'ivoire", "CI"},
                {"sao tome and principe", "ST"},
                {"cabo verde", "CV"},
                {"cape verde", "CV"},
                {"turkey", "TR"},
                {"czech republic", "CZ"},
                {"swaziland", "SZ"},
                {"eswatini", "SZ"},
                {"east timor", "TL"},
                {"timor-leste", "TL"},
                {"hong kong", "HK"},
                {"macau", "MO"},
                {"macao", "MO"},
                {"south korea", "KR"},
                {"north korea", "KP"},
                {"russia", "RU"},
                {"taiwan", "TW"},
                {"vietnam", "VN"},
                {"laos", "LA"},
                {"syria", "SY"},
                {"iran", "IR"},
                {"venezuela", "VE"},
                {"bolivia", "BO"},
                {"tanzania", "TZ"},
                {"moldova", "MD"},
                {"brunei", "BN"},
                {"north macedonia", "MK"},
                {"macedonia", "MK"},
                {"vatican city", "VA"},
                {"bosnia and herzegovina", "BA"},
                {"trinidad and tobago", "TT"},
                {"antigua and barbuda", "AG"},
                {"saint kitts and nevis", "KN"},
                {"saint lucia", "LC"},
                {"saint vincent and the grenadines", "VC"},
                {"micronesia", "FM"},
        };
        for (String[] alias : aliases) labels.put(normalize(alias[0]), alias[1]);
        return Collections.unmodifiableMap(labels);
    }

    static String locationCode(String label) {
        return label == null ? null : LABELS.get(normalize(label));
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
