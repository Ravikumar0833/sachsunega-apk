package com.sachsunega.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;

public class SplashActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        String targetUrl = getIntent() != null ? getIntent().getStringExtra(AppConfig.EXTRA_TARGET_URL) : null;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent intent = new Intent(SplashActivity.this, MainActivity.class);
            if (targetUrl != null && !targetUrl.isEmpty()) {
                intent.putExtra(AppConfig.EXTRA_TARGET_URL, targetUrl);
            }
            startActivity(intent);
            finish();
        }, 900);
    }
}
