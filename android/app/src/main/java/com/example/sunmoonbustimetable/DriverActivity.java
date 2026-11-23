package com.example.sunmoonbustimetable;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 기사 운행 관리 화면.
 *  - 담당 운행: 서버(GET_MY_TRIPS)에서 받은 "오늘 내가 맡은 운행" 목록 (기본 담당 + 관리자 임시 배정 반영)
 *  - 운행을 고르면 그 운행의 탑승 인원·현재 정거장을 수정하고, 바꿀 때마다 서버(REPORT_STATUS)에 저장
 *  - 화면에 다시 돌아올 때마다 목록을 새로 받아 관리자가 바꾼 배정을 반영
 */
public class DriverActivity extends AppCompatActivity {

    // 전담 버스가 없는 기사(정원 정보 없음)일 때 쓰는 기본 정원
    private static final int DEFAULT_CAPACITY = 40;
    // 잔여 좌석이 이 값 이하면 "좌석 부족"
    private static final int LOW_SEAT_THRESHOLD = 4;
    // 인원·정거장을 연달아 바꿀 때 마지막 값만 보내도록 기다리는 시간
    private static final long REPORT_DELAY_MS = 700;

    /** 오늘 맡은 운행 1건 (GET_MY_TRIPS 의 trips 항목) */
    private static final class Trip {
        int dispatchId;
        int vehicleSeq;
        String label;
        String lastTime;
        final List<String> stops = new ArrayList<>();   // 경유지까지 포함한 운행 순서 정거장 (pathStops)
        final List<Boolean> waypoint = new ArrayList<>(); // true = 정차하지 않고 지나가는 경유지
        final List<String> times = new ArrayList<>();     // 예정 시각 HH:mm (없으면 null)
        int passengers;                                  // 마지막으로 저장된 값
        int stopIndex;
        int turnaroundIndex = -1;                        // 회차 지점 (하교 손님이 모두 내리는 곳), 없으면 -1
        boolean completed;                               // [운행 완료]로 저장됨

        String key() {
            return dispatchId + "-" + vehicleSeq;
        }
    }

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
    private Button stopActionButton;      // 회차 지점 [모두 하차] / 종점 [운행 완료]
    private TextView statusBadge;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Trip> trips = new ArrayList<>();
    private Trip current;                 // 선택한 운행 (없으면 null)
    private String emptyMessage;          // 운행이 없을 때 목록에 보여줄 문구
    private int capacity = DEFAULT_CAPACITY;
    private int passengerCount = 0;
    private int stopIndex = 0;
    private boolean suppressSpinner;      // 코드로 목록을 바꿀 때 선택 이벤트 무시
    private Runnable pendingReport;

    // 서버 이벤트: 다른 기기 로그인(FORCE_LOGOUT) → 로그인 화면, 서버 중지 → 안내만 (자동 재접속)
    private final ShuttleClient.EventListener serverEvents = (event, data) -> {
        if ("FORCE_LOGOUT".equals(event)) {
            Toast.makeText(this, data.optString("reason", getString(R.string.driver_force_logout)),
                    Toast.LENGTH_LONG).show();
            goToLogin();
        } else if ("SERVER_SHUTDOWN".equals(event)) {
            Toast.makeText(this, R.string.driver_server_shutdown, Toast.LENGTH_LONG).show();
        } else if (ShuttleClient.EVT_REPORT_RESENT.equals(event)) {
            // 끊긴 동안 못 보낸 인원·정거장을 다시 연결된 뒤 자동으로 저장함
            String updated = data.optString("updatedAt", "");
            updatedAtView.setText(getString(R.string.driver_report_resent,
                    updated.length() >= 19 ? updated.substring(11) : updated));
        } else if ("SCHEDULE_UPDATED".equals(event)) {
            // 관리자가 시간표·배정을 바꿈 → 오늘 맡은 운행 다시 받기 (선택한 운행은 그대로 유지)
            Toast.makeText(this, R.string.driver_schedule_updated, Toast.LENGTH_SHORT).show();
            loadTrips();
        }
    };

    /** 학생 시간표 상세의 "이 운행으로 시작": 이 회차를 골라 둔 채로 기사 화면 열기 */
    static final String EXTRA_DISPATCH_ID = "dispatch_id";
    // 열 때 골라 달라고 받은 회차 (-1 = 없음). 운행 목록을 받으면 한 번 적용하고 지움
    private int requestedDispatchId = -1;

