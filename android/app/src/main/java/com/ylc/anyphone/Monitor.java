package com.ylc.anyphone;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Ebeveyn izleme motoru: konum gecmisi, bolge (checkpoint) gecisleri,
 * pil uyarisi, ekran suresi raporu ve yatma saati denetimi.
 */
public final class Monitor {

    private static final String TAG = "AnyPhone/Monitor";
    private static final int MAX_HISTORY = 500;
    private static final String HISTORY_FILE = "location-history.json";
    private static final String PREF_ZONES = "zones";
    private static final String PREF_BED_START = "bedStart";
    private static final String PREF_BED_END = "bedEnd";

    public interface Sink {
        void send(String json);

        void alert(String message);
    }

    private final Context ctx;
    private final Sink sink;
    private final List<JSONObject> history = new ArrayList<>();
    private final List<JSONObject> zones = new ArrayList<>();
    private final List<Boolean> inside = new ArrayList<>();

    private BroadcastReceiver powerReceiver;
    private boolean batteryAlerted;
    private int lastBattery = -1;
    private String lastBedAlertDay = "";

    public Monitor(Context ctx, Sink sink) {
        this.ctx = ctx.getApplicationContext();
        this.sink = sink;
    }

    // ---- yasam dongusu ------------------------------------------------------

    public void start() {
        loadHistory();
        loadZones();
        registerPower();
    }

    public void stop() {
        if (powerReceiver != null) {
            try { ctx.unregisterReceiver(powerReceiver); } catch (Exception ignored) { }
            powerReceiver = null;
        }
    }

    /** Izleyici baglandiginda mevcut durumu gonderir. */
    public void sendState() {
        sendZones();
        sendBedtime();
        sendHistory();
        sendBattery();
    }

    // ---- konum --------------------------------------------------------------

    public void onLocation(double lat, double lng, float accuracy, long timeMs) {
        JSONObject p = new JSONObject();
        try {
            p.put("lat", lat);
            p.put("lng", lng);
            p.put("acc", accuracy);
            p.put("ts", timeMs);
        } catch (Exception e) {
            return;
        }
        history.add(p);
        while (history.size() > MAX_HISTORY) history.remove(0);
        saveHistory();

        evaluateZones(lat, lng);
    }

