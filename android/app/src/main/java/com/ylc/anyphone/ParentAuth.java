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
    private static final int ITERATIONS = 100_000;
    private static final int KEY_LENGTH = 256;
    private static final int MIN_LENGTH = 4;

    public interface Callback {
        void onResult(boolean authenticated);
    }

    private ParentAuth() { }

    public static boolean isConfigured(Context c) {
        return Prefs.get(c).contains(PREF_HASH) && Prefs.get(c).contains(PREF_SALT);
    }

    /** Ayarlar ekranini acmadan once sifre sorar (ilk calistirmada sifre belirletir). */
    public static void authenticate(Activity activity, Callback callback) {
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
                        dialog.dismiss();
                        callback.onResult(true);
                    } else {
                        input.setError("Sifre hatali");
                    }
                }));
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
