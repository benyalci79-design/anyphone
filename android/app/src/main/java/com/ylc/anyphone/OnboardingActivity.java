package com.ylc.anyphone;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Kurulum sihirbazi: gerekli tum izinleri tek ekranda listeler.
 * Her satir ilgili sistem ekranini acar; donuste durum otomatik guncellenir.
 * (Android, ozel izinlerin uygulama tarafindan tek dokunusla verilmesine izin vermez.)
 */
public class OnboardingActivity extends Activity {

    private static final int REQ_LOCATION = 2101;

    /** MIUI'de durumu okunamayan, kullanicinin onayladigi adimlar. */
    private static final String PREF_MANUAL_AUTOSTART = "manualAutostart";
    private static final String PREF_MANUAL_BATTERY = "manualBattery";

    private static final int BG = 0xFF0B0F14;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int MUTED = 0xFF8B9BAD;
    private static final int OK = 0xFF2EA043;
    private static final int MISSING = 0xFFD29922;
    private static final int ACCENT = 0xFF2E7DF7;

    private LinearLayout root;
    private LinearLayout stepsBox;
    private TextView progress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    // ---- arayuz -------------------------------------------------------------

    private ViewGroup buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));

        TextView title = new TextView(this);
        title.setText("Kurulum adımları");
        title.setTextColor(TEXT);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Her adıma dokun, açılan sistem ekranında izni ver. "
                + "Geri döndüğünde durum otomatik güncellenir.");
        sub.setTextColor(MUTED);
        sub.setTextSize(13);
        sub.setPadding(0, dp(8), 0, dp(14));
        root.addView(sub);

        progress = new TextView(this);
        progress.setTextColor(ACCENT);
        progress.setTextSize(15);
        progress.setPadding(0, 0, 0, dp(12));
        root.addView(progress);

        stepsBox = new LinearLayout(this);
        stepsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(stepsBox);

        Button done = new Button(this);
        done.setText("Bitir");
        done.setAllCaps(false);
        done.setTextColor(Color.WHITE);
        done.setBackgroundColor(ACCENT);
        done.setOnClickListener(v -> {
            Prefs.get(this).edit().putBoolean("onboardingDone", true).apply();
            startActivity(new Intent(this, SetupActivity.class));
            finish();
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(18), 0, 0);
        root.addView(done, p);

        TextView note = new TextView(this);
        note.setText("Not: Android, bu izinlerin uygulama içinden tek dokunuşla verilmesine izin vermez; "
                + "her biri kendi güvenlik ekranında onaylanır.");
        note.setTextColor(0xFF6E7F91);
        note.setTextSize(11);
        note.setPadding(0, dp(14), 0, 0);
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(root);
        return scroll;
    }

    private void refresh() {
        boolean[] states = new boolean[]{
                hasLocation(),
                isAccessibilityEnabled(),
                hasOverlay(),
                hasBatteryExemption(),
                Monitor.hasUsageAccess(this),
                isAdminActive(),
                canInstallApps()
        };
        String[] names = new String[]{
                "Konum izni",
                "Erişilebilirlik (uzaktan dokunma)",
                "Ekran üstünde göster",
                "Pil optimizasyonu muafiyeti",
                "Kullanım erişimi (ekran süresi)",
                "Cihaz yöneticisi (kaldırma kilidi)",
                "Bilinmeyen kaynaklardan yükleme (güncelleme)"
        };
        Runnable[] actions = new Runnable[]{
                this::askLocation,
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
                this::openOverlay,
                this::askBattery,
                () -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
                this::askAdmin,
                this::openInstallSources
        };

        stepsBox.removeAllViews();
        int done = 0;
        for (int i = 0; i < names.length; i++) {
            if (states[i]) done++;
            stepsBox.addView(row(names[i], states[i], actions[i]));
        }

        // MIUI'ye ozel iki adim: durum okunamaz, kullanici onaylar
        boolean auto = Prefs.get(this).getBoolean(PREF_MANUAL_AUTOSTART, false);
        boolean bat = Prefs.get(this).getBoolean(PREF_MANUAL_BATTERY, false);
        if (auto) done++;
        if (bat) done++;
        stepsBox.addView(manualRow(
                "Arka planda başlatma izni (üreticiye özel)", PREF_MANUAL_AUTOSTART,
                this::openAutostartSettings));
        stepsBox.addView(manualRow(
                "Pil tasarrufu kısıtlamasını kaldır", PREF_MANUAL_BATTERY,
                this::openBatterySettings));

        TextView brandHint = new TextView(this);
        brandHint.setText("Markaya göre:\n"
                + "• Xiaomi/HyperOS: Güvenlik → Otomatik başlatma → AnyPhone açık\n"
                + "• Samsung: Cihaz bakımı → Pil → Arka plan kullanım sınırları → AnyPhone = Kısıtlanmamış\n"
                + "• Samsung: Cihaz bakımı → Otomatik optimizasyon → 'Otomatik yeniden başlat' kapalı\n"
                + "• Diğer: Ayarlar → Uygulamalar → AnyPhone → Pil → Kısıtlanmamış");
        brandHint.setTextColor(0xFF6E7F91);
        brandHint.setTextSize(11);
        brandHint.setPadding(0, dp(10), 0, 0);
        stepsBox.addView(brandHint);

        progress.setText(done + " / " + (names.length + 2) + " tamam");
    }

    private android.view.View row(String name, boolean ok, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView icon = new TextView(this);
        icon.setText(ok ? "✅" : "⬜");
        icon.setTextSize(18);
        icon.setPadding(0, 0, dp(10), 0);
        row.addView(icon);

        TextView label = new TextView(this);
        label.setText(name);
        label.setTextColor(ok ? MUTED : TEXT);
        label.setTextSize(14);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(label);

        Button b = new Button(this);
        b.setText(ok ? "Aç" : "İzin ver");
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(TEXT);
        b.setBackgroundColor(ok ? 0xFF1A2430 : MISSING);
        b.setOnClickListener(v -> action.run());
        row.addView(b);

        return row;
    }

    /** MIUI'de durumu okunamayan adimlar: onay kutusu + ilgili ekrani acan dugme. */
    private android.view.View manualRow(String name, String prefKey, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        CheckBox cb = new CheckBox(this);
        cb.setChecked(Prefs.get(this).getBoolean(prefKey, false));
        cb.setOnCheckedChangeListener((b, checked) -> {
            Prefs.get(this).edit().putBoolean(prefKey, checked).apply();
            refresh();
        });
        row.addView(cb);

        TextView label = new TextView(this);
        label.setText(name);
        label.setTextColor(TEXT);
        label.setTextSize(14);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(label);

        Button b = new Button(this);
        b.setText("Aç");
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(TEXT);
        b.setBackgroundColor(0xFF1A2430);
        b.setOnClickListener(v -> action.run());
        row.addView(b);

        return row;
    }

    /** MIUI otomatik baslatma ekrani. */
    private void openMiuiAutostart() {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            openAppDetails();
        }
    }

    private static boolean isMiui() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase();
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco");
    }

    /** Verilen bilesen acilabiliyorsa acar. */
    private boolean tryOpen(String pkg, String cls) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, cls));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Marka bazli "arka planda baslatma" ekranlari.
     * Bulunamazsa uygulama bilgisi ekranina duser.
     */
    private void openAutostartSettings() {
        String[][] targets = new String[][]{
                {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"},
                {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"},
                {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                {"com.samsung.android.lool", "com.samsung.android.lool.activity.BatteryActivity"},
                {"com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"}
        };
        for (String[] t : targets) {
            if (tryOpen(t[0], t[1])) return;
        }
        openAppDetails();
    }

    /** Markaya gore pil kisitlamasi ayari. */
    private void openBatterySettings() {
        if (isMiui()) {
            openAppDetails();
            return;
        }
        if (tryOpen("com.samsung.android.lool", "com.samsung.android.lool.activity.BatteryActivity")) {
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception e) {
            openAppDetails();
        }
    }

    /** Uygulama bilgisi ekrani (pil tasarrufu ayari buradan yapilir). */
    private void openAppBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            askBattery();
        }
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
            // yoksay
        }
    }

    // ---- durum kontrolleri --------------------------------------------------

    private boolean hasLocation() {
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        ComponentName cn = new ComponentName(this, ControlService.class);
        if (enabled == null) return false;
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(cn.flattenToString())
                    || part.equalsIgnoreCase(cn.flattenToShortString())) return true;
        }
        return false;
    }

    private boolean hasOverlay() {
        return Settings.canDrawOverlays(this);
    }

    private boolean hasBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean isAdminActive() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isAdminActive(new ComponentName(this, AdminReceiver.class));
    }

    private boolean canInstallApps() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    // ---- izin ekranlari -----------------------------------------------------

    private void askLocation() {
        requestPermissions(new String[]{
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    private void openOverlay() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) { }
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) { }
        }
    }

    private void askAdmin() {
        try {
            ComponentName cn = new ComponentName(this, AdminReceiver.class);
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, cn);
            i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Çocuğun cihazında uygulamanın izinsiz kaldırılmasını zorlaştırır.");
            startActivity(i);
        } catch (Exception ignored) { }
    }

    private void openInstallSources() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) { }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refresh();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
