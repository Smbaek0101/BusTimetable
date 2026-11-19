package com.example.sunmoonbustimetable;

import android.os.Bundle;
import android.widget.Toast;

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

        // 관리자 공지 실시간 알림 (앱이 켜져 있는 동안)
        NoticeNotifier.install(this);

        // 공지·분실물·건의는 로그인 없이 서버를 쓰므로 앱 시작 때 근처 기기(로컬 네트워크) 권한,
        // 공지 알림을 띄우기 위한 알림 권한(Android 13 이상)을 한 번에 요청
        if (savedInstanceState == null) {
            java.util.List<String> needed = new java.util.ArrayList<>();
            if (LocalNetworkPermission.isNeeded(this)) needed.add(LocalNetworkPermission.PERMISSION);
            if (NoticeNotifier.isPermissionNeeded(this)) needed.add(NoticeNotifier.PERMISSION);
            if (!needed.isEmpty()) startupPermissions.launch(needed.toArray(new String[0]));
        }
    }

    private final ActivityResultLauncher<String[]> startupPermissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Boolean.FALSE.equals(result.get(LocalNetworkPermission.PERMISSION))) {
                    Toast.makeText(this, R.string.login_local_network_denied, Toast.LENGTH_LONG).show();
                }
            });
    // 사용자 화면에 있는 동안 서버가 기사를 로그아웃시키면(운행 시간 종료, 다른 기기 로그인) 안내 후 버튼 문구 갱신
    private final ShuttleClient.EventListener serverEvents = (event, data) -> {
        if ("FORCE_LOGOUT".equals(event)) {
            Toast.makeText(this, data.optString("reason", getString(R.string.driver_force_logout)),
                    Toast.LENGTH_LONG).show();
            tabEvent.refreshDriverButton();
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        tabEvent.resume();
        ShuttleClient.getInstance().addEventListener(serverEvents);
    }

    @Override
    protected void onPause() {
        ShuttleClient.getInstance().removeEventListener(serverEvents);
        tabEvent.pause();
        super.onPause();
    }

    /** 기사 로그인 버튼: 이미 로그인해 있으면 로그인 입력 없이 바로 기사 화면으로 */
    public void openDriverLogin(View view) {
        boolean loggedIn = ShuttleClient.getInstance().getSession() != null;
        Intent intent = new Intent(this, loggedIn ? DriverActivity.class : LoginActivity.class);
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
