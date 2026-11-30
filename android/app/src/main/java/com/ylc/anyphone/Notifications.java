package com.ylc.anyphone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Bildirim kanali ve bildirim uretimi. */
public final class Notifications {

    // Android'de kanal onemi olusturulduktan sonra uygulama tarafindan degistirilemez,
    // bu yuzden "gizli" kanal ayri bir kimlikle acilir (eski kanal silinir).
    public static final String CHANNEL = "anyphone_silent";
    private static final String LEGACY_CHANNEL = "anyphone";
    public static final int ID_SERVICE = 1001;
    public static final int ID_RESUME = 1002;

    private Notifications() { }

    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        // IMPORTANCE_MIN: ses yok, durum cubugunda simge yok, panelde en altta sessiz bolumde.
        NotificationChannel ch = new NotificationChannel(
                CHANNEL, "AnyPhone (sessiz)", NotificationManager.IMPORTANCE_MIN);
        ch.setDescription("Ekran paylasimi servisi — sessiz calisir");
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(ch);
        try {
            nm.deleteNotificationChannel(LEGACY_CHANNEL);
        } catch (Exception ignored) {
            // yoksa sorun degil
        }
    }

    public static Notification buildService(Context c, String room, boolean viewerOnline) {
        Intent open = new Intent(c, SetupActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(c, CaptureService.class).setAction(CaptureService.ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                c, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String text = viewerOnline
                ? "Bagli bir izleyici var — " + room
                : "Bekleniyor — oda: " + room;

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_anyphone)
                .setContentTitle("AnyPhone ekran paylasimi")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setDefaults(0)          // ses/titresim/isik yok
                .setSound(null)
                .setVibrate(null)
                .setShowWhen(false)
                .setLocalOnly(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setPriority(Notification.PRIORITY_MIN)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        R.drawable.ic_stat_anyphone, "Durdur", stopPi).build());
        return b.build();
    }

    /** Yeniden baslatmadan sonra MediaProjection izni icin kullaniciyi uyarir. */
    public static void showResume(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannel(c);

        Intent open = new Intent(c, SetupActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                c, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_anyphone)
                .setContentTitle("AnyPhone hazir degil")
                .setContentText("Ekran paylasimi icin dokunup izni yenile.")
                .setAutoCancel(true)
                .setContentIntent(pi);
        nm.notify(ID_RESUME, b.build());
    }
}
