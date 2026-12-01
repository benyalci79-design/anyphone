package com.ylc.anyphone;

import android.content.Context;
import android.util.Log;

/**
 * Ebeveyne uyari gonderir.
 *
 * Yerel mimaride merkezi bir push sunucusu yok; bu yuzden uyari:
 *  1) O anda bagli bir izleyici varsa aninda gonderilir,
 *  2) Her durumda kuyruga yazilir; izleyici sonradan baglandiginda iletilir.
 */
public final class Alerts {

    private static final String TAG = "AnyPhone/Alerts";
    private static final String PREF_PENDING = "pendingAlert";

    private Alerts() { }

    public static void notifyParent(Context c, String message) {
        Log.w(TAG, "uyari: " + message);
        boolean sent = CaptureService.sendAlert(message);
        if (!sent) {
            Prefs.get(c).edit().putString(PREF_PENDING, message).apply();
        }
    }

    /** Izleyici baglandiginda bekleyen uyariyi gonderir. */
    public static void flushPending(Context c) {
        String pending = Prefs.get(c).getString(PREF_PENDING, null);
        if (pending == null || pending.isEmpty()) return;
        if (CaptureService.sendAlert(pending)) {
            Prefs.get(c).edit().remove(PREF_PENDING).apply();
            Log.i(TAG, "bekleyen uyari iletildi");
        }
    }
}
