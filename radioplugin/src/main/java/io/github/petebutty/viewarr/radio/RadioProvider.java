package io.github.petebutty.viewarr.radio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The Radio plugin. Previewarr asks it by name (Android's content provider calls) and it answers in JSON, as every
 * plugin of this kind does (contract 1):
 *
 *   about           what it is and what it adds: {contract, id, name, version, tile:{label, about, icon}, search}
 *   home            its page: rows of cards, [{title, items:[card]}]
 *   open   <ref>    what's inside a folder card: rows of cards
 *   search <words>  rows of cards for the words
 *   play   <ref>    what the player needs for a card: {url, title, subtitle, image, kind:"audio", live}
 *   fav    <ref>    keeps a card as a favourite, or lets it go: {fav}
 *
 * A card is {ref, title, subtitle, image, kind:"audio"|"folder", fav}. Previewarr draws the cards and plays the
 * stream; nothing is shown from here.
 *
 * The stations come from Radio Browser (radio-browser.info), a free community directory: no account, no key.
 * Favourites are kept on this TV, whole (name, picture, address), so they play even if the directory can't be reached.
 */
public class RadioProvider extends ContentProvider {
    private static final String TAG = "ViewarrRadio";
    private static final String AGENT = "ViewarrRadio/" + BuildConfig.VERSION_NAME;
    /** The directory's servers, tried in turn (the first name answers from whichever of them is up). */
    private static final String[] HOSTS = {"all.api.radio-browser.info", "de1.api.radio-browser.info", "de2.api.radio-browser.info", "fi1.api.radio-browser.info"};
    private static final String[] GENRES = {
        "pop", "rock", "news", "talk", "sport", "classical", "jazz", "dance", "electronic", "80s", "90s", "oldies",
        "classic rock", "country", "hip hop", "chillout", "indie", "metal", "reggae", "soul", "folk", "christmas",
    };
    private static final int LIMIT = 60;

    /** The server that answered last: asked first next time. */
    private static volatile String sHost;
    /** Stations seen lately, by id: so OK on a card needs no second look-up. */
    private static final Map<String, JSONObject> sSeen = new LinkedHashMap<String, JSONObject>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, JSONObject> eldest) {
            return size() > 600;
        }
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Only this app itself and apps signed with the same key (Viewarr, Previewarr); a test build also answers adb. */
    private void checkCaller() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) {
            return;
        }
        Context context = getContext();
        if (context != null && context.getPackageManager().checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH) {
            return;
        }
        if (BuildConfig.DEBUG && (uid == Process.ROOT_UID || uid == Process.SHELL_UID)) {
            return;
        }
        throw new SecurityException("Viewarr Radio only answers Viewarr and Previewarr");
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        checkCaller();
        Bundle out = new Bundle();
        long token = Binder.clearCallingIdentity();
        try {
            out.putString("json", String.valueOf(run(method, arg == null ? "" : arg)));
        } catch (Throwable e) {
            Log.w(TAG, method + " failed", e);
            out.putString("error", e instanceof Problem ? e.getMessage() : "Radio stations couldn't be reached (" + e.getClass().getSimpleName() + ")");
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return out;
    }

    /** Something to say to the person as it is. */
    private static class Problem extends Exception {
        Problem(String message) {
            super(message);
        }
    }

    private Object run(String method, String arg) throws Exception {
        switch (method) {
            case "about":
                return about();
            case "home":
                return home();
            case "open":
                return open(arg);
            case "search":
                return search(arg);
            case "play":
                return play(arg);
            case "fav":
                return fav(arg);
            default:
                throw new Problem("This Viewarr Radio doesn't know \"" + method + "\": it may need updating");
        }
    }

    private JSONObject about() throws Exception {
        return new JSONObject()
            .put("contract", 1)
            .put("id", "radio")
            .put("name", "Radio")
            .put("version", BuildConfig.VERSION_NAME)
            .put("search", true)
            .put("tile", new JSONObject().put("label", "Radio").put("icon", "radio")
                .put("about", "Internet radio: stations from around the world, by country and genre, and your favourites."));
    }

    // ---- The page -------------------------------------------------------------------------------------------------

    private JSONArray home() throws Exception {
        JSONArray rows = new JSONArray();
        JSONArray favs = favourites();
        if (favs.length() > 0) {
            rows.put(row("Favourites", marked(favs)));
        }
        String country = Locale.getDefault().getCountry();
        Exception failed = null;
        if (country != null && country.length() == 2) {
            try {
                rows.put(row("Popular in " + countryName(country), stations("stations/search?countrycode=" + enc(country) + "&order=clickcount&reverse=true")));
            } catch (Exception e) {
                failed = e;
            }
        }
        try {
            rows.put(row("Popular around the world", stations("stations/search?order=clickcount&reverse=true")));
        } catch (Exception e) {
            failed = e;
        }
        // (No directory, but favourites to show: the page is those, not an error.)
        if (failed != null && favs.length() == 0) {
            throw failed;
        }
        JSONArray genres = new JSONArray();
        for (String g : GENRES) {
            genres.put(folder("t:" + g, title(g), "Genre"));
        }
        rows.put(row("Genres", genres));
        try {
            rows.put(row("Countries", countries()));
        } catch (Exception e) {
            Log.w(TAG, "countries failed", e);
        }
        return rows;
    }

    private JSONArray open(String ref) throws Exception {
        JSONArray rows = new JSONArray();
        if (ref.startsWith("t:")) {
            String tag = ref.substring(2);
            rows.put(row(title(tag), stations("stations/search?tag=" + enc(tag) + "&tagExact=true&order=clickcount&reverse=true")));
        } else if (ref.startsWith("c:")) {
            String code = ref.substring(2);
            rows.put(row(countryName(code), stations("stations/search?countrycode=" + enc(code) + "&order=clickcount&reverse=true")));
        } else {
            throw new Problem("There's nothing inside that");
        }
        return rows;
    }

    private JSONArray search(String words) throws Exception {
        JSONArray rows = new JSONArray();
        String q = words.trim();
        if (q.isEmpty()) {
            return rows;
        }
        JSONArray found = stations("stations/search?name=" + enc(q) + "&order=clickcount&reverse=true");
        if (found.length() > 0) {
            rows.put(row("Stations", found));
        }
        return rows;
    }

    private JSONObject play(String ref) throws Exception {
        JSONObject s = station(ref);
        String url = s.optString("url");
        if (url.isEmpty()) {
            throw new Problem("That station has no address to play");
        }
        // (The directory counts a play, which is how its "popular" lists are made. Not waited for.)
        if (ref.startsWith("s:")) {
            final String id = ref.substring(2);
            new Thread(() -> {
                try {
                    get("url/" + id);
                } catch (Exception ignored) {
                }
            }).start();
        }
        return new JSONObject().put("url", url).put("title", s.optString("title")).put("subtitle", s.optString("subtitle"))
            .put("image", s.optString("image")).put("kind", "audio").put("live", true);
    }

    // ---- Favourites -----------------------------------------------------------------------------------------------

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences("radio", Context.MODE_PRIVATE);
    }

    private JSONArray favourites() {
        try {
            return new JSONArray(prefs().getString("favourites", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private boolean isFavourite(JSONArray favs, String ref) {
        for (int i = 0; i < favs.length(); i++) {
            if (ref.equals(favs.optJSONObject(i).optString("ref"))) {
                return true;
            }
        }
        return false;
    }

    private JSONArray marked(JSONArray cards) throws Exception {
        for (int i = 0; i < cards.length(); i++) {
            cards.getJSONObject(i).put("fav", true);
        }
        return cards;
    }

    private synchronized JSONObject fav(String ref) throws Exception {
        JSONArray favs = favourites();
        JSONArray next = new JSONArray();
        boolean was = false;
        for (int i = 0; i < favs.length(); i++) {
            JSONObject f = favs.getJSONObject(i);
            if (ref.equals(f.optString("ref"))) {
                was = true;
            } else {
                next.put(f);
            }
        }
        if (!was) {
            JSONObject s = new JSONObject(station(ref).toString());
            s.remove("fav");
            // (Newest first.)
            JSONArray with = new JSONArray().put(s);
            for (int i = 0; i < next.length(); i++) {
                with.put(next.get(i));
            }
            next = with;
        }
        prefs().edit().putString("favourites", next.toString()).apply();
        return new JSONObject().put("fav", !was);
    }

    // ---- Stations -------------------------------------------------------------------------------------------------

    /** A station by its card's ref: a favourite, one seen lately, or looked up again. */
    private JSONObject station(String ref) throws Exception {
        JSONArray favs = favourites();
        for (int i = 0; i < favs.length(); i++) {
            JSONObject f = favs.getJSONObject(i);
            if (ref.equals(f.optString("ref"))) {
                return f;
            }
        }
        synchronized (sSeen) {
            JSONObject seen = sSeen.get(ref);
            if (seen != null) {
                return seen;
            }
        }
        if (ref.startsWith("s:")) {
            JSONArray got = stations("stations/byuuid?uuids=" + enc(ref.substring(2)));
            if (got.length() > 0) {
                return got.getJSONObject(0);
            }
        }
        throw new Problem("That station isn't in the directory any more");
    }

    /** The directory's stations for [path], as cards (each also carries its address, for play). */
    private JSONArray stations(String path) throws Exception {
        String sep = path.contains("?") ? "&" : "?";
        JSONArray in = new JSONArray(get(path + sep + "hidebroken=true&limit=" + LIMIT));
        JSONArray favs = favourites();
        JSONArray out = new JSONArray();
        for (int i = 0; i < in.length(); i++) {
            JSONObject s = in.getJSONObject(i);
            String id = s.optString("stationuuid");
            String url = s.optString("url_resolved");
            if (url.isEmpty()) {
                url = s.optString("url");
            }
            String name = s.optString("name").trim();
            if (id.isEmpty() || url.isEmpty() || name.isEmpty()) {
                continue;
            }
            String ref = "s:" + id;
            JSONObject card = new JSONObject().put("ref", ref).put("title", name).put("subtitle", about(s))
                .put("image", s.optString("favicon")).put("kind", "audio").put("url", url).put("fav", isFavourite(favs, ref));
            synchronized (sSeen) {
                sSeen.put(ref, card);
            }
            out.put(card);
        }
        return out;
    }

    /** A station's second line: where it's from and how it's sent ("United Kingdom · MP3 128k"). */
    private String about(JSONObject s) {
        StringBuilder b = new StringBuilder();
        String code = s.optString("countrycode");
        if (code.length() == 2) {
            b.append(countryName(code));
        }
        String codec = s.optString("codec");
        int rate = s.optInt("bitrate");
        if (!codec.isEmpty() && !"UNKNOWN".equalsIgnoreCase(codec)) {
            if (b.length() > 0) {
                b.append(" · ");
            }
            b.append(codec);
            if (rate > 0) {
                b.append(' ').append(rate).append('k');
            }
        }
        return b.toString();
    }

    private JSONArray countries() throws Exception {
        JSONArray in = new JSONArray(get("countries?order=stationcount&reverse=true&hidebroken=true&limit=120"));
        JSONArray out = new JSONArray();
        for (int i = 0; i < in.length(); i++) {
            JSONObject c = in.getJSONObject(i);
            String code = c.optString("iso_3166_1");
            if (code.length() != 2) {
                continue;
            }
            out.put(folder("c:" + code, countryName(code), c.optInt("stationcount") + " stations"));
        }
        return out;
    }

    private static String countryName(String code) {
        String name = new Locale("", code).getDisplayCountry();
        return name.isEmpty() ? code : name;
    }

    private static String title(String words) {
        return words.isEmpty() ? words : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    private static JSONObject row(String title, JSONArray items) throws Exception {
        return new JSONObject().put("title", title).put("items", items);
    }

    private static JSONObject folder(String ref, String title, String subtitle) throws Exception {
        return new JSONObject().put("ref", ref).put("title", title).put("subtitle", subtitle).put("kind", "folder");
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    // ---- The directory --------------------------------------------------------------------------------------------

    /** One question to the directory: the server that answered last first, then the others, once each. */
    private static String get(String path) throws Exception {
        Exception last = null;
        String first = sHost;
        if (first != null) {
            try {
                return fetch(first, path);
            } catch (Exception e) {
                last = e;
            }
        }
        for (String host : HOSTS) {
            if (host.equals(first)) {
                continue;
            }
            try {
                String body = fetch(host, path);
                sHost = host;
                return body;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Problem("Radio stations couldn't be reached");
    }

    private static String fetch(String host, String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://" + host + "/json/" + path).openConnection();
        try {
            c.setConnectTimeout(6_000);
            c.setReadTimeout(12_000);
            c.setRequestProperty("User-Agent", AGENT);
            int code = c.getResponseCode();
            if (code != 200) {
                throw new java.io.IOException("HTTP " + code);
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    // ---- Not a database: nothing to query -------------------------------------------------------------------------

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
