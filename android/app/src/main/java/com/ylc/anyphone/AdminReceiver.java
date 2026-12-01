package com.ylc.anyphone;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Cihaz yoneticisi: uygulamanin dogrudan kaldirilmasini engeller.
 *
 * Android, bir cihaz yoneticisi etkinken uygulamanin normal yoldan
 * kaldirilmasina izin vermez; once yonetici devre disi birakilmalidir.
 * Devre disi birakma ekraninda asagidaki uyari gosterilir.
 */
public class AdminReceiver extends DeviceAdminReceiver {

    private static final String TAG = "AnyPhone/Admin";

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        Log.i(TAG, "yonetici devre disi birakilmak isteniyor");
        // Kaldirma girisimi sayilir: ebeveyne haber ver.
        Alerts.notifyParent(context,
                "AnyPhone: cihaz yoneticisi devre disi birakilmak isteniyor (kaldirma girisimi olabilir).");
        return "AnyPhone ebeveyn kontrolü için etkinleştirildi.\n\n"
                + "Devre dışı bırakırsan cihazın uzaktan izlenmesi durur ve uygulama "
                + "kaldırılabilir hale gelir. Bu işlemi yalnızca ebeveyn yapmalıdır.";
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        Log.w(TAG, "cihaz yoneticisi devre disi");
    }

    @Override
    public void onEnabled(Context context, Intent intent) {
        Log.i(TAG, "cihaz yoneticisi etkin");
    }
}
