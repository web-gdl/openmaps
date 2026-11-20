package com.webgdl.mapa;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Servicio en primer plano: mantiene vivos el GPS y los avisos mientras se navega con otra app a la vista. */
public final class NavService extends Service {
    private static final String CHANNEL = "navegacion";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Navegación", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NavEngine nav = App.self.nav;
        String to = nav.dest != null ? nav.dest.name : "";
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_navigation)
                .setContentTitle("Navegando" + (to.isEmpty() ? "" : " a " + to))
                .setContentText("Toca para volver al mapa")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(1, n);
        if (!nav.active) stopSelf();
        return START_NOT_STICKY;
    }
}
