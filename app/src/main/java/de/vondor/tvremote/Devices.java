package de.vondor.tvremote;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The TVs this phone knows, kept in SharedPreferences. */
final class Devices {
    static final class Tv {
        String name;
        String host;
        /** SHA-256 of the TV's certificate after pairing; null while unpaired. */
        String pin;
        /** For Wake-on-LAN, "aa:bb:cc:dd:ee:ff"; null if not set. */
        String mac;

        Tv(String name, String host, String pin) {
            this.name = name;
            this.host = host;
            this.pin = pin;
        }

        boolean paired() {
            return pin != null;
        }
    }

    private static final String PREFS = "devices", KEY_LIST = "list", KEY_SELECTED = "selected";
    private final SharedPreferences prefs;
    final List<Tv> list = new ArrayList<>();
    int selected;

    Devices(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray a = new JSONArray(prefs.getString(KEY_LIST, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Tv tv = new Tv(o.getString("name"), o.getString("host"), o.optString("pin", null));
                tv.mac = o.optString("mac", null);
                list.add(tv);
            }
        } catch (JSONException e) {
            list.clear();
        }
        selected = Math.max(0, Math.min(prefs.getInt(KEY_SELECTED, 0), list.size() - 1));
    }

    Tv current() {
        return list.isEmpty() ? null : list.get(selected);
    }

    Tv byHost(String host) {
        for (Tv t : list) if (t.host.equals(host)) return t;
        return null;
    }

    void save() {
        JSONArray a = new JSONArray();
        try {
            for (Tv t : list) {
                JSONObject o = new JSONObject().put("name", t.name).put("host", t.host);
                if (t.pin != null) o.put("pin", t.pin);
                if (t.mac != null) o.put("mac", t.mac);
                a.put(o);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString(KEY_LIST, a.toString()).putInt(KEY_SELECTED, selected).apply();
    }
}
