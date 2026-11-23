package com.example.sunmoonbustimetable;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.SimpleDateFormat;
import java.util.Date;

public class BusDetailActivity extends AppCompatActivity {
    private static final String EXTRA_TRIP_ID = "trip_id";

    private final SimpleDateFormat timeFormat = BusRepository.dateFormat("HH:mm");

    private LinearLayout stopList;
    private TextView updatedAt;
    private TextView refreshCountdown;
    private TextView refreshError;
    private BusRefresh<BusTrip> refresh;

    static Intent createIntent(Context context, String tripId) {
        return new Intent(context, BusDetailActivity.class).putExtra(EXTRA_TRIP_ID, tripId);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_bus_detail);
        applyInsets(findViewById(R.id.bus_detail_root));
        bindViews();
        setupRefresh(getIntent().getStringExtra(EXTRA_TRIP_ID));
    }

    private BusRoute route;

    // 서버 실시간 알림: 이 노선의 기사 보고·시간표 변경 → 바로 새로 고침
    private final ShuttleClient.EventListener serverEvents = (event, data) -> {
        if (("BUS_STATUS".equals(event) || "SCHEDULE_UPDATED".equals(event))
                && (route == null || BusRepository.isForLine(data, route))) {
            refresh.refreshFromEvent();
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        refresh.start();
        ShuttleClient.getInstance().addEventListener(serverEvents);
    }

    @Override
    protected void onPause() {
        ShuttleClient.getInstance().removeEventListener(serverEvents);
        refresh.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        refresh.close();
        super.onDestroy();
    }

    private void applyInsets(View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    private void bindViews() {
        stopList = findViewById(R.id.bus_detail_stop_list);
        updatedAt = findViewById(R.id.bus_detail_updated_at);
        refreshCountdown = findViewById(R.id.bus_detail_refresh_countdown);
        refreshError = findViewById(R.id.bus_detail_refresh_error);
        findViewById(R.id.bus_detail_back).setOnClickListener(view -> finish());
        findViewById(R.id.bus_detail_refresh).setOnClickListener(view -> refresh.refreshNow());
    }

    private void setupRefresh(String tripId) {
        BusRepository repository = new BusRepository(this);
        // 운행 ID "날짜/노선키/회차키" 에서 노선 (실시간 알림 거르기용)
        String[] parts = tripId == null ? new String[0] : tripId.split("/");
        route = parts.length >= 2 ? BusRoute.fromKey(parts[1]) : null;
        refresh = new BusRefresh<>(new DataCallback<BusTrip>() {
            @Override
            public void onSuccess(BusTrip trip) {
                showTrip(trip);
                // 서버 시간표인지, 서버 연결 실패로 앱 내장 예비 시간표인지 표시
                String savedAt = repository.getOfflineSavedAt();
                setText(R.id.bus_detail_source, repository.isLastFromServer()
                        ? getString(R.string.bus_schedule_source_server)
                        : savedAt != null ? getString(R.string.bus_schedule_source_cached, ServerConfig.getHost(), savedAt)
                        : getString(R.string.bus_schedule_source_offline, ServerConfig.getHost()));
                refreshError.setVisibility(View.GONE);
                updatedAt.setText(getString(R.string.bus_last_checked, timeFormat.format(new Date())));
            }

            @Override
            public void onError(Exception error) {
                Log.e("BusDetailActivity", "Unable to read the bus trip", error);
                refreshError.setVisibility(View.VISIBLE);
            }
        }, this::showRefreshCountdown);
        refresh.setQuery(() -> repository.loadTrip(tripId));
    }

    private void showTrip(BusTrip trip) {
        findViewById(R.id.bus_detail_summary).setVisibility(trip == null ? View.GONE : View.VISIBLE);
        stopList.removeAllViews();
        if (trip == null) {
            showStopStatus(R.string.bus_trip_not_found);
            return;
        }
        showSummary(trip);
        showStops(trip);
    }

    private void showSummary(BusTrip trip) {
        setText(R.id.bus_detail_route,
                getString(R.string.bus_trip_direction, trip.origin(), trip.destination()));
        setText(R.id.bus_detail_departure_time,
                getString(R.string.bus_planned_departure, timeFormat.format(new Date(trip.departureAt))));
        setOptionalText(R.id.bus_detail_live, trip.liveText(this));
        // 기사용: 이 운행으로 바로 시작 (서버 시간표일 때만. 학생 눈에 띄지 않게 맨 아래 작은 링크)
        TextView startDriving = findViewById(R.id.bus_detail_start_driving);
        startDriving.setVisibility(trip.dispatchId == null ? View.GONE : View.VISIBLE);
        startDriving.setOnClickListener(trip.dispatchId == null ? null
                : view -> startActivity(DriverActivity.createStartIntent(this, trip.dispatchId)));
        setOptionalText(R.id.bus_detail_tags, trip.tagText());
        // 차량 정보는 보내지 않으므로(학생에게 차량번호 비공개) 비어 있으면 숨김
        TextView vehicle = findViewById(R.id.bus_detail_vehicle_name);
        vehicle.setVisibility(trip.vehicleName.isEmpty() ? View.GONE : View.VISIBLE);
        vehicle.setText(trip.vehicleName);
        Integer seats = trip.remainingSeats();
        CharSequence seatText;
        if (seats != null) {
            seatText = seats == 0 ? getText(R.string.bus_full) : getString(R.string.bus_remaining_seats, seats);
        } else if (trip.live == BusTrip.Live.DONE) {
            seatText = getText(R.string.bus_trip_done);
        } else if (trip.isOnTheWay(System.currentTimeMillis())) {
            seatText = trip.plannedCapacity != null && trip.plannedCapacity > 0
                    ? getString(R.string.bus_detail_running, trip.plannedCapacity) : getText(R.string.bus_running);
        } else if (trip.plannedCapacity != null && trip.plannedCapacity > 0) {
            seatText = getString(R.string.bus_detail_before_departure, trip.plannedCapacity);
        } else {
            seatText = getText(R.string.bus_seats_unknown);
        }
        setText(R.id.bus_detail_remaining_seats, seatText);
        TextView occupancy = findViewById(R.id.bus_detail_passenger_count);
        occupancy.setVisibility(seats == null ? View.GONE : View.VISIBLE);
        if (seats != null) {
            occupancy.setText(getString(R.string.bus_occupancy, trip.passengerCount, trip.capacity));
        }
    }

    private void showStops(BusTrip trip) {
        boolean delayed = trip.isDelayed(System.currentTimeMillis()) && trip.live == BusTrip.Live.WAITING;
        showStopStatus(delayed ? R.string.bus_detail_delayed
                : trip.recentStopIndex < 0 ? R.string.bus_arrival_unknown : 0);
        for (int index = 0; index < trip.stops.size(); index++) {
            stopList.addView(createStopRow(trip, index));
        }
    }

    private View createStopRow(BusTrip trip, int index) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_bus_stop, stopList, false);
        TextView name = row.findViewById(R.id.bus_stop_name);
        name.setText(trip.stops.get(index));
        // 정류장별 예정 시각 (서버 시간표일 때만)
        String time = trip.stopTimes == null ? null : trip.stopTimes.get(index);
        TextView timeText = row.findViewById(R.id.bus_stop_time);
        timeText.setVisibility(time == null ? View.GONE : View.VISIBLE);
        timeText.setText(time);
        row.findViewById(R.id.bus_stop_line_before)
                .setVisibility(index == 0 ? View.INVISIBLE : View.VISIBLE);
        row.findViewById(R.id.bus_stop_line_after)
                .setVisibility(index == trip.stops.size() - 1 ? View.INVISIBLE : View.VISIBLE);

        if (index == trip.recentStopIndex) {
            markRecentStop(row);
        } else if (index < trip.recentStopIndex) {
            row.findViewById(R.id.bus_stop_marker).setBackgroundResource(R.drawable.bus_stop_marker_passed);
            name.setAlpha(0.65f);
        } else if (trip.recentStopIndex >= 0 && index == trip.recentStopIndex + 1) {
            showRowStatus(row, R.string.bus_detail_next_stop);
        }
        return row;
    }

    private void markRecentStop(View row) {
        row.setBackgroundResource(R.drawable.bus_stop_recent_background);
        ImageView marker = row.findViewById(R.id.bus_stop_marker);
        marker.setVisibility(View.INVISIBLE);
        row.findViewById(R.id.bus_stop_recent_marker).setVisibility(View.VISIBLE);
        showRowStatus(row, R.string.bus_detail_recent_stop);
    }

    private void showRowStatus(View row, int message) {
        TextView status = row.findViewById(R.id.bus_stop_status);
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private void showStopStatus(int message) {
        TextView status = findViewById(R.id.bus_detail_stop_status);
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
    }

    private void showRefreshCountdown(int seconds) {
        refreshCountdown.setText(seconds == 0 ? getString(R.string.bus_refresh_loading)
                : getString(R.string.bus_refresh_countdown, seconds));
    }

    private void setText(int id, CharSequence value) {
        TextView text = findViewById(id);
        text.setText(value);
    }

    /** 값이 없으면 칸을 숨김 */
    private void setOptionalText(int id, CharSequence value) {
        TextView text = findViewById(id);
        text.setText(value);
        text.setVisibility(value == null || value.length() == 0 ? View.GONE : View.VISIBLE);
    }
}