    /** 로그인돼 있으면 기사 화면, 아니면 로그인 화면(로그인 후 기사 화면)으로. 이미 열린 기사 화면이 있으면 그것을 재사용 */
    static Intent createStartIntent(android.content.Context context, int dispatchId) {
        boolean loggedIn = ShuttleClient.getInstance().getSession() != null;
        Intent intent = new Intent(context, loggedIn ? DriverActivity.class : LoginActivity.class)
                .putExtra(EXTRA_DISPATCH_ID, dispatchId);
        if (loggedIn) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        requestedDispatchId = intent.getIntExtra(EXTRA_DISPATCH_ID, -1);   // onResume 에서 운행 목록을 다시 받으며 적용
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestedDispatchId = getIntent().getIntExtra(EXTRA_DISPATCH_ID, -1);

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
        setupTripSpinner();
        setupCountEvents();
        setupButtonEvents();

        emptyMessage = getString(R.string.driver_trips_loading);
        showTripList();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ShuttleClient.getInstance().getSession() != null) loadTrips();
    }

    @Override
    protected void onPause() {
        flushReport();   // 화면을 떠나기 전에 아직 안 보낸 변경 저장
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        ShuttleClient.getInstance().removeEventListener(serverEvents);
        super.onDestroy();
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
        stopActionButton = findViewById(R.id.driver_stop_action);
        statusBadge = findViewById(R.id.driver_status_badge);
    }

    private void setupTripSpinner() {
        tripSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressSpinner || position >= trips.size()) return;
                Trip picked = trips.get(position);
                if (picked == current) return;
                flushReport();          // 이전 운행에서 바꾼 값은 먼저 저장
                selectTrip(picked);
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
            flushReport();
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
    // 오늘 맡은 운행 (GET_MY_TRIPS)
    // ------------------------------------------------------------------

    private void loadTrips() {
        ShuttleClient.getInstance().request("GET_MY_TRIPS", new JSONObject(), new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject data) {
                if (isFinishing() || isDestroyed()) return;
                applyTrips(data);
            }

            @Override
            public void onError(String code, String message, String field) {
                if (isFinishing() || isDestroyed()) return;
                if (trips.isEmpty()) {
                    emptyMessage = getString(R.string.driver_trips_failed);
                    showTripList();
                    render();
                }
                Toast.makeText(DriverActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void applyTrips(JSONObject data) {
        if (!data.isNull("capacity")) capacity = Math.max(1, data.optInt("capacity", capacity));

        String keepKey = current != null ? current.key() : null;
        trips.clear();
        JSONArray arr = data.optJSONArray("trips");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Trip t = new Trip();
            t.dispatchId = o.optInt("dispatchId");
            t.vehicleSeq = o.optInt("vehicleSeq", 1);
            t.label = o.optString("label");
            t.lastTime = o.optString("lastTime", "");
            // 경유지까지 포함한 운행 순서(pathStops). 예전 서버라 없으면 시간표 정거장(stops)으로 대신
            JSONArray path = o.optJSONArray("pathStops");
            if (path != null && path.length() > 0) {
                for (int s = 0; s < path.length(); s++) {
                    JSONObject po = path.optJSONObject(s);
                    if (po == null) continue;
                    if (po.optBoolean("turnaround", false)) t.turnaroundIndex = t.stops.size();
                    t.stops.add(po.optString("station"));
                    t.waypoint.add(!po.optBoolean("stop", true));
                    t.times.add(po.isNull("time") ? null : po.optString("time", null));
                }
            } else {
                JSONArray stops = o.optJSONArray("stops");
                for (int s = 0; stops != null && s < stops.length(); s++) {
                    JSONObject so = stops.optJSONObject(s);
                    if (so == null || "SKIP".equals(so.optString("status"))) continue;
                    t.stops.add(so.optString("station"));
                    t.waypoint.add("PASS_THROUGH".equals(so.optString("status")));
                    t.times.add(so.isNull("time") ? null : so.optString("time", null));
                }
            }
            JSONObject last = o.optJSONObject("lastReport");
            if (last != null) {
                t.passengers = Math.min(last.optInt("passengers", 0), capacity);
                int idx = last.isNull("station") ? -1 : t.stops.indexOf(last.optString("station"));
                t.stopIndex = Math.max(0, idx);
                t.completed = "COMPLETED".equals(last.optString("status"));
            }
            trips.add(t);
        }

        if (trips.isEmpty()) {
            String operation = data.optString("operation", "NORMAL");
            emptyMessage = "NO_SERVICE".equals(operation)
                    ? getString(R.string.driver_no_service_format, data.optString("reason", ""))
                    : getString(R.string.driver_no_trips);
            current = null;
            showTripList();
            render();
            return;
        }

        // 학생 시간표 상세에서 "이 운행으로 시작"을 눌러 들어왔으면 그 회차를 먼저 고름
        if (requestedDispatchId > 0) {
            Trip requested = null;
            for (Trip t : trips) {
                if (t.dispatchId == requestedDispatchId) {
                    requested = t;
                    break;
                }
            }
            requestedDispatchId = -1;
            if (requested != null) {
                showTripList();
                selectTrip(requested);
                return;
            }
            Toast.makeText(this, R.string.driver_trip_not_assigned, Toast.LENGTH_LONG).show();
        }

        // 보고 있던 운행이 그대로 있으면 유지(화면의 현재 값도 유지), 아니면 지금 시각 이후 첫 운행 선택
        Trip pick = null;
        for (Trip t : trips) {
            if (t.key().equals(keepKey)) pick = t;
        }
        boolean keepLocal = pick != null;
        if (pick == null) {
            // 기기 시간대와 상관없이 한국 시간 기준 (서버 시간표가 한국 시간)
            String now = BusRepository.dateFormat("HH:mm").format(new Date());
            for (Trip t : trips) {
                if (t.lastTime.compareTo(now) >= 0) {
                    pick = t;
                    break;
                }
            }
            if (pick == null) pick = trips.get(trips.size() - 1);
        }
        showTripList();
        if (keepLocal) {
            current = pick;
            pick.passengers = passengerCount;
            pick.stopIndex = clampStopIndex(stopIndex, pick);
            selectSpinner(pick);
            render();
        } else {
            selectTrip(pick);
        }
    }

    /** 운행을 고르면 그 운행의 마지막 저장 값(탑승 인원, 현재 정거장)을 화면에 보여줌 */
    private void selectTrip(Trip trip) {
        current = trip;
        passengerCount = trip.passengers;
        stopIndex = clampStopIndex(trip.stopIndex, trip);
        selectSpinner(trip);
        updatedAtView.setText(null);
        render();
    }

    private void showTripList() {
        String[] labels;
        if (trips.isEmpty()) {
            labels = new String[]{emptyMessage};
        } else {
            labels = new String[trips.size()];
            for (int i = 0; i < trips.size(); i++) labels[i] = trips.get(i).label;
        }
        suppressSpinner = true;
        tripSpinner.setAdapter(new DriverTripAdapter(this, labels));
        tripSpinner.post(() -> suppressSpinner = false);
    }

    private void selectSpinner(Trip trip) {
        int idx = trips.indexOf(trip);
        if (idx >= 0 && tripSpinner.getSelectedItemPosition() != idx) {
            suppressSpinner = true;
            tripSpinner.setSelection(idx);
            tripSpinner.post(() -> suppressSpinner = false);
        }
    }

    // ------------------------------------------------------------------
    // 운행 보고 (REPORT_STATUS)
    // ------------------------------------------------------------------

    /** 인원·정거장이 바뀌면 잠시 기다렸다가 마지막 값만 서버에 저장 */
    private void scheduleReport() {
        if (current == null) return;
        if (pendingReport != null) handler.removeCallbacks(pendingReport);
        final Trip trip = current;
        final int passengers = passengerCount;
        final String station = trip.stops.isEmpty() ? null : trip.stops.get(stopIndex);
        pendingReport = () -> {
            pendingReport = null;
            sendReport(trip, passengers, station, null);
        };
        updatedAtView.setText(R.string.driver_saving);
        handler.postDelayed(pendingReport, REPORT_DELAY_MS);
    }

    /** 기다리는 중인 저장이 있으면 바로 보냄 */
    private void flushReport() {
        if (pendingReport != null) {
            handler.removeCallbacks(pendingReport);
            Runnable r = pendingReport;
            pendingReport = null;
            r.run();
        }
    }

    /** status: null 이면 운행 중(RUNNING), "COMPLETED" 는 [운행 완료] */
    private void sendReport(Trip trip, int passengers, String station, String status) {
        JSONObject data = new JSONObject();
        try {
            data.put("dispatchId", trip.dispatchId);
            data.put("vehicleSeq", trip.vehicleSeq);
            data.put("passengers", passengers);
            if (station != null) data.put("station", station);
            if (status != null) data.put("status", status);
        } catch (JSONException ignored) {
        }
        trip.completed = "COMPLETED".equals(status);
        ShuttleClient.getInstance().request("REPORT_STATUS", data, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                trip.passengers = passengers;
                trip.stopIndex = Math.max(0, trip.stops.indexOf(station));
                if (isFinishing() || isDestroyed() || trip != current || pendingReport != null) return;
                String updated = res.optString("updatedAt", "");
                updatedAtView.setText(getString(R.string.driver_updated_at_format,
                        updated.length() >= 19 ? updated.substring(11) : updated));
            }

            @Override
            public void onError(String code, String message, String field) {
                if (isFinishing() || isDestroyed()) return;
                if (ShuttleClient.ERR_NETWORK.equals(code) || ShuttleClient.ERR_TIMEOUT.equals(code)) {
                    // 연결 문제: 앱이 기억해 두었다가 다시 연결되면 자동으로 보냄 → 화면 값은 그대로 두고 안내만
                    updatedAtView.setText(R.string.driver_report_pending);
                    return;
                }
                updatedAtView.setText(getString(R.string.driver_report_failed, message));
                Toast.makeText(DriverActivity.this, message, Toast.LENGTH_LONG).show();
                if ("FORBIDDEN".equals(code)) loadTrips();   // 관리자가 배정을 바꾼 경우 → 목록 새로 받기
            }
        });
    }

    // ------------------------------------------------------------------
    // 탑승 인원
    // ------------------------------------------------------------------

    /** "인원 직접 수정" 버튼: 숫자 키패드 */
    private void startEditing() {
        if (current == null) return;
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
        releaseFocus();
        hideKeyboard();
        if (current == null) return;

        int next = passengerCount + delta;
        if (next < 0) return;
        if (next > capacity) {
            Toast.makeText(this, getString(R.string.driver_capacity_exceeded, capacity),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        passengerCount = next;
        render();
        scheduleReport();
    }

    /** 입력창의 값을 0~정원 범위로 맞춰 확정하며 비어 있으면 이전 값으로 반환 */
    private void commitInput() {
        int typed = parseCount(countInput.getText().toString());
        if (typed >= 0 && current != null) {
            if (typed > capacity) {
                Toast.makeText(this, getString(R.string.driver_capacity_exceeded, capacity),
                        Toast.LENGTH_SHORT).show();
                typed = capacity;
            }
            if (typed != passengerCount) {
                passengerCount = typed;
                scheduleReport();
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
        if (current == null) return;

        int next = clampStopIndex(stopIndex + delta, current);
        if (next == stopIndex) return;

        stopIndex = next;
        render();
        scheduleReport();
    }

    private static int clampStopIndex(int index, Trip trip) {
        if (trip == null || trip.stops.isEmpty()) return 0;
        return Math.max(0, Math.min(index, trip.stops.size() - 1));
    }

    /** 정거장 부가 정보: 경유지면 "경유", 예정 시각이 있으면 "08:25 예정", 없으면 null */
    private String stopDetail(Trip trip, int index) {
        if (index < trip.waypoint.size() && trip.waypoint.get(index)) return getString(R.string.driver_stop_waypoint);
        String time = index < trip.times.size() ? trip.times.get(index) : null;
        return time == null ? null : getString(R.string.driver_stop_time_format, time);
    }

    private void showStopInfo() {
        List<String> stops = current == null ? null : current.stops;
        if (stops == null || stops.isEmpty()) {
            currentStopView.setText(R.string.driver_stop_none);
            stopProgressView.setText(null);
            nextStopView.setText(null);
            prevStopButton.setEnabled(false);
            nextStopButton.setEnabled(false);
            return;
        }
        currentStopView.setText(stops.get(stopIndex));
        // 진행 위치 + 경유/예정 시각 (예: "2 / 5 · 경유", "4 / 5 · 08:25 예정")
        String progress = getString(R.string.driver_stop_progress_format, stopIndex + 1, stops.size());
        String detail = stopDetail(current, stopIndex);
        stopProgressView.setText(detail == null ? progress : progress + " · " + detail);

        boolean isLast = stopIndex == stops.size() - 1;
        if (isLast) {
            nextStopView.setText(R.string.driver_last_stop);
        } else {
            String next = stops.get(stopIndex + 1);
            String nextDetail = stopDetail(current, stopIndex + 1);
            nextStopView.setText(getString(R.string.driver_next_stop_format,
                    nextDetail == null ? next : next + " (" + nextDetail + ")"));
        }

        prevStopButton.setEnabled(stopIndex > 0);
        nextStopButton.setEnabled(!isLast);
        showStopAction(isLast);
    }

    /** 회차 지점에서는 [모두 하차], 종점에서는 [운행 완료 → 다음 운행] */
    private void showStopAction(boolean isLast) {
        if (isLast) {
            Trip next = nextTrip();
            stopActionButton.setText(next == null ? getString(R.string.driver_complete_last)
                    : getString(R.string.driver_complete_next, next.label));
            stopActionButton.setOnClickListener(v -> completeTrip());
            stopActionButton.setVisibility(View.VISIBLE);
        } else if (current != null && stopIndex == current.turnaroundIndex) {
            stopActionButton.setText(R.string.driver_all_off);
            stopActionButton.setOnClickListener(v -> allOff());
            stopActionButton.setVisibility(View.VISIBLE);
        } else {
            stopActionButton.setVisibility(View.GONE);
        }
    }

    private Trip nextTrip() {
        int idx = current == null ? -1 : trips.indexOf(current);
        return idx >= 0 && idx + 1 < trips.size() ? trips.get(idx + 1) : null;
    }

    /** 회차 지점: 하교 손님이 모두 내림 → 탑승 인원 0 */
    private void allOff() {
        commitInput();
        releaseFocus();
        if (current == null) return;
        passengerCount = 0;
        render();
        scheduleReport();
        Toast.makeText(this, R.string.driver_all_off_done, Toast.LENGTH_SHORT).show();
    }

    /** 종점: 인원 0 + 운행 완료로 저장하고 다음 운행으로 넘어감 (학생 화면에는 "운행 종료"로 표시) */
    private void completeTrip() {
        commitInput();
        releaseFocus();
        if (current == null) return;
        if (pendingReport != null) {
            handler.removeCallbacks(pendingReport);
            pendingReport = null;
        }
        Trip done = current;
        passengerCount = 0;
        sendReport(done, 0, done.stops.isEmpty() ? null : done.stops.get(stopIndex), "COMPLETED");
        Trip next = nextTrip();
        if (next != null) {
            Toast.makeText(this, R.string.driver_completed_toast, Toast.LENGTH_SHORT).show();
            selectTrip(next);
        } else {
            Toast.makeText(this, R.string.driver_all_done_today, Toast.LENGTH_LONG).show();
            render();
        }
    }

    // ------------------------------------------------------------------
    // 화면 전환
    // ------------------------------------------------------------------

    /** 분실물 등록 버튼 -> 분실물 등록 화면 */
    private void openPostWriter() {
        commitInput();
        String[] labels = new String[trips.size()];
        for (int i = 0; i < trips.size(); i++) labels[i] = trips.get(i).label;
        Intent intent = new Intent(this, DriverLostFoundActivity.class);
        intent.putExtra(DriverLostFoundActivity.EXTRA_TRIPS, labels);
        intent.putExtra(DriverLostFoundActivity.EXTRA_SELECTED_TRIP, Math.max(0, trips.indexOf(current)));
        startActivity(intent);
    }

    /** 세션 없음 / 강제 로그아웃 -> 로그인 화면 */
    private void goToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        if (requestedDispatchId > 0) intent.putExtra(EXTRA_DISPATCH_ID, requestedDispatchId);   // 로그인 후 그 운행으로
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
        boolean enabled = current != null;
        findViewById(R.id.driver_count_minus).setEnabled(enabled);
        findViewById(R.id.driver_count_plus).setEnabled(enabled);
        findViewById(R.id.driver_count_edit).setEnabled(enabled);
        countInput.setEnabled(enabled);

        String text = String.valueOf(passengerCount);
        if (!text.equals(countInput.getText().toString())) {
            countInput.setText(text);
            countInput.setSelection(text.length());
        }
        showSeatInfo(passengerCount);
        showStopInfo();
        statusBadge.setText(current != null && current.completed
                ? R.string.driver_status_completed : R.string.driver_status_running);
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
