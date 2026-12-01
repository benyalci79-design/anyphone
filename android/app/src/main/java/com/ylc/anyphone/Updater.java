package com.ylc.anyphone;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Uygulama ici guncelleme: surum kontrolu, APK indirme ve kurulum ekranini acma.
 *
 * Surum bilgisi depodaki version.json dosyasindan okunur (repo public).
 */
public final class Updater {

    private static final String TAG = "AnyPhone/Updater";

    public static final String VERSION_URL =
            "https://raw.githubusercontent.com/benyalci79-design/anyphone/main/version.json";

    public interface CheckCallback {
        /** Guncelleme varsa dolu, yoksa null. */
        void onResult(Remote remote);
    }

    public interface DownloadCallback {
        void onProgress(int percent);

        void onDone(File apk);

        void onError(String message);
    }

    public static final class Remote {
        public int code;
        public String name;
        public String apkUrl;
        public String notes;
    }

    private Updater() { }

    public static int installedVersionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
            return pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String installedVersionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Surum dosyasini indirir ve karsilastirir. Ag hatasinda null doner. */
    public static void check(final CheckCallback cb) {
        new Thread(() -> {
            Remote r = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(VERSION_URL).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", "AnyPhone");
                if (conn.getResponseCode() == 200) {
                    String body = readAll(conn.getInputStream());
                    JSONObject o = new JSONObject(body);
                    Remote x = new Remote();
                    x.code = o.optInt("versionCode", 0);
                    x.name = o.optString("versionName", "");
                    x.apkUrl = o.optString("apkUrl", "");
                    x.notes = o.optString("notes", "");
                    if (x.code > 0 && x.apkUrl != null && !x.apkUrl.isEmpty()) r = x;
                }
                conn.disconnect();
            } catch (Exception e) {
                Log.w(TAG, "surum kontrolu basarisiz: " + e.getMessage());
            }
            final Remote result = r;
            cb.onResult(result);
        }, "anyphone-update-check").start();
    }

    /** APK'yi cache dizinine indirir; yuzde bildirir. */
    public static void download(final Context context, final String apkUrl, final DownloadCallback cb) {
        new Thread(() -> {
            File out = ApkProvider.apkFile(context);
            InputStream in = null;
            FileOutputStream fos = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(apkUrl).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "AnyPhone");
                int status = conn.getResponseCode();
                if (status != 200) {
                    cb.onError("indirme hatasi: HTTP " + status);
                    return;
                }
                long total = conn.getContentLengthLong();
                in = conn.getInputStream();
                fos = new FileOutputStream(out);
                byte[] buf = new byte[32 * 1024];
                long done = 0;
                int lastPercent = -1;
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    done += n;
                    if (total > 0) {
                        int p = (int) (done * 100 / total);
                        if (p != lastPercent) {
                            lastPercent = p;
                            cb.onProgress(p);
                        }
                    }
                }
                fos.flush();
                conn.disconnect();
                cb.onProgress(100);
                cb.onDone(out);
            } catch (Exception e) {
                Log.w(TAG, "indirme hatasi: " + e.getMessage());
                cb.onError(String.valueOf(e.getMessage()));
            } finally {
                try { if (in != null) in.close(); } catch (Exception ignored) { }
                try { if (fos != null) fos.close(); } catch (Exception ignored) { }
            }
        }, "anyphone-update-download").start();
    }

    /** Bilinmeyen kaynaklardan kurulum izni verilmis mi? */
    public static boolean canInstall(Context c) {
        if (Build.VERSION.SDK_INT < 26) return true;
        return c.getPackageManager().canRequestPackageInstalls();
    }

    /** "Bilinmeyen kaynaklar" izin ekranini acar. */
    public static void openInstallPermission(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            Log.w(TAG, "izin ekrani acilamadi: " + e.getMessage());
        }
    }

    /** Indirilen APK'nin kurulum ekranini acar. */
    public static void install(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(ApkProvider.uri(), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            Log.w(TAG, "kurulum ekrani acilamadi: " + e.getMessage());
        }
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }
}
