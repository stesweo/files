package app.qinfiles;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import app.qinfiles.prism.Bridge;
import app.qinfiles.prism.FtpServer;
import app.qinfiles.prism.WebSharingServer;

/** Keeps the FTP server and web share running, with a notification that stops them. */
public class ServerService extends Service {
    private static final String STOP = "stop";

    static boolean serving() {
        return FtpServer.INSTANCE.isRunning() || WebSharingServer.INSTANCE.isLocalActive()
                || WebSharingServer.INSTANCE.isInternetActive();
    }

    /** Starts or ends the service to match what is running. */
    static void update(Context c) {
        Intent i = new Intent(c, ServerService.class);
        if (serving()) c.startForegroundService(i);
        else c.stopService(i);
    }

    static void stopServers() {
        Bridge.ftpStop(() -> {});
        WebSharingServer.INSTANCE.stopInternetTunnel();
        Bridge.webStop(() -> {});
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("servers", "Sharing", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, NetActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ServerService.class)
                .setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "servers")
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle("Files is sharing")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .build();
        startForeground(1, n);
        if (intent != null && STOP.equals(intent.getAction())) {
            stopServers();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
