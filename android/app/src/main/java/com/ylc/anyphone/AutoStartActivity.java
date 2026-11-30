package com.ylc.anyphone;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

/**
 * Acilista otomatik baslatma icin gorunmez ara ekran.
 *
 * Kullaniciya arayuz gostermez (seffaf tema); sadece sistemin ekran izni diyalogunu
 * acar, onay gelince CaptureService'i baslatir. Boylece reboot sirasinda ayar
 * ekrani gorunmez, yalnizca kisa sureli sistem diyalogu kalir.
 */
public class AutoStartActivity extends Activity {

    private static final String TAG = "AnyPhone/AutoStart";
    private static final int REQ_CAPTURE = 2001;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "onCreate: running=" + CaptureService.isRunning()
                + " pinVar=" + !Prefs.pin(this).isEmpty());

        if (Prefs.pin(this).isEmpty() || CaptureService.isRunning()) {
            Log.i(TAG, "atlandi (pin yok ya da servis zaten calisiyor)");
            finish();
            return;
        }

        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            Log.w(TAG, "MediaProjectionManager yok");
            finish();
            return;
        }

        // Erisilebilirlik servisi diyalogu bu sure icinde otomatik onaylayabilir.
        CaptureService.armConsent(120_000);
        try {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
            Log.i(TAG, "ekran izni istendi");
        } catch (Exception e) {
            Log.e(TAG, "ekran izni istenemedi: " + e.getMessage(), e);
            CaptureService.disarmConsent();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Log.i(TAG, "onActivityResult: req=" + requestCode + " res=" + resultCode + " data=" + (data != null));
        CaptureService.disarmConsent();
        if (requestCode == REQ_CAPTURE && resultCode == RESULT_OK && data != null) {
            Intent svc = new Intent(this, CaptureService.class);
            svc.setAction(CaptureService.ACTION_START);
            svc.putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode);
            svc.putExtra(CaptureService.EXTRA_RESULT_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        }
        finish();
    }
}
