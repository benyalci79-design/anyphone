package com.ylc.anyphone;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;

/** Yerel agda host'u tanitir (izleyici uygulama otomatik bulsun diye). */
public final class NsdAdvertiser {

    private static final String TAG = "AnyPhone/Nsd";
    private static final String TYPE = "_anyphone._tcp";

    private NsdManager nsd;
    private NsdManager.RegistrationListener listener;
    private String serviceName;

    public void register(Context c, int port) {
        try {
            nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) return;
            NsdServiceInfo info = new NsdServiceInfo();
            serviceName = "AnyPhone " + android.os.Build.MODEL;
            info.setServiceName(serviceName);
            info.setServiceType(TYPE);
            info.setPort(port);
            listener = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo i) {
                    serviceName = i.getServiceName();
                    Log.i(TAG, "tanitildi: " + serviceName);
                }
                @Override public void onRegistrationFailed(NsdServiceInfo i, int err) {
                    Log.w(TAG, "tanitim basarisiz: " + err);
                }
                @Override public void onServiceUnregistered(NsdServiceInfo i) { }
                @Override public void onUnregistrationFailed(NsdServiceInfo i, int err) { }
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (Exception e) {
            Log.w(TAG, "nsd baslatilamadi: " + e.getMessage());
        }
    }

    public void unregister() {
        try {
            if (nsd != null && listener != null) nsd.unregisterService(listener);
        } catch (Exception ignored) {
            // yoksay
        }
        listener = null;
    }
}
