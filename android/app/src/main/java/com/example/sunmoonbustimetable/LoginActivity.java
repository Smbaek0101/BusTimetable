package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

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

    /** 로그인 버튼 -> 기사 운행 관리 화면으로 전환 */
    private void setupLogin() {
        EditText idInput = findViewById(R.id.login_driver_id);
        EditText passwordInput = findViewById(R.id.login_password);

        findViewById(R.id.login_submit).setOnClickListener(v -> {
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

            /** 실제 기사 계정 인증 연동 (현재는 입력값이 있으면 통과) */
            startActivity(new Intent(this, DriverActivity.class));
            finish();   // 이전 버튼으로 로그인 폼(비밀번호 입력창)에 되돌아오지 않도록 종료
        });
    }
}