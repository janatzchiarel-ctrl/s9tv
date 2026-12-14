package ro.ioan.s9tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** The two Stremio API calls Acasa needs: log in (once, for a session key) and read the library. */
final class StremioApi {
    private static final String BASE = "https://api.strem.io/api/";

    static class AuthException extends Exception {
        AuthException(String m) {
            super(m);
        }
    }

    static class Entry {
        String id, type, name, poster, videoId, mtime;
        float progress;
        boolean started, temp, removed;
    }

    private StremioApi() {
    }

    /** Returns the session key. The password is used for this one request and never stored. */
    static String login(String email, String password) throws Exception {
        JSONObject body = new JSONObject();
        body.put("type", "Auth");
        body.put("email", email);
        body.put("password", password);
        body.put("facebook", false);
        JSONObject res = post("login", body);
        if (res.has("error")) throw new AuthException(message(res.get("error")));
        return res.getJSONObject("result").getString("authKey");
    }

    /** Items that were started and not finished, most recently watched first. */
    static List<Entry> continueWatching(String authKey) throws Exception {
        JSONObject body = new JSONObject();
        body.put("authKey", authKey);
        body.put("collection", "libraryItem");
        body.put("ids", new JSONArray());
        body.put("all", true);
        JSONObject res = post("datastoreGet", body);
        if (res.has("error")) throw new AuthException(message(res.get("error")));
        JSONArray items = res.getJSONArray("result");
        List<Entry> out = new ArrayList<Entry>();
        int removed = 0, other = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.getJSONObject(i);
            if (it.optBoolean("removed")) removed++;
            else if (!it.optString("type").equals("movie") && !it.optString("type").equals("series")) other++;
            // "removed" items left the library but keep their progress, and Stremio still lists
            // them under continue watching; they are kept here and flagged.
            String type = it.optString("type");
            if (!type.equals("movie") && !type.equals("series")) continue;
            JSONObject st = it.optJSONObject("state");
            if (st == null) continue;
            long offset = st.optLong("timeOffset"), dur = st.optLong("duration");
            String video = st.isNull("video_id") ? "" : st.optString("video_id", "");
            float progress = dur > 0 ? offset / (float) dur : 0f;
            Entry e = new Entry();
            e.temp = it.optBoolean("temp");
            e.removed = it.optBoolean("removed");
            // started, or a series whose next episode is waiting; the rest is plain library
            e.started = (offset > 0 || (type.equals("series") && video.length() > 0))
                    && !(progress > 0.93f && type.equals("movie"));
            e.id = it.optString("_id");
            e.type = type;
            e.name = it.optString("name");
            e.poster = it.isNull("poster") ? null : it.optString("poster", null);
            e.videoId = video.length() > 0 ? video : null;
            e.mtime = it.optString("_mtime");
            e.progress = progress;
            out.add(e);
        }
        android.util.Log.i("Acasa", "library: " + items.length() + " items, " + removed + " removed, "
                + other + " other types, " + out.size() + " shown");
        Collections.sort(out, new Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                return b.mtime.compareTo(a.mtime);
            }
        });
        return out;
    }

    private static String message(Object err) {
        if (err instanceof JSONObject) return ((JSONObject) err).optString("message", "error");
        return String.valueOf(err);
    }

    private static JSONObject post(String method, JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + method).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(20000);
        h.setRequestMethod("POST");
        h.setRequestProperty("Content-Type", "application/json");
        h.setDoOutput(true);
        OutputStream os = h.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.close();
        InputStream in = h.getResponseCode() >= 400 ? h.getErrorStream() : h.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new JSONObject(bo.toString("UTF-8"));
    }
}
