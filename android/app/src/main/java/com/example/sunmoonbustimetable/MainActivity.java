package com.example.sunmoonbustimetable;

import android.os.Bundle;
import android.content.SharedPreferences;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import android.content.Intent;
import android.view.View;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

public class MainActivity extends AppCompatActivity {

    private TabEvent tabEvent;

    private final ActivityResultLauncher<String> localNetworkPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted && tabEvent != null) tabEvent.refreshHome();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tabEvent = new TabEvent();
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        tabEvent.setupTabEvents(findViewById(R.id.main));
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        requestLocalNetworkAccess();
    }

    private void requestLocalNetworkAccess() {
        if (!ServerConfig.needsLocalNetworkPermission(this)) return;
        SharedPreferences preferences = getSharedPreferences("server_access", MODE_PRIVATE);
        if (preferences.getBoolean("asked_for_local_network", false)) return;
        preferences.edit().putBoolean("asked_for_local_network", true).apply();
        localNetworkPermission.launch(ServerConfig.LOCAL_NETWORK_PERMISSION);
    }

    @Override
    protected void onResume() {
        super.onResume();
        tabEvent.resume();
    }

    @Override
    protected void onPause() {
        tabEvent.pause();
        super.onPause();
    }

    public void openDriverLogin(View view) {
        Intent intent = new Intent(this, LoginActivity.class);
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        if (tabEvent != null) {
            tabEvent.close();
        }
        super.onDestroy();
    }
}
