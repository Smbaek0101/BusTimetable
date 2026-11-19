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
    static final class Trip {
        int dispatchId;
        int vehicleSeq;
        String label;
        String lastTime;
        final List<String> stops = new ArrayList<>();   // 경유지까지 포함한 운행 순서 정거장 (pathStops)
        final List<String> legs = new ArrayList<>();
        final List<Boolean> waypoint = new ArrayList<>(); // true = 정차하지 않고 지나가는 경유지
        final List<String> times = new ArrayList<>();     // 예정 시각 HH:mm (없으면 null)
        int passengers;
        int stopIndex;
        int alternateStopIndex = -1;  // 방향 미상 보고에서 같은 정거장의 다른 운행 단계
        long reportVersion;
        boolean saving;

        String station() {
            return stops.isEmpty() || stopIndex < 0 ? null : stops.get(stopIndex);
        }

        String leg() {
            return stops.isEmpty() || stopIndex < 0 || alternateStopIndex >= 0 ? null : legs.get(stopIndex);
        }

        void restoreStop(String station, String leg) {
            stopIndex = -1;
            alternateStopIndex = -1;
            for (int i = 0; i < stops.size(); i++) {
                if (!stops.get(i).equals(station)) continue;
                String candidate = legs.get(i);
                if (leg != null && !leg.isEmpty() && !leg.equals(candidate)) continue;
                if (stopIndex < 0) {
                    stopIndex = i;
                } else if (!candidate.equals(legs.get(stopIndex))) {
                    alternateStopIndex = i;
                    break;
                }
            }
        }

        boolean moveStop(int delta) {
            if (stops.isEmpty() || delta == 0) return false;
            if (alternateStopIndex >= 0) {
                if (delta > 0) stopIndex = alternateStopIndex;
                alternateStopIndex = -1;
                return true;
            }
            if (stopIndex < 0 && delta < 0) return false;
            int next = Math.max(0, Math.min(stopIndex + delta, stops.size() - 1));
            if (stopIndex == next) return false;
            stopIndex = next;
            return true;
        }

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

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Trip> trips = new ArrayList<>();
    private Trip current;                 // 선택한 운행 (없으면 null)
    private String emptyMessage;          // 운행이 없을 때 목록에 보여줄 문구
    private int capacity = DEFAULT_CAPACITY;
    private long reportVersion;
    private long tripsRequestId;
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
        }
    };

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
        final long requestId = ++tripsRequestId;
        final long versionAtRequest = reportVersion;
        ShuttleClient.getInstance().request("GET_MY_TRIPS", new JSONObject(), new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject data) {
                if (isFinishing() || isDestroyed() || requestId != tripsRequestId) return;
                applyTrips(data, versionAtRequest);
            }

            @Override
            public void onError(String code, String message, String field) {
                if (isFinishing() || isDestroyed() || requestId != tripsRequestId) return;
                if (trips.isEmpty()) {
                    emptyMessage = getString(R.string.driver_trips_failed);
                    showTripList();
                    render();
                }
                Toast.makeText(DriverActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static Trip findTrip(List<Trip> list, String key) {
        for (Trip t : list) {
            if (t.key().equals(key)) return t;
        }
        return null;
    }

    private void applyTrips(JSONObject data, long versionAtRequest) {
        if (!data.isNull("capacity")) capacity = Math.max(1, data.optInt("capacity", capacity));

        String keepKey = current != null ? current.key() : null;
        List<Trip> previous = new ArrayList<>(trips);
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
                    t.stops.add(po.optString("station"));
                    t.legs.add(po.isNull("leg") ? "" : po.optString("leg"));
                    t.waypoint.add(!po.optBoolean("stop", true));
                    t.times.add(po.isNull("time") ? null : po.optString("time", null));
                }
            } else {
                JSONArray stops = o.optJSONArray("stops");
                for (int s = 0; stops != null && s < stops.length(); s++) {
                    JSONObject so = stops.optJSONObject(s);
                    if (so == null || "SKIP".equals(so.optString("status"))) continue;
                    t.stops.add(so.optString("station"));
                    t.legs.add("");
                    t.waypoint.add("PASS_THROUGH".equals(so.optString("status")));
                    t.times.add(so.isNull("time") ? null : so.optString("time", null));
                }
            }
            JSONObject last = o.optJSONObject("lastReport");
            if (last != null) {
                t.passengers = Math.min(last.optInt("passengers", 0), capacity);
                t.restoreStop(last.isNull("station") ? null : last.optString("station"),
                        last.isNull("leg") ? null : last.optString("leg"));
            }
            Trip prior = findTrip(previous, t.key());
            if (prior != null) {
                t.reportVersion = prior.reportVersion;
                t.saving = prior.saving;
                // 조회보다 늦게 편집·저장한 값은 이전 서버 스냅샷으로 덮어쓰지 않는다.
                if (prior.saving || prior.reportVersion > versionAtRequest) {
                    t.passengers = Math.min(prior.passengers, capacity);
                    t.restoreStop(prior.station(), prior.leg());
                }
            }
            trips.add(t);
        }

        if (trips.isEmpty()) {
            String operation = data.optString("operation", "NORMAL");
            emptyMessage = "NO_SERVICE".equals(operation)
                    ? getString(R.string.driver_no_service_format, data.optString("reason", ""))
                    : getString(R.string.driver_no_trips);
            current = null;
            updatedAtView.setText(null);
            showTripList();
            render();
            return;
        }

        // 보고 있던 운행이 그대로 있으면 유지하고, 아니면 지금 시각 이후 첫 운행을 선택한다.
        Trip pick = findTrip(trips, keepKey);
        boolean sameTrip = pick != null;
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
        if (sameTrip) {
            current = pick;
            selectSpinner(pick);
            render();
        } else {
            selectTrip(pick);
        }
    }

    /** 운행을 고르면 그 운행의 마지막 저장 값(탑승 인원, 현재 정거장)을 화면에 보여줌 */
    private void selectTrip(Trip trip) {
        current = trip;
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
        final long version = ++reportVersion;
        trip.reportVersion = version;
        trip.saving = true;
        final int passengers = trip.passengers;
        final String station = trip.station();
        final String leg = trip.leg();
        pendingReport = () -> {
            pendingReport = null;
            sendReport(trip, version, passengers, station, leg);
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

    private Trip finishReport(String key, long version) {
        Trip trip = findTrip(trips, key);
        if (trip == null || trip.reportVersion != version) return null;
        trip.saving = false;
        trip.reportVersion = ++reportVersion;
        return trip;
    }

    private void sendReport(Trip trip, long version, int passengers, String station, String leg) {
        JSONObject data = new JSONObject();
        try {
            data.put("dispatchId", trip.dispatchId);
            data.put("vehicleSeq", trip.vehicleSeq);
            data.put("passengers", passengers);
            if (station != null) data.put("station", station);
            if (leg != null && !leg.isEmpty()) data.put("leg", leg);
        } catch (JSONException ignored) {
        }
        ShuttleClient.getInstance().request("REPORT_STATUS", data, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject res) {
                if (isFinishing() || isDestroyed()) return;
                Trip saved = finishReport(trip.key(), version);
                if (saved == null || saved != current) return;
                String updated = res.optString("updatedAt", "");
                updatedAtView.setText(getString(R.string.driver_updated_at_format,
                        updated.length() >= 19 ? updated.substring(11) : updated));
            }

            @Override
            public void onError(String code, String message, String field) {
                if (isFinishing() || isDestroyed()) return;
                Trip failed = finishReport(trip.key(), version);
                if ("FORBIDDEN".equals(code)) loadTrips();
                if (failed == null || failed != current) return;
                updatedAtView.setText(getString(R.string.driver_report_failed, message));
                Toast.makeText(DriverActivity.this, message, Toast.LENGTH_LONG).show();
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

        int next = current.passengers + delta;
        if (next < 0) return;
        if (next > capacity) {
            Toast.makeText(this, getString(R.string.driver_capacity_exceeded, capacity),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        current.passengers = next;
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
            if (typed != current.passengers) {
                current.passengers = typed;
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
        if (current == null || !current.moveStop(delta)) return;
        render();
        scheduleReport();
    }

    /** 정거장 부가 정보: 경유지면 "경유", 예정 시각이 있으면 "08:25 예정", 없으면 null */
    private String stopDetail(Trip trip, int index) {
        String detail = null;
        if (trip.waypoint.get(index)) detail = getString(R.string.driver_stop_waypoint);
        else if (trip.times.get(index) != null) detail = getString(R.string.driver_stop_time_format, trip.times.get(index));

        String leg = trip.legs.get(index);
        if (leg.isEmpty()) return detail;
        String direction = getString("TO_CAMPUS".equals(leg)
                ? R.string.driver_leg_to_campus : R.string.driver_leg_from_campus);
        return detail == null ? direction : direction + " · " + detail;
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
        int stopIndex = current.stopIndex;
        if (stopIndex < 0) {
            currentStopView.setText(R.string.driver_stop_unreported);
            stopProgressView.setText(null);
            nextStopView.setText(getString(R.string.driver_next_stop_format, stops.get(0)));
            prevStopButton.setEnabled(false);
            nextStopButton.setEnabled(true);
            return;
        }
        currentStopView.setText(stops.get(stopIndex));
        if (current.alternateStopIndex >= 0) {
            stopProgressView.setText(R.string.driver_leg_unknown);
            nextStopView.setText(getString(R.string.driver_choose_leg,
                    stopDetail(current, stopIndex), stopDetail(current, current.alternateStopIndex)));
            prevStopButton.setEnabled(true);
            nextStopButton.setEnabled(true);
            return;
        }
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
    }

    // ------------------------------------------------------------------
    // 화면 전환
    // ------------------------------------------------------------------

    /** 게시글 작성 -> 분실물 등록 화면 */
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

        int passengerCount = enabled ? current.passengers : 0;
        String text = String.valueOf(passengerCount);
        if (!text.equals(countInput.getText().toString())) {
            countInput.setText(text);
            countInput.setSelection(text.length());
        }
        showSeatInfo(passengerCount);
        showStopInfo();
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
