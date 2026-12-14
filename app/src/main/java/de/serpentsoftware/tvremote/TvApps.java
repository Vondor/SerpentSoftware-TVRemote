package de.serpentsoftware.tvremote;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The apps on a TV's Home screen, fetched from the Vetro launcher's tile share (port 6470,
 * theme key share_apps) and cached per TV, so the grid shows at once on the next start.
 * Everything here blocks: call it off the main thread.
 */
final class TvApps {
    static final int PORT = 6470;

    static final class App {
        final String pkg, label;
        final File tile;

        App(String pkg, String label, File tile) {
            this.pkg = pkg;
            this.label = label;
            this.tile = tile;
        }

        Bitmap bitmap() {
            return tile.isFile() ? BitmapFactory.decodeFile(tile.getPath()) : null;
        }
    }

    private final File dir;
    private final String host;

    TvApps(File cacheRoot, String host) {
        this.host = host;
        this.dir = new File(cacheRoot, "apps-" + host.replaceAll("[^0-9A-Za-z.-]", "_"));
    }

    /** The list saved by the last refresh, or an empty list. */
    List<App> cached() {
        try {
            return parse(new String(Files.readAllBytes(new File(dir, "apps.json").toPath()), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return new ArrayList<>();
        }
    }

    /** Fetches the list and every tile from the TV. Throws when the TV does not share its apps. */
    List<App> refresh() throws IOException {
        byte[] json = get("/apps");
        List<App> apps;
        try {
            apps = parse(new String(json, StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("bad app list", e);
        }
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        for (App a : apps) {
            try {
                write(a.tile, get("/tile?pkg=" + URLEncoder.encode(a.pkg, "UTF-8")));
            } catch (IOException ignored) {
                // the grid shows the name without art
            }
        }
        write(new File(dir, "apps.json"), json);
        return apps;
    }

    private List<App> parse(String text) throws JSONException {
        JSONArray a = new JSONObject(text).getJSONArray("apps");
        List<App> apps = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String pkg = o.getString("pkg");
            if (!pkg.matches("[A-Za-z0-9_.]+")) continue;
            apps.add(new App(pkg, o.optString("label", pkg), new File(dir, pkg + ".png")));
        }
        return apps;
    }

    private byte[] get(String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http", host, PORT, path).openConnection();
        c.setConnectTimeout(3000);
        c.setReadTimeout(5000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 4 << 20) throw new IOException("response too large");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    private static void write(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
        }
        if (!tmp.renameTo(f)) throw new IOException("cannot write " + f);
    }
}
