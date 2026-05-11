package com.liet.notification;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import androidx.core.content.ContextCompat;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            return;
        }

        Intent serviceIntent = new Intent(context, WsForegroundService.class);
        serviceIntent.setAction(WsForegroundService.ACTION_CONNECT);
        serviceIntent.putExtra(WsForegroundService.EXTRA_URL, WsForegroundService.getLastUrl(context));
        ContextCompat.startForegroundService(context, serviceIntent);
    }
}
