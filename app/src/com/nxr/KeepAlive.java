package com.nxr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

// Runs only during an interval run: keeps the phone's CPU and Wi-Fi awake so the run continues with the screen locked.
public class KeepAlive extends Service {
  PowerManager.WakeLock wl; WifiManager.WifiLock wf;
  @Override public IBinder onBind(Intent i) { return null; }
  @Override public int onStartCommand(Intent i, int f, int id) {
    try {
      NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      nm.createNotificationChannel(new NotificationChannel("run", "Interval run", NotificationManager.IMPORTANCE_LOW));
      PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
      Notification n = new Notification.Builder(this, "run").setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("NX Remote")
        .setContentText("Interval run in progress").setContentIntent(pi).setOngoing(true).build();
      if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, 16 /* connectedDevice */); else startForeground(1, n);
      Log.i("NXR", "keep-alive: foreground service started");
    } catch (Exception e) { Log.i("NXR", "keep-alive: foreground start failed: " + e); }
    try {
      if (wl == null) {
        wl = ((PowerManager) getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nxr:interval"); wl.acquire(6 * 60 * 60 * 1000L);
        wf = ((WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nxr"); wf.acquire();
      }
    } catch (Exception e) { Log.i("NXR", "keep-alive: locks failed: " + e); }
    return START_NOT_STICKY;
  }
  @Override public void onDestroy() {
    try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception e) {}
    try { if (wf != null && wf.isHeld()) wf.release(); } catch (Exception e) {}
    super.onDestroy();
  }
}