    public void sendHistory() {
        JSONObject o = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            for (JSONObject p : history) arr.put(p);
            o.put("type", "history");
            o.put("points", arr);
        } catch (Exception e) {
            return;
        }
        sink.send(o.toString());
    }

    private void loadHistory() {
        try {
            File f = new File(ctx.getFilesDir(), HISTORY_FILE);
            if (!f.exists()) return;
            String body = readFile(f);
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("points");
            if (arr == null) return;
            for (int i = 0; i < arr.length(); i++) history.add(arr.getJSONObject(i));
            Log.i(TAG, "konum gecmisi yuklendi: " + history.size());
        } catch (Exception e) {
            Log.w(TAG, "gecmis yuklenemedi: " + e.getMessage());
        }
    }

    private void saveHistory() {
        try {
            JSONObject root = new JSONObject();
            JSONArray arr = new JSONArray();
            for (JSONObject p : history) arr.put(p);
            root.put("points", arr);
            writeFile(new File(ctx.getFilesDir(), HISTORY_FILE), root.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    // ---- bolgeler (checkpoint) ----------------------------------------------

    public void setZones(String json) {
        try {
            JSONArray arr = new JSONArray(json);
            zones.clear();
            inside.clear();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject z = arr.getJSONObject(i);
                zones.add(z);
                inside.add(false);
            }
            Prefs.get(ctx).edit().putString(PREF_ZONES, json).apply();
            sendZones();
            Log.i(TAG, "bolge sayisi: " + zones.size());
        } catch (Exception e) {
            Log.w(TAG, "bolgeler okunamadi: " + e.getMessage());
        }
    }

    private void loadZones() {
        String saved = Prefs.get(ctx).getString(PREF_ZONES, null);
        if (saved == null) return;
        try {
            JSONArray arr = new JSONArray(saved);
            for (int i = 0; i < arr.length(); i++) {
                zones.add(arr.getJSONObject(i));
                inside.add(false);
            }
        } catch (Exception e) {
            Log.w(TAG, "bolgeler yuklenemedi: " + e.getMessage());
        }
    }

    public void sendZones() {
        try {
            JSONObject o = new JSONObject();
            o.put("type", "zones");
            JSONArray arr = new JSONArray();
            for (JSONObject z : zones) arr.put(z);
            o.put("zones", arr);
            sink.send(o.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    private void evaluateZones(double lat, double lng) {
        for (int i = 0; i < zones.size(); i++) {
            JSONObject z = zones.get(i);
            String name = z.optString("name", "Bolge");
            double zLat = z.optDouble("lat", 0);
            double zLng = z.optDouble("lng", 0);
            double radius = z.optDouble("r", 150);

            float[] result = new float[1];
            android.location.Location.distanceBetween(lat, lng, zLat, zLng, result);
            boolean now = result[0] <= radius;
            boolean before = inside.get(i);

            if (now != before) {
                inside.set(i, now);
                String event = now ? "enter" : "exit";
                String text = ("enter".equals(event) ? name + " bolgesine girildi"
                        : name + " bolgesinden ayrilindi");
                try {
                    JSONObject o = new JSONObject();
                    o.put("type", "zone-event");
                    o.put("name", name);
                    o.put("event", event);
                    o.put("ts", System.currentTimeMillis());
                    sink.send(o.toString());
                } catch (Exception ignored) {
                    // yoksay
                }
                sink.alert("AnyPhone: " + text);
            }
        }
    }

    // ---- yatma saati --------------------------------------------------------

    public void setBedtime(String start, String end) {
        Prefs.get(ctx).edit().putString(PREF_BED_START, start).putString(PREF_BED_END, end).apply();
        sendBedtime();
    }

    public void sendBedtime() {
        try {
            JSONObject o = new JSONObject();
            o.put("type", "bedtime");
            o.put("start", Prefs.get(ctx).getString(PREF_BED_START, ""));
            o.put("end", Prefs.get(ctx).getString(PREF_BED_END, ""));
            sink.send(o.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    /** Yatma saatinde ekran acilirsa / cihaz uyanirsa uyarir (gunde bir kez). */
    public void checkBedtime(String reason) {
        String start = Prefs.get(ctx).getString(PREF_BED_START, "");
        String end = Prefs.get(ctx).getString(PREF_BED_END, "");
        if (start.isEmpty() || end.isEmpty()) return;
        if (!inWindow(start, end)) return;

        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (day.equals(lastBedAlertDay)) return;
        lastBedAlertDay = day;

        try {
            JSONObject o = new JSONObject();
            o.put("type", "bedtime-event");
            o.put("reason", reason);
            o.put("ts", System.currentTimeMillis());
            sink.send(o.toString());
        } catch (Exception ignored) {
            // yoksay
        }
        sink.alert("AnyPhone: Yatma saatinde telefon kullanildi (" + reason + ").");
    }

    private boolean inWindow(String start, String end) {
        try {
            int sm = minutes(start);
            int em = minutes(end);
            int now = nowMinutes();
            if (sm == em) return false;
            if (sm < em) return now >= sm && now < em;
            return now >= sm || now < em; // gece yarisini asan aralik
        } catch (Exception e) {
            return false;
        }
    }

    private static int minutes(String hhmm) {
        String[] p = hhmm.split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    private static int nowMinutes() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    // ---- pil ----------------------------------------------------------------

    public void sendBattery() {
        try {
            Intent sticky = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (sticky == null) return;
            int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            int pct = scale > 0 ? level * 100 / scale : -1;

            JSONObject o = new JSONObject();
            o.put("type", "battery");
            o.put("level", pct);
            o.put("charging", charging);
            sink.send(o.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    private void registerPower() {
        powerReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (action == null) return;

                if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                    int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    int pct = scale > 0 ? level * 100 / scale : -1;
                    lastBattery = pct;
                    boolean charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                            == BatteryManager.BATTERY_STATUS_CHARGING;
                    if (pct <= 10 && !charging && !batteryAlerted) {
                        batteryAlerted = true;
                        sink.alert("AnyPhone: Pil seviyesi %" + pct + " (şarjda değil).");
                    }
                    if (pct > 15) batteryAlerted = false;
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    checkBedtime("ekran açıldı");
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    checkBedtime("cihaz kilidi açıldı");
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(powerReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ctx.registerReceiver(powerReceiver, f);
            }
        } catch (Exception e) {
            Log.w(TAG, "receiver kaydedilemedi: " + e.getMessage());
        }
    }

    // ---- ekran suresi -------------------------------------------------------

    public static boolean hasUsageAccess(Context c) {
        try {
            AppOpsManager appOps = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode = Build.VERSION.SDK_INT >= 29
                    ? appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), c.getPackageName())
                    : appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Bugunun uygulama bazli kullanim suresini gonderir. */
    public void sendUsage() {
        try {
            if (!hasUsageAccess(ctx)) {
                JSONObject err = new JSONObject();
                err.put("type", "usage");
                err.put("error", "usage-permission");
                sink.send(err.toString());
                return;
            }
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return;

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long start = cal.getTimeInMillis();
            long now = System.currentTimeMillis();

            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now);
            PackageManager pm = ctx.getPackageManager();
            JSONArray apps = new JSONArray();

            if (stats != null) {
                Collections.sort(stats, new Comparator<UsageStats>() {
                    @Override
                    public int compare(UsageStats a, UsageStats b) {
                        return Long.compare(b.getTotalTimeInForeground(), a.getTotalTimeInForeground());
                    }
                });
                int added = 0;
                for (UsageStats s : stats) {
                    long ms = s.getTotalTimeInForeground();
                    if (ms < 60_000) continue;
                    String pkg = s.getPackageName();
                    String label;
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                        label = String.valueOf(pm.getApplicationLabel(ai));
                    } catch (Exception e) {
                        label = pkg;
                    }
                    JSONObject a = new JSONObject();
                    a.put("pkg", pkg);
                    a.put("label", label);
                    a.put("ms", ms);
                    apps.put(a);
                    if (++added >= 15) break;
                }
            }

            JSONObject o = new JSONObject();
            o.put("type", "usage");
            o.put("apps", apps);
            sink.send(o.toString());
        } catch (Exception e) {
            Log.w(TAG, "kullanim okunamadi: " + e.getMessage());
        }
    }

    // ---- dosya yardimcilari -------------------------------------------------

    private static String readFile(File f) throws Exception {
        byte[] data = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
        } finally {
            in.close();
        }
        return new String(data, "UTF-8");
    }

    private static void writeFile(File f, String body) throws Exception {
        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
        try {
            out.write(body.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }
}
