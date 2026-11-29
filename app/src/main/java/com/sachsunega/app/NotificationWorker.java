package com.sachsunega.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class NotificationWorker extends Worker {
    private static final String CHANNEL_ID = "sachsunega_push_channel";

    public NotificationWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        if (!AppConfig.ENABLE_NOTIFICATIONS) return Result.success();
        try {
            Context ctx = getApplicationContext();
            SharedPreferences prefs = ctx.getSharedPreferences("sachsunega_prefs", Context.MODE_PRIVATE);
            long lastSeq = prefs.getLong("last_notification_seq", 0L);
            String deviceId = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (deviceId == null) deviceId = "apk_unknown";

            String endpoint = AppConfig.API_BASE_URL + "/pull-apk?deviceId=" + Uri.encode(deviceId) + "&since=" + lastSeq;
            HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            if (conn.getResponseCode() == 200) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();

                JSONObject json = new JSONObject(sb.toString());
                JSONArray items = json.optJSONArray("notifications");
                long maxSeq = lastSeq;
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.getJSONObject(i);
                        long seq = item.optLong("seq", 0L);
                        String nid = item.optString("id", "");
                        String title = item.optString("title", AppConfig.APP_NAME);
                        String body = item.optString("body", "");
                        String imageUrl = item.optString("imageUrl", "");
                        String targetUrl = item.optString("targetUrl", AppConfig.WEBSITE_URL);
                        if (seq > lastSeq) {
                            Bitmap banner = fetchBitmap(imageUrl);
                            boolean shown = showNotification((int) (seq % Integer.MAX_VALUE), nid, title, body, banner, targetUrl);
                            if (shown && nid != null && !nid.isEmpty()) {
                                confirmDelivered(nid, deviceId);
                            }
                            if (seq > maxSeq) maxSeq = seq;
                        }
                    }
                    if (maxSeq > lastSeq) {
                        prefs.edit().putLong("last_notification_seq", maxSeq).apply();
                    }
                }
            }
            conn.disconnect();
            return Result.success();
        } catch (Exception e) {
            return Result.retry();
        }
    }

    private void confirmDelivered(String nid, String deviceId) {
        try {
            String ep = AppConfig.API_BASE_URL + "/track-delivery?nid=" + Uri.encode(nid) + "&channel=apk&subId=" + Uri.encode(deviceId);
            HttpURLConnection c = (HttpURLConnection) new URL(ep).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.getResponseCode();
            c.disconnect();
        } catch (Exception ignored) {
        }
    }

    private Bitmap fetchBitmap(String imageUrl) {
        if (imageUrl == null || imageUrl.trim().isEmpty()) return null;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(imageUrl).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setDoInput(true);
            conn.connect();
            if (conn.getResponseCode() == 200) {
                try (InputStream in = conn.getInputStream()) {
                    return BitmapFactory.decodeStream(in);
                }
            }
            conn.disconnect();
        } catch (Exception ignored) {
        }
        return null;
    }

    private boolean showNotification(int id, String nid, String title, String body, Bitmap banner, String targetUrl) {
        Context ctx = getApplicationContext();
        NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    AppConfig.APP_NAME + " Alerts",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Breaking news and updates from " + AppConfig.APP_NAME);
            manager.createNotificationChannel(channel);
        }

        Intent intent = new Intent(ctx, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(AppConfig.EXTRA_TARGET_URL, targetUrl);
        intent.putExtra(AppConfig.EXTRA_NOTIF_ID, nid);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(ctx, id, intent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        if (banner != null) {
            builder.setLargeIcon(banner)
                    .setStyle(new NotificationCompat.BigPictureStyle()
                            .bigPicture(banner)
                            .bigLargeIcon((Bitmap) null)
                            .setSummaryText(body));
        } else {
            builder.setStyle(new NotificationCompat.BigTextStyle().bigText(body));
        }

        manager.notify(id, builder.build());
        return true;
    }
}
