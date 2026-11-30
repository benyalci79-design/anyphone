package com.ylc.anyphone;

import android.content.Context;
import android.content.SharedPreferences;

/** Uygulama ayarlari (sunucu, oda, PIN, kalite). */
public final class Prefs {

    private static final String NAME = "anyphone";

    private Prefs() { }

    public static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** Bos ise PC relay'i kullanilmaz; sadece telefondaki yerel sunucu calisir. */
    public static String server(Context c) {
        return get(c).getString("server", "");
    }

    public static String room(Context c) {
        return get(c).getString("room", "home");
    }

    public static String pin(Context c) {
        return get(c).getString("pin", "482913");
    }

    public static boolean keepAwake(Context c) {
        return get(c).getBoolean("keepAwake", true);
    }

    public static int bitrate(Context c) {
        return get(c).getInt("bitrate", 4_000_000);
    }

    public static int maxLongEdge(Context c) {
        return get(c).getInt("maxLongEdge", 1440);
    }

    public static boolean autoStartOnBoot(Context c) {
        return get(c).getBoolean("autoStartOnBoot", true);
    }
}
