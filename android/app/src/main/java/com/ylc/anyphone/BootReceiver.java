package com.ylc.anyphone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * Acilista otomatik baslatma.
 *
 * Android 14 ekran iznini (MediaProjection) her oturumda kullaniciya sorar, bu yuzden
 * servis dogrudan baslatilamaz. Yapilabilen: "ekran ustunde goster" izni sayesinde
 * arka plandan SetupActivity'i acmak ve erisilebilirlik servisiyle onay penceresini
 * otomatik tiklamak.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (!Prefs.autoStartOnBoot(context)) return;
        if (Prefs.pin(context).isEmpty()) return;

        // "Ekran ustunde goster" izni arka plandan aktivite acmayi garanti eder.
        // Bu izin yoksa da deneriz: sistem tarafindan baglanmis bir erisilebilirlik
        // servisi olmasi da arka plan aktivite baslatma muafiyeti sayilir.
        try {
            Intent open = new Intent(context, AutoStartActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(open);
        } catch (Exception e) {
            Notifications.showResume(context);
        }
    }
}
