package com.ylc.anyphone;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.util.Log;

/**
 * Konum takibi: GPS + ag saglayicisindan periyodik konum alir.
 * On plandaki servis calistigi surece (FGS location tipi) calisir.
 */
public final class LocationTracker {

    private static final String TAG = "AnyPhone/Location";
    private static final long INTERVAL_MS = 30_000;
    private static final float MIN_DISTANCE_M = 10f;

    public interface Sink {
        void onLocation(double lat, double lng, float accuracy, long timeMs);
    }

    private LocationManager manager;
    private LocationListener listener;

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean start(Context c, Sink sink) {
        if (!hasPermission(c)) {
            Log.w(TAG, "konum izni yok");
            return false;
        }
        try {
            manager = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (manager == null) return false;

            listener = new LocationListener() {
                @Override
                public void onLocationChanged(Location location) {
                    if (location != null) {
                        sink.onLocation(location.getLatitude(), location.getLongitude(),
                                location.getAccuracy(), location.getTime());
                    }
                }

                @Override
                public void onStatusChanged(String provider, int status, Bundle extras) { }

                @Override
                public void onProviderEnabled(String provider) { }

                @Override
                public void onProviderDisabled(String provider) { }
            };

            boolean requested = false;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try {
                    manager.requestLocationUpdates(provider, INTERVAL_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper());
                    requested = true;
                } catch (Exception e) {
                    Log.w(TAG, provider + " kullanilamadi: " + e.getMessage());
                }
            }

            // Son bilinen konumu hemen gonder
            try {
                Location last = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (last == null) last = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (last != null) {
                    sink.onLocation(last.getLatitude(), last.getLongitude(),
                            last.getAccuracy(), last.getTime());
                }
            } catch (Exception ignored) {
                // yoksay
            }

            Log.i(TAG, "konum takibi basladi (istek=" + requested + ")");
            return requested;
        } catch (Exception e) {
            Log.w(TAG, "konum takibi baslatilamadi: " + e.getMessage());
            return false;
        }
    }

    public void stop() {
        try {
            if (manager != null && listener != null) manager.removeUpdates(listener);
        } catch (Exception ignored) {
            // yoksay
        }
        manager = null;
        listener = null;
    }
}
