package com.github.stenzek.duckstation;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.widget.Toast;

/**
 * نتیجهٔ نشست نصب {@link PackageInstaller} را دریافت می‌کند.
 * در حالت عادی (به‌روزرسانی خود برنامه) نصب بی‌صدا انجام می‌شود و این گیرنده
 * فقط برای ثبت لاگ و نمایش خطا در صورت شکست استفاده می‌شود.
 */
public final class ApkInstallReceiver extends BroadcastReceiver {
    public static final String ACTION_INSTALL_STATUS =
            "com.github.stenzek.duckstation.APK_INSTALL_STATUS";
    private static final String TAG = "PS1Launcher";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_INSTALL_STATUS.equals(intent.getAction()))
            return;

        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Log.i(TAG, "install status -> " + status + " message=" + message);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // اگر سیستم باز هم تأیید خواست (مثلاً محدودیت سازندهٔ دستگاه)،
            // همان پنجرهٔ استاندارد را باز می‌کنیم.
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirm);
                } catch (Exception e) {
                    Log.w(TAG, "install confirm activity failed -> " + e);
                }
            }
            return;
        }

        if (status == PackageInstaller.STATUS_SUCCESS) {
            Log.i(TAG, "install success");
            return;
        }

        Toast.makeText(context, "نصب خودکار بروزرسانی انجام نشد؛ دوباره تلاش کنید.",
                Toast.LENGTH_LONG).show();
    }
}
