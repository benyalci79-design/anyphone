package com.ylc.anyphone;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;

/**
 * Zorunlu guncelleme ekrani: indirme cubugu gosterir, indirme bitince
 * kurulum ekranini acar. Guncelleme yapilmadan ayar ekranina girilemez.
 */
public class UpdateActivity extends Activity {

    private static final int BG = 0xFF0B0F14;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int MUTED = 0xFF8B9BAD;
    private static final int ACCENT = 0xFF2E7DF7;

    private ProgressBar bar;
    private TextView status;
    private TextView versions;
    private Button action;

    private String apkUrl;
    private String newName;
    private boolean busy;
    private File apk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        apkUrl = getIntent().getStringExtra("apkUrl");
        newName = getIntent().getStringExtra("newName");
        if (newName == null) newName = "";

        setContentView(buildUi());
        versions.setText("Yüklü sürüm: " + Updater.installedVersionName(this)
                + "   →   Yeni sürüm: " + (newName.isEmpty() ? "?" : newName));

        apk = ApkProvider.apkFile(this);
        if (apk.exists() && apk.length() > 1024 * 1024) {
            // Onceden indirilmis (arka planda indirme tamamlanmis)
            bar.setProgress(100);
            status.setText("Güncelleme indirildi. Kurmak için devam et.");
            readyToInstall();
        } else {
            startDownload();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (apk != null && apk.exists() && !busy && Updater.canInstall(this)) {
            // Izne sahipse ve dosya hazirsa kurulum ekranini ac
            maybeInstall();
        }
    }

    private void startDownload() {
        if (apkUrl == null || apkUrl.isEmpty()) {
            status.setText("Güncelleme adresi alınamadı.");
            return;
        }
        busy = true;
        bar.setProgress(0);
        status.setText("İndiriliyor…");
        action.setEnabled(false);

        Updater.download(this, apkUrl, new Updater.DownloadCallback() {
            @Override
            public void onProgress(final int percent) {
                runOnUiThread(() -> {
                    bar.setProgress(percent);
                    status.setText("İndiriliyor… %" + percent);
                });
            }

            @Override
            public void onDone(File file) {
                runOnUiThread(() -> {
                    busy = false;
                    apk = file;
                    bar.setProgress(100);
                    status.setText("İndirme tamamlandı.");
                    readyToInstall();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    busy = false;
                    status.setText("İndirilemedi: " + message);
                    action.setText("Tekrar dene");
                    action.setEnabled(true);
                    action.setOnClickListener(v -> startDownload());
                });
            }
        });
    }

    private void readyToInstall() {
        if (Updater.canInstall(this)) {
            action.setText("Kur");
            action.setEnabled(true);
            action.setOnClickListener(v -> Updater.install(this));
            maybeInstall();
        } else {
            action.setText("Kurulum izni ver");
            action.setEnabled(true);
            action.setOnClickListener(v -> Updater.openInstallPermission(this));
            status.setText("Devam etmek için AnyPhone'a kurulum izni ver.");
        }
    }

    private void maybeInstall() {
        if (apk != null && apk.exists() && Updater.canInstall(this)) {
            Updater.install(this);
        }
    }

    private ViewGroup buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(28), dp(60), dp(28), dp(28));

        TextView title = new TextView(this);
        title.setText("Güncelleme gerekli");
        title.setTextColor(TEXT);
        title.setTextSize(26);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("AnyPhone'un yeni sürümü yayınlandı. Devam etmek için güncelleme yapılmalı.");
        sub.setTextColor(MUTED);
        sub.setTextSize(14);
        sub.setPadding(0, dp(12), 0, dp(18));
        root.addView(sub);

        versions = new TextView(this);
        versions.setTextColor(TEXT);
        versions.setTextSize(14);
        versions.setPadding(0, 0, 0, dp(24));
        root.addView(versions);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        bp.setMargins(0, 0, 0, dp(16));
        root.addView(bar, bp);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(13);
        status.setPadding(0, 0, 0, dp(24));
        root.addView(status);

        action = new Button(this);
        action.setText("Güncelle");
        action.setAllCaps(false);
        action.setTextColor(Color.WHITE);
        action.setBackgroundColor(ACCENT);
        action.setTextSize(16);
        action.setEnabled(false);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(action, ap);

        TextView note = new TextView(this);
        note.setText("Güncelleme tamamlandığında uygulama yeni sürümle açılır.");
        note.setTextColor(0xFF6E7F91);
        note.setTextSize(12);
        note.setPadding(0, dp(18), 0, 0);
        root.addView(note);

        return root;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
