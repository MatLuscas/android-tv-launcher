package io.github.customhome.launcher.homeassistant;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Json;
import io.github.customhome.launcher.core.Net;
import io.github.customhome.launcher.core.Transport;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Home Assistant over its REST API (/api/states, /api/services) with a long-lived access token.
 * Everything comes from {@code homeassistant.json} (launcher/homeassistant.json, which git ignores because it
 * holds the token; see homeassistant.example.json). build-and-install pushes it to the app's external files folder; the launcher
 * moves it from there into its private storage at the next look, so the token does not stay on shared storage.
 * Without that file, or without url and token in it, Home Assistant stays out of sight.
 * The home screen, the screensaver and the notices all ask for the status; they share one request (status).
 * The home screen shows only what is out of the ordinary ("alerts": a window open, the dryer running), so on a
 * normal evening the pill is just the house, and OK on it offers the buttons.
 * Network methods block: call them off the main thread.
 */
public final class HomeAssistant {
    private static final String TAG = "TvHome.HA";
    static final String FILE_NAME = "homeassistant.json";

    /** One entity for a button: its id and, if the file gives one, a shorter name than Home Assistant's. */
    static final class Item {
        public final String entity;
        public final String name;

        Item(String entity, String name) {
            this.entity = entity;
            this.name = name;
        }
    }

    /** An entity's state as the launcher shows it. */
    static final class State {
        public final String entity;
        public final String name;
        /** "21,5 °C", "offen", "an", "23:40". */
        final String value;
        /** For lights and switches: on now (the card marks the row). */
        final boolean on;

        State(String entity, String name, String value, boolean on) {
            this.entity = entity;
            this.name = name;
            this.value = value;
            this.on = on;
        }
    }

    /**
     * Something to point out while it holds: the entity is in one of the "when" states (default "on", so a binary
     * sensor that fires), its number is below "below" / above "above", or its text has "contains" in it; with
     * "recent_min" only while the entity was updated in the last that many minutes (a message sensor that keeps
     * the last message for ever). "until" ({"entity", "state"}) ends it once that entity has gone into that state
     * since this one was updated: the robot that reported an empty tank has cleaned again, so it was refilled. The text may name values: {value} for
     * this entity's, {sensor.x} for another's ("Trockner fertig um {sensor.trockner_endzeit}"). With "notify" it
     * also shows as a card over the film the moment it starts to hold (HaNotices).
     */
    static final class Alert {
        public final String entity;
        final List<String> when;
        final double below, above;
        final String contains;
        final int recentMin;
        final String untilEntity, untilState;
        final String text;
        final boolean notify;

        Alert(JSONObject o, String entity, List<String> when, String text) {
            this.entity = entity;
            this.when = when;
            this.below = o.optDouble("below", Double.NaN);
            this.above = o.optDouble("above", Double.NaN);
            this.contains = Json.string(o, "contains", "").toLowerCase(Locale.ROOT);
            this.recentMin = o.optInt("recent_min", 0);
            JSONObject u = o.optJSONObject("until");
            this.untilEntity = u == null ? "" : Json.string(u, "entity", "");
            this.untilState = u == null ? "" : Json.string(u, "state", "");
            this.text = text;
            this.notify = Json.bool(o, "notify", false);
        }
    }

    /** The robot vacuum ("vacuum" in the file) as its card shows it. */
    public static final class Vacuum {
        public final String entity;
        public final String name;
        /** Home Assistant's vacuum state: cleaning, paused, returning, idle, docked, error. */
        final String state;
        /** When it went into that state (epoch ms), 0 if unknown. */
        final long since;
        /** Area cleaned this run in m², NaN when the robot doesn't say; battery in %, -1 likewise. */
        final double area;
        final int battery;
        /** Minutes cleaned this run from the robot itself, -1 when it doesn't say (then since counts). */
        final int minutes;
        /** The robot's own word for what it does ("Sweeping", "Relocation"), empty when it gives none. */
        final String desc;
        /** Its error code, 0 for none: the Xiaomi robot stays "paused" with a wheel stuck and only says so here. */
        final int error;
        /** Why, in words, from its last message ("Antriebsrad blockiert."), empty when there is none from this error. */
        final String problem;

