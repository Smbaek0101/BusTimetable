package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DriverActivity extends AppCompatActivity {

    // ===== 목업 기준 임시 값: 실제 데이터(시간표/정류장/차량) 연동 시 교체 =====
    private static final int CAPACITY = 40;               // 정원 (32명 탑승 → 잔여 8석)
    private static final int INITIAL_COUNT = 32;
    private static final String INITIAL_ARRIVAL = "학교 정문";
    private static final String[] TRIPS = {
            "학교 → 역 / 09:00",
            "학교 → 역 / 09:30",
            "역 → 학교 / 10:00",
            "역 → 학교 / 10:30"
    };
    private static final String[] STOPS = {
            "학교 정문",
            "학생회관",
            "기숙사",
            "역 승강장"
    };
    // 잔여 좌석이 이 값 이하면 "좌석 부족"
    private static final int LOW_SEAT_THRESHOLD = 4;

    private static final String STATE_COUNT = "state_count";
    private static final String STATE_TRIP = "state_trip";
    private static final String STATE_ARRIVAL = "state_arrival";
    private static final String STATE_UPDATED_AT = "state_updated_at";

    private View contentRoot;
    private Spinner tripSpinner;
    private EditText countInput;
    private TextView remainingSeatsView;
    private TextView seatStatusView;
    private TextView lastArrivalView;
    private TextView updatedAtView;

    private int passengerCount = INITIAL_COUNT;
    private int selectedTrip = 0;
    private String lastArrival = INITIAL_ARRIVAL;
    private String updatedAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.driver_main);

        // 키패드(ime)가 올라와도 입력창이 가려지지 않도록 ime 인셋까지 패딩에 반영
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.driver_main), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        bindViews();

        if (savedInstanceState != null) {
            passengerCount = savedInstanceState.getInt(STATE_COUNT, INITIAL_COUNT);
            selectedTrip = savedInstanceState.getInt(STATE_TRIP, 0);
            lastArrival = savedInstanceState.getString(STATE_ARRIVAL, INITIAL_ARRIVAL);
            updatedAt = savedInstanceState.getString(STATE_UPDATED_AT, now());
        } else {
            updatedAt = now();
        }

        setupTripSpinner();
        setupCountEvents();
        setupButtonEvents();
        render();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_COUNT, passengerCount);
        outState.putInt(STATE_TRIP, selectedTrip);
        outState.putString(STATE_ARRIVAL, lastArrival);
        outState.putString(STATE_UPDATED_AT, updatedAt);
    }

    // ------------------------------------------------------------------
    // 초기화
    // ------------------------------------------------------------------

    private void bindViews() {
        contentRoot = findViewById(R.id.driver_main_content);
        tripSpinner = findViewById(R.id.driver_trip_spinner);
        countInput = findViewById(R.id.driver_count_input);
        remainingSeatsView = findViewById(R.id.driver_remaining_seats);
        seatStatusView = findViewById(R.id.driver_seat_status);
        lastArrivalView = findViewById(R.id.driver_last_arrival);
        updatedAtView = findViewById(R.id.driver_updated_at);
    }

    private void setupTripSpinner() {
        tripSpinner.setAdapter(new DriverTripAdapter(this, TRIPS));
        tripSpinner.setSelection(selectedTrip);
        tripSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedTrip = position;
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void setupCountEvents() {
        // 입력 중에도 잔여 좌석을 실시간으로 미리 보여준다 (확정은 완료/포커스 해제 시)
        countInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                int typed = parseCount(s.toString());
                if (typed >= 0) {
                    showSeatInfo(Math.min(typed, CAPACITY));
                }
            }
        });

        // 키패드의 "완료" → 값 확정 + 키패드 닫기
        countInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                finishEditing();
                return true;
            }
            return false;
        });

        // 다른 곳을 눌러 포커스가 빠져도 값 확정
        countInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) commitInput();
        });

        findViewById(R.id.driver_count_minus).setOnClickListener(v -> changeCount(-1));
        findViewById(R.id.driver_count_plus).setOnClickListener(v -> changeCount(+1));
        findViewById(R.id.driver_count_edit).setOnClickListener(v -> startEditing());
    }

    private void setupButtonEvents() {
        findViewById(R.id.driver_back).setOnClickListener(v -> finish());
        findViewById(R.id.driver_logout).setOnClickListener(v -> {
            Toast.makeText(this, R.string.driver_logged_out, Toast.LENGTH_SHORT).show();
            goToUserScreen();
        });
        findViewById(R.id.driver_share_arrival).setOnClickListener(v -> {
            commitInput();
            showArrivalDialog();
        });
        findViewById(R.id.driver_write_post).setOnClickListener(v -> openPostWriter());
        findViewById(R.id.driver_view_user).setOnClickListener(v -> goToUserScreen());
    }

    // ------------------------------------------------------------------
    // 탑승 인원
    // ------------------------------------------------------------------

    /** "인원 직접 수정" 버튼: 숫자 키패드 */
    private void startEditing() {
        countInput.requestFocus();
        countInput.selectAll();
        countInput.post(() -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) {
                imm.showSoftInput(countInput, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void finishEditing() {
        commitInput();
        releaseFocus();
        hideKeyboard();
    }

    /** (+), (-) 버튼. 직접 입력 중이던 값이 있으면 먼저 반영한 뒤 계산 */
    private void changeCount(int delta) {
        commitInput();

        int next = passengerCount + delta;
        if (next < 0) {
            releaseFocus();
            hideKeyboard();
            return;
        }
        if (next > CAPACITY) {
            Toast.makeText(this, getString(R.string.driver_capacity_exceeded, CAPACITY),
                    Toast.LENGTH_SHORT).show();
            releaseFocus();
            hideKeyboard();
            return;
        }

        passengerCount = next;
        touch();
        render();
        releaseFocus();
        hideKeyboard();
    }

    /** 입력창의 값을 0~정원 범위로 맞춰 확정하며 비어 있으면 이전 값으로 반환 */
    private void commitInput() {
        int typed = parseCount(countInput.getText().toString());
        if (typed >= 0) {
            if (typed > CAPACITY) {
                Toast.makeText(this, getString(R.string.driver_capacity_exceeded, CAPACITY),
                        Toast.LENGTH_SHORT).show();
                typed = CAPACITY;
            }
            if (typed != passengerCount) {
                passengerCount = typed;
                touch();
            }
        }
        render();
    }

    private int parseCount(String text) {
        if (text == null || text.isEmpty()) return -1;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void showSeatInfo(int count) {
        int remaining = Math.max(0, CAPACITY - count);
        remainingSeatsView.setText(getString(R.string.driver_remaining_seats_format, remaining));

        int statusRes;
        int color;
        if (remaining == 0) {
            statusRes = R.string.driver_seat_status_full;
            color = Color.parseColor("#C62828");
        } else if (remaining <= LOW_SEAT_THRESHOLD) {
            statusRes = R.string.driver_seat_status_low;
            color = Color.parseColor("#B26A00");
        } else {
            statusRes = R.string.driver_seat_status_ok;
            color = Color.parseColor("#123E85");
        }
        seatStatusView.setText(statusRes);
        seatStatusView.setTextColor(color);
    }

    // ------------------------------------------------------------------
    // 도착 지점 공유
    // ------------------------------------------------------------------

    private void showArrivalDialog() {
        String[] items = new String[STOPS.length + 1];
        System.arraycopy(STOPS, 0, items, 0, STOPS.length);
        items[STOPS.length] = getString(R.string.driver_arrival_custom);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.driver_arrival_dialog_title)
                .setItems(items, (dialog, which) -> {
                    if (which < STOPS.length) {
                        applyArrival(STOPS[which]);
                    } else {
                        showCustomArrivalDialog();
                    }
                })
                .setNegativeButton(R.string.driver_cancel, null)
                .show();
    }

    private void showCustomArrivalDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setHint(R.string.driver_arrival_custom_hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});

        FrameLayout container = new FrameLayout(this);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.driver_arrival_custom_title)
                .setView(container)
                .setPositiveButton(R.string.driver_ok, null)   // 아래에서 검증 후 닫도록 덮어씀
                .setNegativeButton(R.string.driver_cancel, null)
                .create();

        dialog.setOnShowListener(d ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) {
                        input.setError(getString(R.string.driver_arrival_empty));
                        return;
                    }
                    applyArrival(value);
                    dialog.dismiss();
                }));

        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.show();
        input.requestFocus();
    }

    private void applyArrival(String stop) {
        lastArrival = stop;
        touch();
        render();
        // TODO: 서버/DB에 도착 지점 전송 (현재는 화면에만 반영)
        Toast.makeText(this, getString(R.string.driver_arrival_shared, stop),
                Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------
    // 화면 전환
    // ------------------------------------------------------------------

    /** 게시글 작성 -> 분실물 등록 화면 */
    private void openPostWriter() {
        commitInput();
        Intent intent = new Intent(this, DriverLostFoundActivity.class);
        intent.putExtra(DriverLostFoundActivity.EXTRA_TRIPS, TRIPS);
        intent.putExtra(DriverLostFoundActivity.EXTRA_SELECTED_TRIP, selectedTrip);
        startActivity(intent);
    }

    /** 사용자 화면 보기 / 로그아웃 -> 사용자 화면 */
    private void goToUserScreen() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    // ------------------------------------------------------------------
    // 공통 유틸
    // ------------------------------------------------------------------

    private void render() {
        String text = String.valueOf(passengerCount);
        if (!text.equals(countInput.getText().toString())) {
            countInput.setText(text);
            countInput.setSelection(text.length());
        }
        showSeatInfo(passengerCount);
        lastArrivalView.setText(lastArrival);
        updatedAtView.setText(getString(R.string.driver_updated_at_format, updatedAt));
    }

    private void touch() {
        updatedAt = now();
    }

    private String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date());
    }

    /** 입력창에서 키패드가 다시 뜨지 않음 */
    private void releaseFocus() {
        countInput.clearFocus();
        contentRoot.requestFocus();
    }

    private void hideKeyboard() {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) {
            imm.hideSoftInputFromWindow(countInput.getWindowToken(), 0);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
