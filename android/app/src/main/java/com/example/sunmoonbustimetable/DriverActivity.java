package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;


import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DriverActivity extends AppCompatActivity {

    // 전담 버스가 없는 기사(LOGIN 응답 capacity = null)일 때 쓰는 기본 정원
    private static final int DEFAULT_CAPACITY = 40;

    // ===== 목업 기준 임시 값: 실제 데이터(시간표/정류장) 연동 시 교체 =====
    private static final int INITIAL_COUNT = 32;
    private static final String[] TRIPS = {
            "학교 → 역 / 09:00",
            "학교 → 역 / 09:30",
            "역 → 학교 / 10:00",
            "역 → 학교 / 10:30"
    };
    // 운행 순서대로 정렬된 정거장 목록. 서버 연동 시 선택한 회차의 stops(GET_MY_TRIPS)로 교체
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
    private static final String STATE_STOP_INDEX = "state_stop_index";
    private static final String STATE_UPDATED_AT = "state_updated_at";

    private View contentRoot;
    private Spinner tripSpinner;
    private EditText countInput;
    private TextView remainingSeatsView;
    private TextView seatStatusView;
    private TextView currentStopView;
    private TextView nextStopView;
    private TextView stopProgressView;
    private View prevStopButton;
    private View nextStopButton;
    private TextView updatedAtView;

    private int capacity = DEFAULT_CAPACITY;   // 로그인한 기사의 전담 버스 정원 (LOGIN 응답)
    private int passengerCount = INITIAL_COUNT;

    // 서버 이벤트: 다른 기기 로그인(FORCE_LOGOUT) → 로그인 화면, 서버 중지 → 안내만 (자동 재접속)
    private final ShuttleClient.EventListener serverEvents = (event, data) -> {
        if ("FORCE_LOGOUT".equals(event)) {
            Toast.makeText(this, data.optString("reason", getString(R.string.driver_force_logout)),
                    Toast.LENGTH_LONG).show();
            goToLogin();
        } else if ("SERVER_SHUTDOWN".equals(event)) {
            Toast.makeText(this, R.string.driver_server_shutdown, Toast.LENGTH_LONG).show();
        }
    };
    private int selectedTrip = 0;
    private int stopIndex = 0;          // STOPS 안에서 현재 정거장 위치 (0 = 출발지)
    private String updatedAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 로그인 세션이 없으면(앱이 재시작되어 메모리가 비워진 경우 등) 로그인 화면으로
        ShuttleClient.DriverSession session = ShuttleClient.getInstance().getSession();
        if (session == null) {
            goToLogin();
            return;
        }
        if (session.capacity != null && session.capacity > 0) capacity = session.capacity;

        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.driver_main);

        TextView modeLabel = findViewById(R.id.driver_mode_label);
        modeLabel.setText(session.plateNumber != null
                ? getString(R.string.driver_mode_format, session.name, session.plateNumber)
                : getString(R.string.driver_mode_no_bus_format, session.name));
        ShuttleClient.getInstance().addEventListener(serverEvents);

        // 키패드(ime)가 올라와도 입력창이 가려지지 않도록 ime 인셋까지 패딩에 반영
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.driver_main), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        bindViews();

        if (savedInstanceState != null) {
            passengerCount = Math.min(savedInstanceState.getInt(STATE_COUNT, INITIAL_COUNT), capacity);
            selectedTrip = savedInstanceState.getInt(STATE_TRIP, 0);
            stopIndex = clampStopIndex(savedInstanceState.getInt(STATE_STOP_INDEX, 0));
            updatedAt = savedInstanceState.getString(STATE_UPDATED_AT, now());
        } else {
            passengerCount = Math.min(INITIAL_COUNT, capacity);
            updatedAt = now();
        }

        setupTripSpinner();
        setupCountEvents();
        setupButtonEvents();
        render();
    }

    @Override
    protected void onDestroy() {
        ShuttleClient.getInstance().removeEventListener(serverEvents);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_COUNT, passengerCount);
        outState.putInt(STATE_TRIP, selectedTrip);
        outState.putInt(STATE_STOP_INDEX, stopIndex);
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
        currentStopView = findViewById(R.id.driver_current_stop);
        nextStopView = findViewById(R.id.driver_next_stop);
        stopProgressView = findViewById(R.id.driver_stop_progress);
        prevStopButton = findViewById(R.id.driver_prev_stop);
        nextStopButton = findViewById(R.id.driver_next_stop_button);
        updatedAtView = findViewById(R.id.driver_updated_at);
    }

    private void setupTripSpinner() {
        tripSpinner.setAdapter(new DriverTripAdapter(this, TRIPS));
        tripSpinner.setSelection(selectedTrip);
        tripSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // 처음 화면이 그려질 때도 호출되므로, 회차가 실제로 바뀐 경우에만 출발지로 되돌림
                if (position != selectedTrip) {
                    selectedTrip = position;
                    stopIndex = 0;
                    touch();
                    render();
                }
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
                    showSeatInfo(Math.min(typed, capacity));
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
            ShuttleClient.getInstance().logout();   // 서버에 LOGOUT 전송 + 저장된 세션 삭제
            Toast.makeText(this, R.string.driver_logged_out, Toast.LENGTH_SHORT).show();
            goToUserScreen();
        });
        prevStopButton.setOnClickListener(v -> moveStop(-1));
        nextStopButton.setOnClickListener(v -> moveStop(+1));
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
        if (next > capacity) {
            Toast.makeText(this, getString(R.string.driver_capacity_exceeded, capacity),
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
            if (typed > capacity) {
                Toast.makeText(this, getString(R.string.driver_capacity_exceeded, capacity),
                        Toast.LENGTH_SHORT).show();
                typed = capacity;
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
        int remaining = Math.max(0, capacity - count);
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
    // 현재 정거장 (이전 / 다음 버튼)
    // ------------------------------------------------------------------

    /** 버튼 한 번에 한 정거장씩 이동. 첫/마지막 정거장에서는 버튼이 비활성화되어 범위를 벗어나지 않음 */
    private void moveStop(int delta) {
        commitInput();
        releaseFocus();
        hideKeyboard();

        int next = clampStopIndex(stopIndex + delta);
        if (next == stopIndex) return;

        stopIndex = next;
        touch();
        render();
        // TODO: 서버 연동 시 REPORT_STATUS 로 현재 정거장(STOPS[stopIndex]) 전송
    }

    private int clampStopIndex(int index) {
        return Math.max(0, Math.min(index, STOPS.length - 1));
    }

    private void showStopInfo() {
        currentStopView.setText(STOPS[stopIndex]);
        stopProgressView.setText(getString(R.string.driver_stop_progress_format, stopIndex + 1, STOPS.length));

        boolean isLast = stopIndex == STOPS.length - 1;
        nextStopView.setText(isLast
                ? getString(R.string.driver_last_stop)
                : getString(R.string.driver_next_stop_format, STOPS[stopIndex + 1]));

        prevStopButton.setEnabled(stopIndex > 0);
        nextStopButton.setEnabled(!isLast);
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

    /** 세션 없음 / 강제 로그아웃 -> 로그인 화면 */
    private void goToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        startActivity(intent);
        finish();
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
        showStopInfo();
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
}