        public Vacuum(String entity, String name, String state, long since, double area, int battery, int minutes,
                String desc,
                int error, String problem) {
            this.entity = entity;
            this.name = name;
            this.state = state;
            this.since = since;
            this.area = area;
            this.battery = battery;
            this.minutes = minutes;
            this.desc = desc;
            this.error = error;
            this.problem = problem;
        }

        /** "%s saugt", "%s fährt zurück": its state in words, for the card and the screensaver. */
        public int statusText() {
            if (needsHelp()) return R.string.vac_error;
            if (locating()) return R.string.vac_locating;
            switch (state) {
                case "cleaning": return R.string.vac_cleaning;
                case "paused": return R.string.vac_paused;
                case "returning": return R.string.vac_returning;
                default: return R.string.vac_idle;
            }
        }

        /** Stuck or otherwise needing a hand, whatever state Home Assistant shows. */
        public boolean needsHelp() {
            return state.equals("error") || error != 0;
        }

        /**
         * Home Assistant says idle while the Xiaomi robot finds its place on the map at the start ("Relocation"):
         * that is part of cleaning, not standing about.
         */
        boolean locating() {
            return state.equals("idle") && desc.equalsIgnoreCase("Relocation");
        }

        /** Out of its dock: the card shows. */
        public boolean out() {
            return state.equals("cleaning") || state.equals("paused") || state.equals("returning")
                    || state.equals("idle") || state.equals("error");
        }
    }

    /** What one look at Home Assistant found: the alerts that hold now, the buttons' states and the vacuum. */
    public static final class Status {
        public final List<String> alerts;
        /** The holding alerts with "notify", by entity and text template, to their text now. */
        final Map<String, String> notices;
        final Map<String, State> buttons;
        /** Null without a "vacuum" in the file or when Home Assistant doesn't know it. */
        public final Vacuum vacuum;
        /** Everyone in "music_only_home" is out: what plays is on their phone, not here. */
        public final boolean musicAway;

        public Status(List<String> alerts, Map<String, String> notices, Map<String, State> buttons, Vacuum vacuum,
                boolean musicAway) {
            this.alerts = alerts;
            this.notices = notices;
            this.buttons = buttons;
            this.vacuum = vacuum;
            this.musicAway = musicAway;
        }
    }

    /** The settings from homeassistant.json. */
    public static final class Settings {
        final String url;
        final String token;
        /** With "ca" set: https trusts this certificate alone, for a Home Assistant behind its own CA. Null otherwise. */
        final SSLSocketFactory tls;
        private final boolean caUsable;
        /** Shown in the pill and the card while they hold, in this order. */
        public final List<Alert> alerts;
        /** Scenes, scripts, lights and switches the card offers as buttons. */
        final List<Item> buttons;
        /** The robot vacuum with its own card while it is out, or null. */
        public final Item vacuum;
        /** The message sensor of its app ("Robi: Antriebsrad blockiert."), for the reason on the card; may be empty. */
        final String vacuumMessage;
        /** Video apps whose playback runs the media scenes (default: config.xml pause_screen_apps). */
        final List<String> mediaApps;
        /** Entities to run when a video starts, pauses or stops; empty for nothing. */
        public final String onPlay, onPause, onStop;
        /** Media scenes only while it is dark outside (Night: sunset to sunrise). */
        final boolean onlyWhenDark;
        /** Switched on when the TV goes off between bedFrom and bedUntil (hours): the bed lamps. */
        public final List<String> bedLights;
        public final int bedFrom, bedUntil;
        /** People (person.*): with all of them out, music is not shown. Empty: always shown. */
        final List<String> musicOnlyHome;

