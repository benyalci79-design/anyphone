package com.ylc.anyphone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.util.Base64;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Ebeveyn sifresi: uygulamanin ayar ekranina girmek icin gereken sifre.
 *
 * Sifre duz metin olarak saklanmaz; rastgele tuz + PBKDF2-HMAC-SHA256 ile
 * turetilen ozet saklanir. Sifre unutulursa tek cozum uygulamayi kaldirip
 * yeniden kurmaktir (veriler silinir).
 */
public final class ParentAuth {

    private static final String PREF_HASH = "parentHash";
    private static final String PREF_SALT = "parentSalt";
    private static final String PREF_FAILS = "authFailCount";
    private static final String PREF_LOCK = "authLockUntil";
    private static final int ITERATIONS = 100_000;
    private static final int KEY_LENGTH = 256;
    private static final int MIN_LENGTH = 4;
    private static final int LOCK_AFTER_FAILS = 3;
    private static final long LOCK_MS = 30_000;
    private static final int ALERT_AFTER_FAILS = 5;

    public interface Callback {
        void onResult(boolean authenticated);
    }

    private ParentAuth() { }

    public static boolean isConfigured(Context c) {
        return Prefs.get(c).contains(PREF_HASH) && Prefs.get(c).contains(PREF_SALT);
    }

    /** Ayarlar ekranini acmadan once sifre sorar (ilk calistirmada sifre belirletir). */
    public static void authenticate(Activity activity, Callback callback) {
        if (lockRemainingMs(activity) > 0) {
            showLockDialog(activity, callback);
            return;
        }
        if (!isConfigured(activity)) {
            askNewPassword(activity, true, callback);
        } else {
            askPassword(activity, callback);
        }
    }

    /** Sifre degistirme: once mevcut sifre dogrulanir, sonra yenisi sorulur. */
    public static void changePassword(Activity activity, Callback callback) {
        askExistingPassword(activity, "Mevcut sifre", ok -> {
            if (!ok) {
                callback.onResult(false);
                return;
            }
            askNewPassword(activity, false, callback);
        });
    }

    // ---- dahili -------------------------------------------------------------

    private static void askPassword(Activity activity, Callback callback) {
        askExistingPassword(activity, "Ebeveyn sifresi", callback);
    }

    private static void askExistingPassword(Activity activity, String title, Callback callback) {
        if (lockRemainingMs(activity) > 0) {
            showLockDialog(activity, callback);
            return;
        }

        EditText input = passwordField(activity, "Sifre");
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage("Bu cihaz bir ebeveyn tarafindan yonetiliyor.")
                .setView(wrap(activity, input))
                .setCancelable(false)
                .setPositiveButton("Gir", null)
                .setNegativeButton("Iptal", (d, w) -> callback.onResult(false))
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String pw = input.getText().toString();
                    if (verify(activity, pw)) {
                        resetFailures(activity);
                        dialog.dismiss();
                        callback.onResult(true);
                        return;
                    }
                    registerFailure(activity);
                    if (lockRemainingMs(activity) > 0) {
                        dialog.dismiss();
                        showLockDialog(activity, callback);
                    } else {
                        int fails = Prefs.get(activity).getInt(PREF_FAILS, 0);
                        input.setError("Sifre hatali (" + fails + ". deneme)");
                    }
                }));
        dialog.show();
    }

    // ---- yanlis deneme sayaci -------------------------------------------------

    public static long lockRemainingMs(Context c) {
        long until = Prefs.get(c).getLong(PREF_LOCK, 0);
        return Math.max(0, until - System.currentTimeMillis());
    }

    private static void registerFailure(Context c) {
        int fails = Prefs.get(c).getInt(PREF_FAILS, 0) + 1;
        android.content.SharedPreferences.Editor e = Prefs.get(c).edit().putInt(PREF_FAILS, fails);
        if (fails % LOCK_AFTER_FAILS == 0) {
            e.putLong(PREF_LOCK, System.currentTimeMillis() + LOCK_MS);
        }
        e.apply();

        if (fails == ALERT_AFTER_FAILS) {
            Alerts.notifyParent(c, "AnyPhone: ebeveyn sifresi " + fails
                    + " kez yanlis girildi. Cihazi kontrol et.");
        }
    }

    private static void resetFailures(Context c) {
        Prefs.get(c).edit().putInt(PREF_FAILS, 0).putLong(PREF_LOCK, 0).apply();
    }

    /** Kilitliyken geri sayim gosterir; sure bitince tekrar sifre sorar. */
    private static void showLockDialog(Activity activity, Callback callback) {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Cok fazla yanlis deneme")
                .setMessage("Bekleyin…")
                .setCancelable(false)
                .setPositiveButton("Tamam", null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    long remain = lockRemainingMs(activity);
                    if (remain <= 0) {
                        dialog.dismiss();
                        askPassword(activity, callback);
                        return;
                    }
                    dialog.setMessage("Cok fazla yanlis deneme. "
                            + ((remain + 999) / 1000) + " saniye sonra tekrar deneyin.");
                    h.postDelayed(this, 500);
                }
            };
            h.post(tick);
        });
        dialog.show();
    }

    private static void askNewPassword(Activity activity, boolean firstRun, Callback callback) {
        EditText input = passwordField(activity, "Yeni sifre (en az " + MIN_LENGTH + " karakter)");
        EditText repeat = passwordField(activity, "Yeni sifre (tekrar)");

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(firstRun ? "Ebeveyn sifresi belirle" : "Yeni ebeveyn sifresi")
                .setMessage("Uygulamanin ayarlarina girmek icin bu sifre istenecek. Sifreyi unutursan "
                        + "uygulamayi kaldirip yeniden kurman gerekir.")
                .setView(wrap(activity, input, repeat))
                .setCancelable(false)
                .setPositiveButton("Kaydet", null)
                .setNegativeButton("Iptal", (d, w) -> callback.onResult(false))
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String pw = input.getText().toString();
                    String pw2 = repeat.getText().toString();
                    if (pw.length() < MIN_LENGTH) {
                        input.setError("En az " + MIN_LENGTH + " karakter");
                        return;
                    }
                    if (!pw.equals(pw2)) {
                        repeat.setError("Sifreler ayni degil");
                        return;
                    }
                    save(activity, pw);
                    dialog.dismiss();
                    callback.onResult(true);
                }));
        dialog.show();
    }

    private static android.widget.LinearLayout wrap(Activity a, EditText... fields) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        for (EditText f : fields) box.addView(f);
        return box;
    }

    private static EditText passwordField(Activity a, String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setSingleLine(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, 8, 0, 8);
        e.setLayoutParams(p);
        return e;
    }

    // ---- kriptografi --------------------------------------------------------

    private static void save(Context c, String password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = derive(password, salt);
        Prefs.get(c).edit()
                .putString(PREF_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString(PREF_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                .apply();
    }

    private static boolean verify(Context c, String password) {
        String saltB64 = Prefs.get(c).getString(PREF_SALT, null);
        String hashB64 = Prefs.get(c).getString(PREF_HASH, null);
        if (saltB64 == null || hashB64 == null || password == null) return false;
        try {
            byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
            byte[] expected = Base64.decode(hashB64, Base64.NO_WRAP);
            byte[] actual = derive(password, salt);
            return java.security.MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_LENGTH);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (Exception e) {
            return new byte[0];
        }
    }
}
