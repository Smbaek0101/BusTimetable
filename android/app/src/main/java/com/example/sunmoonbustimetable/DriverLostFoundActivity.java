package com.example.sunmoonbustimetable;

import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * 분실물 등록 화면 (기사 운행 관리 → "게시글 작성" 버튼으로 진입).
 * 이전 / 취소 → 기사 운행 관리 화면으로 복귀, 등록 → 입력 검증 후 복귀.
 */
public class DriverLostFoundActivity extends AppCompatActivity {

    public static final String EXTRA_TRIPS = "extra_trips";
    public static final String EXTRA_SELECTED_TRIP = "extra_selected_trip";

    private Spinner tripSpinner;
    private EditText titleInput;
    private EditText placeInput;
    private EditText contentInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.driver_lost_found);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.driver_lost_found), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        tripSpinner = findViewById(R.id.lost_trip_spinner);
        titleInput = findViewById(R.id.lost_title_input);
        placeInput = findViewById(R.id.lost_place_input);
        contentInput = findViewById(R.id.lost_content_input);

        setupTripSpinner();

        findViewById(R.id.lost_back).setOnClickListener(v -> finish());
        findViewById(R.id.lost_cancel).setOnClickListener(v -> finish());
        findViewById(R.id.lost_submit).setOnClickListener(v -> submit());
    }

    /** 기사 운행 관리 화면에서 넘겨 준 운행 목록과 선택값을 그대로 사용 */
    private void setupTripSpinner() {
        String[] trips = getIntent().getStringArrayExtra(EXTRA_TRIPS);
        if (trips == null || trips.length == 0) {
            trips = new String[]{getString(R.string.driver_trip_none)};
        }
        int selected = getIntent().getIntExtra(EXTRA_SELECTED_TRIP, 0);
        if (selected < 0 || selected >= trips.length) selected = 0;

        tripSpinner.setAdapter(new DriverTripAdapter(this, trips));
        tripSpinner.setSelection(selected);
    }

    private void submit() {
        String title = titleInput.getText().toString().trim();
        String place = placeInput.getText().toString().trim();
        String content = contentInput.getText().toString().trim();
        String trip = (String) tripSpinner.getSelectedItem();

        if (title.isEmpty()) {
            titleInput.setError(getString(R.string.lost_title_required));
            titleInput.requestFocus();
            return;
        }
        if (place.isEmpty()) {
            placeInput.setError(getString(R.string.lost_place_required));
            placeInput.requestFocus();
            return;
        }

        /** 서버/DB 연동 — trip, title, place, content 를 공지·분실물 목록에 저장 */
        hideKeyboard();
        Toast.makeText(this, R.string.lost_submitted, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (focused != null && imm != null) {
            imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
    }
}
