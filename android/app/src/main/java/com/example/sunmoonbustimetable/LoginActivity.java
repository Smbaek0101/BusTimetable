package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

public class LoginActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.login);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.login), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        setupLogin();
    }

    // Android 17(API 37)부터 사설망(10.0.2.2, 192.168.x.x) 접속에 필요한 "근처 기기 > 로컬 네트워크" 권한
    private static final String PERMISSION_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int API_LOCAL_NETWORK_PERMISSION = 37;

    private EditText idInput;
    private EditText passwordInput;
    private Button submit;

    // 권한 팝업 결과: 허용하면 바로 로그인 진행, 거부하면 안내
    private final ActivityResultLauncher<String> localNetworkPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    login();
                } else {
                    Toast.makeText(this, R.string.login_local_network_denied, Toast.LENGTH_LONG).show();
                }
            });

    /** 로그인 버튼 -> (권한 확인) -> 서버(관리자 프로그램)에 LOGIN 요청 -> 성공 시 기사 운행 관리 화면으로 전환 */
    private void setupLogin() {
        idInput = findViewById(R.id.login_driver_id);
        passwordInput = findViewById(R.id.login_password);
        submit = findViewById(R.id.login_submit);

        submit.setOnClickListener(v -> {
            String id = idInput.getText().toString().trim();
            String password = passwordInput.getText().toString();

            if (id.isEmpty()) {
                idInput.setError(getString(R.string.login_id_required));
                idInput.requestFocus();
                return;
            }
            if (password.isEmpty()) {
                passwordInput.setError(getString(R.string.login_password_required));
                passwordInput.requestFocus();
                return;
            }

            if (needsLocalNetworkPermission()) {
                localNetworkPermission.launch(PERMISSION_LOCAL_NETWORK);
                return;
            }
            login();
        });
    }

    private boolean needsLocalNetworkPermission() {
        return Build.VERSION.SDK_INT >= API_LOCAL_NETWORK_PERMISSION
                && ContextCompat.checkSelfPermission(this, PERMISSION_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED;
    }

    private void login() {
        String id = idInput.getText().toString().trim();
        String password = passwordInput.getText().toString();

        // 응답을 기다리는 동안 버튼을 막아 중복 요청 방지
        submit.setEnabled(false);
        submit.setText(R.string.login_connecting);

        ShuttleClient.getInstance().login(id, password, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject data) {
                if (isFinishing() || isDestroyed()) return;
                startActivity(new Intent(LoginActivity.this, DriverActivity.class));
                finish();   // 이전 버튼으로 로그인 폼(비밀번호 입력창)에 되돌아오지 않도록 종료
            }

            @Override
            public void onError(String code, String message, String field) {
                if (isFinishing() || isDestroyed()) return;
                submit.setEnabled(true);
                submit.setText(R.string.login_submit);

                if ("AUTH_FAILED".equals(code) || "VALIDATION_FAILED".equals(code)) {
                    // 서버가 알려준 칸에 오류 표시: 존재하지 않는 아이디 → 아이디 칸, 틀린 비밀번호 → 비밀번호 칸
                    if ("driverId".equals(field)) {
                        idInput.setError(message);
                        idInput.requestFocus();
                    } else {
                        passwordInput.setText("");
                        passwordInput.setError(message);
                        passwordInput.requestFocus();
                    }
                } else {
                    // 서버 미실행, 주소 오류, 응답 없음 등
                    Toast.makeText(LoginActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });
    }
}