        private Settings(JSONObject o, Context ctx) {
            String u = Json.string(o, "url", "");
            while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
            url = u;
            token = Json.string(o, "token", "");
            String ca = Json.string(o, "ca", "");
            SSLSocketFactory factory = null;
            try {
                if (!ca.isEmpty()) factory = trustOnly(ca);
            } catch (GeneralSecurityException | IOException e) {
                Log.w(TAG, "ca in homeassistant.json: " + e);
            }
            tls = factory;
            caUsable = ca.isEmpty() || factory != null;
            alerts = alerts(o.optJSONArray("alerts"));
            buttons = items(o.optJSONArray("buttons"));
            JSONArray v = new JSONArray();
            if (o.opt("vacuum") != null) v.put(o.opt("vacuum"));
            List<Item> vac = items(v);
            vacuum = vac.isEmpty() ? null : vac.get(0);
            JSONObject vo = o.optJSONObject("vacuum");
            vacuumMessage = vo == null ? "" : Json.string(vo, "message", "");
            JSONObject m = o.optJSONObject("media");
            if (m == null) m = new JSONObject();
            List<String> apps = Json.stringList(m, "apps", null);
            mediaApps = apps != null ? apps
                    : Arrays.asList(ctx.getResources().getStringArray(R.array.pause_screen_apps));
            onPlay = Json.string(m, "play", "");
            onPause = Json.string(m, "pause", "");
            onStop = Json.string(m, "stop", "");
            onlyWhenDark = Json.bool(m, "only_when_dark", false);
            JSONObject off = o.optJSONObject("tv_off");
            if (off == null) off = new JSONObject();
            List<String> lights = Json.stringList(off, "turn_on", null);
            bedLights = lights != null ? lights : Collections.<String>emptyList();
            bedFrom = off.optInt("from_hour", 20);
            bedUntil = off.optInt("until_hour", 5);
            List<String> home = Json.stringList(o, "music_only_home", null);
            musicOnlyHome = home != null ? home : Collections.<String>emptyList();
        }

        boolean ready() {
            if (url.isEmpty() || token.isEmpty() || !caUsable) return false;
            if (safeForToken(url)) return true;
            Log.w(TAG, "not sending the token over plain http outside the home network: use https");
            return false;
        }

        public boolean media() {
            return ready() && !mediaApps.isEmpty();
        }
    }

    private static Settings cached;
    private static long cachedStamp = -1;

    private HomeAssistant() {}

    /** The settings, or null without a usable file. Re-read when the file changes, so a new push needs no restart. */
    public static synchronized Settings settings(Context ctx) {
        takePushedFile(ctx);
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        long stamp = f != null && f.isFile() ? f.lastModified() ^ f.length() : 0;
        if (stamp != cachedStamp) {
            cachedStamp = stamp;
            JSONObject o = stamp == 0 ? null : Json.read(f);
            Settings s = o == null ? null : new Settings(o, ctx);
            cached = s != null && s.ready() ? s : null;
        }
        return cached;
    }

