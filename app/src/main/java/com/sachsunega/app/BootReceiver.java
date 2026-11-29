package com.sachsunega.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && AppConfig.ENABLE_NOTIFICATIONS) {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();
            int interval = Math.max(15, AppConfig.POLL_INTERVAL_MINUTES);
            PeriodicWorkRequest periodic = new PeriodicWorkRequest.Builder(
                    NotificationWorker.class, interval, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build();
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    "web2apk_push_poll",
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic
            );
        }
    }
}
