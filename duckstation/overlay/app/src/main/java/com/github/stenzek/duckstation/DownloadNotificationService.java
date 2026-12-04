package com.github.stenzek.duckstation;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Shows live download progress in the notification shade. The foreground
 * notification keeps the user informed even after leaving the launcher, and
 * keeps the download thread alive while the process is running.
 */
public class DownloadNotificationService extends Service {
    public static final String CHANNEL_ID = "ps1_data_download";
    private static final int NOTIFICATION_ID = 9001;
    private static final String ACTION_START = "ps1.download.start";
    private static final String ACTION_UPDATE = "ps1.download.update";
    private static final String ACTION_STOP = "ps1.download.stop";

    private static final String EXTRA_PERCENT = "percent";
    private static final String EXTRA_DOWNLOADED = "downloaded";
    private static final String EXTRA_TOTAL = "total";
    private static final String EXTRA_PAUSED = "paused";
    private static final String EXTRA_SPEED = "speed";

    static volatile boolean active;
    static volatile boolean paused;
    static volatile int lastPercent;
    static volatile long lastDownloaded;
    static volatile long lastTotal = -1L;
    static volatile double lastSpeed;
    static volatile DownloadTask activeDownloader;

    /** Starts (or re-arms) the foreground notification for a new download phase. */
    public static void started(Context context, DownloadTask downloader) {
        active = true;
        paused = false;
        lastPercent = 0;
        lastDownloaded = 0L;
        lastTotal = -1L;
        lastSpeed = 0.0;
        activeDownloader = downloader;
        dispatch(context, ACTION_START);
    }

    public static void update(Context context, int percent, long downloaded, long total) {
        update(context, percent, downloaded, total, 0.0);
    }

    public static void update(Context context, int percent, long downloaded, long total, double speed) {
        if (!active)
            return;
        lastPercent = percent;
        lastDownloaded = downloaded;
        lastTotal = total;
        lastSpeed = speed;
        dispatch(context, ACTION_UPDATE);
    }

    public static void paused(Context context, boolean value) {
        if (!active)
            return;
        paused = value;
        if (value)
            lastSpeed = 0.0;
        dispatch(context, ACTION_UPDATE);
    }

    /** Clears the notification. The partial file is kept for a later resume. */
    public static void finished(Context context) {
        active = false;
        paused = false;
        activeDownloader = null;
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, DownloadNotificationService.class);
        intent.setAction(ACTION_STOP);
        app.startService(intent);
    }

    private static void dispatch(Context context, String action) {
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, DownloadNotificationService.class);
        intent.setAction(action);
        if (ACTION_UPDATE.equals(action)) {
            intent.putExtra(EXTRA_PERCENT, lastPercent);
            intent.putExtra(EXTRA_DOWNLOADED, lastDownloaded);
            intent.putExtra(EXTRA_TOTAL, lastTotal);
            intent.putExtra(EXTRA_PAUSED, paused);
            intent.putExtra(EXTRA_SPEED, lastSpeed);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            app.startForegroundService(intent);
        else
            app.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action) || ACTION_UPDATE.equals(action)) {
            active = true;
            if (ACTION_START.equals(action)) {
                paused = false;
                lastPercent = 0;
                lastDownloaded = 0L;
                lastTotal = -1L;
                lastSpeed = 0.0;
            } else if (intent != null) {
                lastPercent = intent.getIntExtra(EXTRA_PERCENT, lastPercent);
                lastDownloaded = intent.getLongExtra(EXTRA_DOWNLOADED, lastDownloaded);
                lastTotal = intent.getLongExtra(EXTRA_TOTAL, lastTotal);
                paused = intent.getBooleanExtra(EXTRA_PAUSED, paused);
                lastSpeed = intent.getDoubleExtra(EXTRA_SPEED, lastSpeed);
            }
        } else if (!active) {
            // Restarted by the system after a kill, with no download to report.
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else
            startForeground(NOTIFICATION_ID, notification);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null)
            manager.notify(NOTIFICATION_ID, notification);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        // If the service is killed while a download is live, persist the offset.
        DownloadTask downloader = activeDownloader;
        if (downloader != null && downloader.isRunning())
            downloader.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null)
            return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.ps1_download), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.ps1_status_downloading_obb));
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        int percent = Math.max(0, Math.min(100, lastPercent));
        String label = getString(paused ? R.string.ps1_download_paused : R.string.ps1_download);
        String text = label + " " + toFa(percent) + "٪";
        String speed = (!paused && lastTotal > 0L) ? formatSpeed(lastSpeed) : "";
        if (!speed.isEmpty())
            text = text + "  •  " + speed;

        Intent open = new Intent(this, GameLauncherActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, flags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            builder = new Notification.Builder(this, CHANNEL_ID);
        else
            builder = new Notification.Builder(this);

        return builder
                .setSmallIcon(R.drawable.ic_menu)
                .setContentTitle(getString(R.string.ps1_download))
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setProgress(100, percent, lastTotal <= 0L)
                .build();
    }

    private static String formatSpeed(double bytesPerSecond) {
        long bps = Math.round(bytesPerSecond);
        if (bps < 1024L)
            return "";
        if (bps >= 1024L * 1024L)
            return toFa((int) Math.round(bps / (1024.0 * 1024.0))) + " مگابایت بر ثانیه";
        return toFa((int) Math.round(bps / 1024.0)) + " کیلوبایت بر ثانیه";
    }

    private static String toFa(int value) {
        char[] chars = String.valueOf(value).toCharArray();
        for (int i = 0; i < chars.length; i++) {
            switch (chars[i]) {
                case '0': chars[i] = '۰'; break;
                case '1': chars[i] = '۱'; break;
                case '2': chars[i] = '۲'; break;
                case '3': chars[i] = '۳'; break;
                case '4': chars[i] = '۴'; break;
                case '5': chars[i] = '۵'; break;
                case '6': chars[i] = '۶'; break;
                case '7': chars[i] = '۷'; break;
                case '8': chars[i] = '۸'; break;
                case '9': chars[i] = '۹'; break;
                default: break;
            }
        }
        return new String(chars);
    }
}