    private static List<Item> items(JSONArray a) {
        if (a == null) return Collections.emptyList();
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object v = a.opt(i);
            if (v instanceof String && !((String) v).trim().isEmpty()) {
                out.add(new Item(((String) v).trim(), null));
            } else if (v instanceof JSONObject) {
                String e = Json.string((JSONObject) v, "entity", "");
                String n = Json.string((JSONObject) v, "name", "");
                if (!e.isEmpty()) out.add(new Item(e, n.isEmpty() ? null : n));
            }
        }
        return out;
    }

    private static List<Alert> alerts(JSONArray a) {
        if (a == null) return Collections.emptyList();
        List<Alert> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String e = Json.string(o, "entity", ""), text = Json.string(o, "text", "");
            if (e.isEmpty() || text.isEmpty()) continue;
            List<String> when = Json.stringList(o, "when", null);
            if (when == null) {
                String one = Json.string(o, "when", "");
                boolean other = o.has("below") || o.has("above") || o.has("contains");
                when = !one.isEmpty() ? Collections.singletonList(one)
                        : other ? Collections.<String>emptyList() : Collections.singletonList("on");
            }
            out.add(new Alert(o, e, when, text));
        }
        return out;
    }

    // ---- reading -----------------------------------------------------------------------------------

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+\\.[a-z0-9_]+|value)\\}");

    /** A file just pushed moves into private storage; one that does not read as settings stays where it is. */
    private static void takePushedFile(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        File pushed = dir == null ? null : new File(dir, FILE_NAME);
        if (pushed == null || !pushed.isFile()) return;
        JSONObject o = Json.read(pushed);
        if (o == null || o.optString("token").isEmpty()) return;
        File target = new File(ctx.getFilesDir(), FILE_NAME), part = new File(ctx.getFilesDir(), FILE_NAME + ".part");
        try (OutputStream out = new FileOutputStream(part)) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "settings not moved: " + e);
            return;
        }
        if (part.renameTo(target) && pushed.delete()) Log.i(TAG, "settings moved to private storage");
    }

    /** At most one request in this time, however many parts of the launcher ask. Actions start it over (forgetStatus). */
    private static final long STATUS_MAX_AGE_MS = 15_000;
    /** Its own lock: settings() runs on the main thread and must not wait for the network. */
    private static final Object STATUS_LOCK = new Object();
    private static Status lastStatus;
    private static Settings lastStatusFor;
    private static volatile long lastStatusAt = -STATUS_MAX_AGE_MS;

    /** What the house looks like now, or null when Home Assistant does not answer. */
    public static Status status(Context ctx, Settings s) {
        synchronized (STATUS_LOCK) {
            long now = SystemClock.elapsedRealtime();
            if (lastStatus != null && lastStatusFor == s && now - lastStatusAt < STATUS_MAX_AGE_MS) return lastStatus;
            Status fresh = readStatus(ctx, s);
            if (fresh != null) {
                lastStatus = fresh;
                lastStatusFor = s;
                lastStatusAt = SystemClock.elapsedRealtime();
            }
            return fresh;
        }
    }

    /** Something was switched: the next look must see it. */
    private static void forgetStatus() {
        lastStatusAt = -STATUS_MAX_AGE_MS;
    }

    /**
     * The token must not cross the internet unencrypted: plain http only to an address in the home network.
     * Android allows http for the whole app because Home Assistant mostly answers that way at home; this is the limit.
     */
    static boolean safeForToken(String url) {
        try {
            URI uri = new URI(url);
            if ("https".equals(uri.getScheme())) return true;
            String host = uri.getHost();
            if (!"http".equals(uri.getScheme()) || host == null) return false;
            if (host.equals("localhost") || host.endsWith(".local") || host.endsWith(".lan")
                    || host.endsWith(".home.arpa")) return true;
            Matcher m = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}").matcher(host);
            if (!m.matches()) return false;
            int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** A socket factory that accepts only servers below this CA (PEM), not the ones Android trusts otherwise. */
    static SSLSocketFactory trustOnly(String pem) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        store.setCertificateEntry("ca", CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII))));
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trust.getTrustManagers(), null);
        return context.getSocketFactory();
    }

    /** One request for all states, then the alerts that hold and the buttons' states; null when offline. */
    private static Status readStatus(Context ctx, Settings s) {
        Map<String, JSONObject> all = new HashMap<>();
        try {
            JSONArray a = new JSONArray(request(s, "GET", "/api/states", null));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) all.put(o.optString("entity_id"), o);
            }
        } catch (Exception e) {
            Log.w(TAG, "states: " + e);
            return null;
        }
        List<String> alerts = new ArrayList<>();
        Map<String, String> notices = new java.util.LinkedHashMap<>();
        for (Alert al : s.alerts) {
            JSONObject o = all.get(al.entity);
            if (o == null || !holds(al, o) || ended(s, al, o)) continue;
            Matcher m = PLACEHOLDER.matcher(al.text);
            StringBuffer text = new StringBuffer();
            while (m.find()) {
                JSONObject v = m.group(1).equals("value") ? o : all.get(m.group(1));
                String value = v == null ? "–" : format(ctx, new Item(v.optString("entity_id"), null), v).value;
                m.appendReplacement(text, Matcher.quoteReplacement(value));
            }
            m.appendTail(text);
            alerts.add(text.toString());
            if (al.notify) notices.put(al.entity + " " + al.text, text.toString());
        }
        Map<String, State> buttons = new HashMap<>();
        for (Item it : s.buttons) {
            JSONObject o = all.get(it.entity);
            if (o != null) buttons.put(it.entity, format(ctx, it, o));
        }
        return new Status(alerts, notices, buttons, vacuum(s, all), musicAway(s, all));
    }

    /** Only a clear "elsewhere" counts: a phone that lost touch (unknown, unavailable) must not hide the music. */
    private static boolean musicAway(Settings s, Map<String, JSONObject> all) {
        for (String person : s.musicOnlyHome) {
            JSONObject o = all.get(person);
            String state = o == null ? "unknown" : o.optString("state");
            if (state.equals("home") || state.equals("unknown") || state.equals("unavailable")) return false;
        }
        return !s.musicOnlyHome.isEmpty();
    }

    private static Vacuum vacuum(Settings s, Map<String, JSONObject> all) {
        JSONObject o = s.vacuum == null ? null : all.get(s.vacuum.entity);
        if (o == null) return null;
        JSONObject attr = o.optJSONObject("attributes");
        if (attr == null) attr = new JSONObject();
        String name = s.vacuum.name != null ? s.vacuum.name : attr.optString("friendly_name", s.vacuum.entity);
        long since = 0;
        try {
            since = java.time.OffsetDateTime.parse(o.optString("last_changed")).toInstant().toEpochMilli();
        } catch (Exception ignored) {
            // no time: the card leaves out "seit … min"
        }
        // Integrations name these differently; the Xiaomi one puts them under robotic_vacuum.*.
        double area = Double.NaN;
        for (String k : new String[] {"robotic_vacuum.clean_area", "cleaned_area", "clean_area"}) {
            if (attr.has(k)) {
                area = attr.optDouble(k, Double.NaN);
                break;
            }
        }
        int battery = attr.optInt("battery_level", -1);
        int minutes = attr.has("robotic_vacuum.clean_time") ? attr.optInt("robotic_vacuum.clean_time", 0) / 60 : -1;
        String desc = attr.optString("vacuum.status_desc", "");
        int error = attr.optInt("robotic_vacuum.error", 0);
        // The reason from the robot's app message, if it came since the robot last changed (so it is about this).
        String problem = "";
        JSONObject msg = s.vacuumMessage.isEmpty() ? null : all.get(s.vacuumMessage);
        if ((error != 0 || o.optString("state").equals("error")) && msg != null) {
            try {
                long at = java.time.OffsetDateTime.parse(msg.optString("last_updated")).toInstant().toEpochMilli();
                JSONObject ma = msg.optJSONObject("attributes");
                String title = ma == null ? "" : ma.optString("title", "");
                if (title.isEmpty()) title = msg.optString("state", "");
                if (at > System.currentTimeMillis() - 60 * 60_000L) problem = title.replaceAll("[.\\s]+$", "");
            } catch (Exception ignored) {
                // no time on it: leave the reason out
            }
        }
        return new Vacuum(s.vacuum.entity, name, o.optString("state", ""), since, area, battery, minutes, desc, error,
                problem);
    }

    /** Calls a service on one entity (vacuum.pause and the like); true when Home Assistant took it. */
    public static boolean call(Settings s, String domain, String service, String entity) {
        forgetStatus();
        try {
            request(s, "POST", "/api/services/" + domain + "/" + service, new JSONObject().put("entity_id",
                    entity).toString());
            Log.i(TAG, domain + "." + service + " " + entity);
            return true;
        } catch (Exception e) {
            Log.w(TAG, domain + "." + service + " " + entity + ": " + e);
            return false;
        }
    }

    /** For "until": whether that entity went into that state after this one was last updated (from the history). */
    private static boolean ended(Settings s, Alert al, JSONObject o) {
        if (al.untilEntity.isEmpty() || al.untilState.isEmpty()) return false;
        try {
            java.time.OffsetDateTime since = java.time.OffsetDateTime.parse(o.optString("last_updated"));
            String path = "/api/history/period/" + java.net.URLEncoder.encode(since.toString(), "UTF-8")
                    + "?filter_entity_id=" + al.untilEntity + "&minimal_response&no_attributes";
            JSONArray lists = new JSONArray(request(s, "GET", path, null));
            JSONArray changes = lists.length() == 0 ? new JSONArray() : lists.getJSONArray(0);
            // The first entry is the state the period starts in, stamped with its start: only later changes count.
            for (int i = 1; i < changes.length(); i++) {
                JSONObject c = changes.getJSONObject(i);
                if (al.untilState.equals(c.optString("state"))
                        && java.time.OffsetDateTime.parse(c.optString("last_changed")).isAfter(since)) return true;
            }
            return false;
        } catch (Exception e) {
            Log.w(TAG, "history " + al.untilEntity + ": " + e);
            return false;
        }
    }

    private static boolean holds(Alert al, JSONObject o) {
        String state = o.optString("state", "");
        if (state.equals("unavailable") || state.equals("unknown") || state.isEmpty()) return false;
        if (al.recentMin > 0) {
            try {
                long age = System.currentTimeMillis()
                        - java.time.OffsetDateTime.parse(o.optString("last_updated")).toInstant().toEpochMilli();
                if (age > al.recentMin * 60_000L) return false;
            } catch (Exception e) {
                return false;
            }
        }
        if (al.when.contains(state)) return true;
        if (!al.contains.isEmpty() && state.toLowerCase(Locale.ROOT).contains(al.contains)) return true;
        if (Double.isNaN(al.below) && Double.isNaN(al.above)) return false;
        try {
            double v = Double.parseDouble(state);
            return (!Double.isNaN(al.below) && v < al.below) || (!Double.isNaN(al.above) && v > al.above);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static State format(Context ctx, Item it, JSONObject o) {
        String entity = it.entity;
        String domain = entity.substring(0, Math.max(0, entity.indexOf('.')));
        JSONObject attr = o.optJSONObject("attributes");
        if (attr == null) attr = new JSONObject();
        String name = it.name != null ? it.name : attr.optString("friendly_name", entity);
        String st = o.optString("state", "");
        String cls = attr.optString("device_class", "");
        if (st.equals("unavailable") || st.equals("unknown") || st.isEmpty()) {
            return new State(entity, name, "–", false);
        }
        switch (domain) {
            case "binary_sensor": {
                boolean on = st.equals("on");
                int res;
                switch (cls) {
                    case "door": case "window": case "garage_door": case "opening": case "lock":
                        res = on ? R.string.ha_open : R.string.ha_closed;
                        break;
                    case "motion": case "occupancy": case "presence":
                        res = on ? R.string.ha_motion : R.string.ha_still;
                        break;
                    default:
                        res = on ? R.string.ha_on : R.string.ha_off;
                }
                return new State(entity, name, ctx.getString(res), on);
            }
            case "light": case "switch": case "fan": case "input_boolean": case "media_player": {
                boolean on = !st.equals("off") && !st.equals("standby") && !st.equals("idle");
                String value = st.equals("on") ? ctx.getString(R.string.ha_on)
                        : st.equals("off") ? ctx.getString(R.string.ha_off) : st;
                if (domain.equals("light") && on && attr.has("brightness")) {
                    value = Math.round(attr.optDouble("brightness", 255) * 100 / 255) + " %";
                }
                return new State(entity, name, value, on);
            }
            case "lock":
                return new State(entity, name, ctx.getString(st.equals("locked") ? R.string.ha_locked
                        : R.string.ha_unlocked),
                        st.equals("locked"));
            case "cover":
                return new State(entity, name, ctx.getString(st.equals("closed") ? R.string.ha_closed
                        : R.string.ha_open),
                        !st.equals("closed"));
            case "person": case "device_tracker":
                return new State(entity, name, st.equals("home") ? ctx.getString(R.string.ha_home)
                        : st.equals("not_home") ? ctx.getString(R.string.ha_away) : st, st.equals("home"));
            case "climate": {
                double cur = attr.optDouble("current_temperature", Double.NaN);
                if (!Double.isNaN(cur)) return new State(entity, name, number(cur) + " °C", !st.equals("off"));
                return new State(entity, name, st, !st.equals("off"));
            }
            default:
                break;
        }
        if (cls.equals("timestamp")) {
            try {
                java.time.ZonedDateTime t = java.time.OffsetDateTime.parse(st).atZoneSameInstant(java.time.ZoneId.systemDefault());
                String pattern = t.toLocalDate().equals(java.time.LocalDate.now()) ? "HH:mm" : "EE HH:mm";
                return new State(entity, name, t.format(java.time.format.DateTimeFormatter.ofPattern(pattern,
                        Locale.getDefault())), false);
            } catch (Exception ignored) {
                // not a time after all: shown as it comes
            }
        }
        String unit = attr.optString("unit_of_measurement", "");
        try {
            double v = Double.parseDouble(st);
            if (cls.equals("duration") && unit.equals("min") && v >= 60) {
                return new State(entity, name, String.format(Locale.ROOT, "%d:%02d h", (long) v / 60, (long) v % 60),
                        false);
            }
            return new State(entity, name, number(v) + (unit.isEmpty() ? "" : " " + unit), false);
        } catch (NumberFormatException e) {
            return new State(entity, name, st + (unit.isEmpty() ? "" : " " + unit), false);
        }
    }

    /** At most one decimal, in the TV's language: "21,5", "48". */
    private static String number(double v) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
        f.setMaximumFractionDigits(Math.abs(v) >= 100 ? 0 : 1);
        f.setGroupingUsed(false);
        return f.format(v);
    }

    // ---- acting ------------------------------------------------------------------------------------

    /**
     * Runs an entity the way its kind is run: a scene or script turns on, an automation triggers, a light,
     * switch or shutter toggles (a shutter goes the other way), a button is pressed. True when Home Assistant took the call.
     */
    static boolean run(Settings s, String entity) {
        forgetStatus();
        String domain = entity.substring(0, Math.max(0, entity.indexOf('.')));
        String service;
        switch (domain) {
            case "scene": case "script": service = "turn_on"; break;
            case "automation": service = "trigger"; break;
            case "button": case "input_button": service = "press"; break;
            case "light": case "switch": case "fan": case "input_boolean": case "media_player": case "cover": service = "toggle"; break;
            default:
                Log.w(TAG, "don't know how to run " + entity);
                return false;
        }
        try {
            JSONObject body = new JSONObject().put("entity_id", entity);
            request(s, "POST", "/api/services/" + domain + "/" + service, body.toString());
            Log.i(TAG, domain + "." + service + " " + entity);
            return true;
        } catch (Exception e) {
            Log.w(TAG, entity + ": " + e);
            return false;
        }
    }

    private static String request(Settings s, String method, String path, String body) throws IOException {
        Transport.Request r = new Transport.Request(method, s.url + path).timeouts(4000, 8000).tls(s.tls).body(body)
                .header("Authorization", "Bearer " + s.token)
                .header("Content-Type", "application/json");
        return new String(Net.readAll(Net.open(r)), StandardCharsets.UTF_8);
    }
}
