package com.example.sunmoonbustimetable;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

final class HomeEvent {
    private static final String PREFERENCES = "bus_home";
    private static final String SELECTED_ROUTE = "selected_route";
    private static final String SELECTED_DIRECTION = "selected_direction";
    private static final String SELECTED_SORT = "selected_sort";

    /** 방향 필터 (관리자 프로그램의 전체 / 등교 / 하교) */
    private enum Direction { ALL, TO_CAMPUS, FROM_CAMPUS }

    /** 정렬 기준 (관리자 프로그램의 출발시간순 / 순번순) */
    private enum SortOrder { TIME, TURN }

    private final SimpleDateFormat timeFormat = BusRepository.dateFormat("HH:mm");

    private View screen;
    private Context context;
    private SharedPreferences preferences;
    private BusRoute selectedRoute;
    private BusRepository repository;
    private BusRefresh<List<BusTrip>> refresh;
    private TextView routeButton;
    private TextView updatedAt;
    private TextView refreshCountdown;
    private TextView timetableStatus;
    private LinearLayout timetable;
    private TextView sortButton;
    private MaterialButtonToggleGroup directionFilter;

    private Direction direction = Direction.ALL;
    private SortOrder sortOrder = SortOrder.TIME;
    private List<BusTrip> loadedTrips;   // 마지막으로 불러온 오늘 운행 (필터·정렬을 바꿔도 다시 읽지 않고 재사용)

    void setup(View homeScreen) {
        screen = homeScreen;
        context = screen.getContext();
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        repository = new BusRepository(context);
        direction = readEnum(Direction.class, preferences.getString(SELECTED_DIRECTION, null), Direction.ALL);
        sortOrder = readEnum(SortOrder.class, preferences.getString(SELECTED_SORT, null), SortOrder.TIME);
        bindViews();
        setupFilters();
        setupRefresh();
        updateDriverButton();
        showRoute(BusRoute.fromKey(preferences.getString(SELECTED_ROUTE, null)));
    }

    // 서버 실시간 알림: 기사 보고(BUS_STATUS)·관리자 시간표 변경(SCHEDULE_UPDATED) → 보고 있는 노선이면 바로 새로 고침
    private final ShuttleClient.EventListener serverEvents = (event, data) -> {
        if (("BUS_STATUS".equals(event) || "SCHEDULE_UPDATED".equals(event))
                && selectedRoute != null && BusRepository.isForLine(data, selectedRoute)) {
            refresh.refreshFromEvent();
        }
    };

    void resume() {
        refresh.start();
        updateDriverButton();
        ShuttleClient.getInstance().addEventListener(serverEvents);
    }

    /** 기사가 로그인해 있으면 "기사 화면"(바로 이동), 아니면 "기사 로그인" */
    void updateDriverButton() {
        TextView button = screen.findViewById(R.id.bus_home_driver_login);
        if (button == null) return;
        button.setText(ShuttleClient.getInstance().getSession() != null
                ? R.string.driver_screen_link : R.string.driver_login_link);
    }

    void pause() {
        ShuttleClient.getInstance().removeEventListener(serverEvents);
        refresh.stop();
    }

    void close() {
        refresh.close();
    }

    private void bindViews() {
        routeButton = screen.findViewById(R.id.bus_home_route_selector);
        updatedAt = screen.findViewById(R.id.bus_home_updated_at);
        refreshCountdown = screen.findViewById(R.id.bus_home_refresh_countdown);
        timetableStatus = screen.findViewById(R.id.bus_home_timetable_status);
        timetable = screen.findViewById(R.id.bus_home_timetable_container);
        routeButton.setOnClickListener(this::openRouteMenu);
        screen.findViewById(R.id.bus_home_refresh).setOnClickListener(view -> refresh.refreshNow());
        // "선문대 셔틀" 제목 길게 누르기 → 서버 주소 변경 (시연 때 서버 PC 주소가 바뀌어도 다시 빌드하지 않도록)
        screen.findViewById(R.id.bus_home_title).setOnLongClickListener(view -> {
            ServerAddressDialog.show(context, () -> {
                updateDriverButton();
                refresh.refreshFromEvent();
            });
            return true;
        });
    }

    private void setupFilters() {
        sortButton = screen.findViewById(R.id.bus_home_sort_selector);
        directionFilter = screen.findViewById(R.id.bus_home_direction_filter);

        directionFilter.check(direction == Direction.TO_CAMPUS ? R.id.bus_home_direction_to_campus
                : direction == Direction.FROM_CAMPUS ? R.id.bus_home_direction_from_campus
                : R.id.bus_home_direction_all);
        directionFilter.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            direction = checkedId == R.id.bus_home_direction_to_campus ? Direction.TO_CAMPUS
                    : checkedId == R.id.bus_home_direction_from_campus ? Direction.FROM_CAMPUS
                    : Direction.ALL;
            preferences.edit().putString(SELECTED_DIRECTION, direction.name()).apply();
            renderTrips();
        });

        sortButton.setText(sortOrder == SortOrder.TURN ? R.string.bus_sort_turn : R.string.bus_sort_time);
        sortButton.setOnClickListener(anchor -> {
            PopupMenu menu = new PopupMenu(context, anchor);
            menu.inflate(R.menu.bus_sort);
            menu.getMenu().findItem(sortOrder == SortOrder.TURN ? R.id.bus_sort_turn : R.id.bus_sort_time)
                    .setChecked(true);
            menu.setOnMenuItemClickListener(item -> {
                sortOrder = item.getItemId() == R.id.bus_sort_turn ? SortOrder.TURN : SortOrder.TIME;
                preferences.edit().putString(SELECTED_SORT, sortOrder.name()).apply();
                sortButton.setText(sortOrder == SortOrder.TURN ? R.string.bus_sort_turn : R.string.bus_sort_time);
                renderTrips();
                return true;
            });
            menu.show();
        });
    }

    private static <E extends Enum<E>> E readEnum(Class<E> type, String name, E fallback) {
        if (name == null) return fallback;
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private void setupRefresh() {
        refresh = new BusRefresh<>(new DataCallback<List<BusTrip>>() {
            @Override
            public void onSuccess(List<BusTrip> trips) {
                showTrips(trips);
                updatedAt.setText(context.getString(R.string.bus_last_checked, timeFormat.format(new Date())));
            }

            @Override
            public void onError(Exception error) {
                Log.e("HomeEvent", "Unable to read the bus timetable", error);
                showTimetableStatus(R.string.bus_schedule_error);
            }
        }, this::showRefreshCountdown);
    }

    private void openRouteMenu(View anchor) {
        PopupMenu menu = new PopupMenu(context, anchor);
        menu.inflate(R.menu.bus_routes);
        menu.getMenu().findItem(selectedRoute.menuId).setChecked(true);
        menu.setOnMenuItemClickListener(item -> {
            BusRoute route = BusRoute.fromMenuId(item.getItemId());
            if (route == null) return false;
            if (route != selectedRoute) {
                preferences.edit().putString(SELECTED_ROUTE, route.key).apply();
                showRoute(route);
            } else {
                refresh.refreshNow();
            }
            return true;
        });
        menu.show();
    }

    // 지나간 운행은 접어 두고 "지난 운행 N건 보기"로 펼침 (노선을 바꾸면 다시 접힘)
    private boolean showPastTrips;
    // 지금부터 1시간 넘게 남은 운행은 접어 둠 (목록 아래 "이후 운행 N건 더 보기")
    private static final long LATER_WINDOW_MILLIS = 60 * 60_000L;
    private boolean showLaterTrips;
    // 시간표에서 눌러 메인 카드에 띄운 운행 (null = 다음 버스). 노선을 바꾸거나 목록에서 사라지면 해제
    private String pinnedTripId;

    private void showRoute(BusRoute route) {
        selectedRoute = route;
        showPastTrips = false;
        showLaterTrips = false;
        routeButton.setText(route.labelId);
        loadedTrips = null;
        updateNextBus(null, 0);
        timetable.removeAllViews();
        showTimetableStatus(0);
        updatedAt.setText(null);
        refresh.setQuery(() -> repository.loadTodayTrips(route));
    }

    private void showTrips(List<BusTrip> trips) {
        loadedTrips = trips;
        // 서버 시간표인지, 서버에 연결하지 못해 앱 내장 예비 시간표를 보여주는지 표시
        TextView source = screen.findViewById(R.id.bus_home_source);
        String savedAt = repository.getOfflineSavedAt();
        source.setText(repository.isLastFromServer() ? context.getString(R.string.bus_schedule_source_server)
                : savedAt != null ? context.getString(R.string.bus_home_source_cached, ServerConfig.getHost(), savedAt)
                : context.getString(R.string.bus_home_source_offline, ServerConfig.getHost()));
        renderTrips();
    }

    /** 불러온 오늘 운행에 방향 필터와 정렬을 적용해 "다음 버스" 카드와 목록을 다시 그림 */
    private void renderTrips() {
        if (loadedTrips == null) return;
        long now = System.currentTimeMillis();

        List<BusTrip> trips = new ArrayList<>();
        for (BusTrip trip : loadedTrips) {
            if (direction == Direction.TO_CAMPUS && !trip.toCampus) continue;
            if (direction == Direction.FROM_CAMPUS && trip.toCampus) continue;
            trips.add(trip);
        }
        if (sortOrder == SortOrder.TURN) {
            // 순번순: 같은 순번이면 먼저 출발하는 쪽(하교 → 등교)이 앞
            trips.sort(Comparator.<BusTrip>comparingInt(trip -> trip.turn)
                    .thenComparingLong(trip -> trip.departureAt));
        } else {
            trips.sort(Comparator.comparingLong(trip -> trip.departureAt));
        }

        // 다음 버스는 정렬과 상관없이 "선택한 방향 중 가장 빨리 출발하는 운행"
        BusTrip nextBus = findNextBus(trips, now);
        // 시간표에서 고른 운행이 있으면 메인 카드에 그 운행을 띄움
        BusTrip pinned = null;
        for (BusTrip trip : trips) {
            if (trip.id.equals(pinnedTripId)) pinned = trip;
        }
        if (pinned == null || pinned == nextBus) pinnedTripId = null;
        BusTrip shown = pinnedTripId != null ? pinned : nextBus;
        updateNextBus(shown, now);
        setText(R.id.bus_home_card_label, context.getText(pinnedTripId != null
                ? R.string.home_selected_bus : R.string.home_next_bus));
        View unpin = screen.findViewById(R.id.bus_home_unpin);
        unpin.setVisibility(pinnedTripId != null ? View.VISIBLE : View.GONE);
        unpin.setOnClickListener(view -> {
            pinnedTripId = null;
            renderTrips();
        });
        if (shown == null && !trips.isEmpty()) {
            setText(R.id.bus_home_countdown, context.getText(R.string.bus_no_departures_left));
        }

        if (loadedTrips.isEmpty()) showTimetableStatus(R.string.bus_no_trips_today);
        else showTimetableStatus(trips.isEmpty() ? R.string.bus_no_trips_filtered : 0);

        timetable.removeAllViews();
        int pastCount = 0;
        for (BusTrip trip : trips) {
            if (trip.isFinished(now)) pastCount++;   // 도착 시각 기준 (출발했어도 도착 전이면 목록에 남김)
        }
        if (pastCount > 0) timetable.addView(createPastToggle(pastCount));
        int laterCount = 0;
        for (BusTrip trip : trips) {
            if (!showPastTrips && trip.isFinished(now)) continue;
            // 1시간 넘게 남은 운행은 접음. 메인 카드에 보이는 운행(다음 버스·선택한 버스)은 항상 목록에 남김
            if (isLater(trip, now) && trip != shown) {
                laterCount++;
                if (!showLaterTrips) continue;
            }
            timetable.addView(createTripRow(trip, trip == shown, now));
        }
        if (laterCount > 0) timetable.addView(createLaterToggle(laterCount));
    }

    /** 지금부터 1시간 넘게 지나야 출발하는 운행 */
    private static boolean isLater(BusTrip trip, long now) {
        return trip.departureAt - now > LATER_WINDOW_MILLIS;
    }

    /** 목록 맨 아래 "이후 운행 20건 더 보기 ▼ / 이후 운행 접기 ▲" */
    private View createLaterToggle(int count) {
        TextView toggle = new TextView(context);
        toggle.setText(showLaterTrips ? context.getString(R.string.bus_later_hide)
                : context.getString(R.string.bus_later_show, count));
        toggle.setTextColor(context.getColor(R.color.tab_selected));
        toggle.setTextSize(14);
        toggle.setGravity(android.view.Gravity.CENTER);
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        toggle.setPadding(pad, pad, pad, pad);
        toggle.setOnClickListener(view -> {
            showLaterTrips = !showLaterTrips;
            renderTrips();
        });
        return toggle;
    }

    /** 목록 맨 위 "지난 운행 12건 보기 ▼ / 지난 운행 접기 ▲" */
    private View createPastToggle(int count) {
        TextView toggle = new TextView(context);
        toggle.setText(showPastTrips ? context.getString(R.string.bus_past_hide)
                : context.getString(R.string.bus_past_show, count));
        toggle.setTextColor(context.getColor(R.color.tab_selected));
        toggle.setTextSize(14);
        toggle.setGravity(android.view.Gravity.CENTER);
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        toggle.setPadding(pad, pad, pad, pad);
        toggle.setOnClickListener(view -> {
            showPastTrips = !showPastTrips;
            renderTrips();
        });
        return toggle;
    }

    /** 다음 버스: 아직 탈 수 있는 운행 중 가장 이른 것 (예정 시각이 지났어도 기사 보고상 아직 오는 중이면 포함) */
    private BusTrip findNextBus(List<BusTrip> trips, long now) {
        BusTrip next = null;
        for (BusTrip trip : trips) {
            if (trip.isStillComing(now) && (next == null || trip.departureAt < next.departureAt)) next = trip;
        }
        return next;
    }

    private void updateNextBus(BusTrip trip, long now) {
        View card = screen.findViewById(R.id.bus_home_next_bus_card);
        card.setOnClickListener(trip == null ? null : view -> openTrip(trip));
        card.setClickable(trip != null);
        card.setFocusable(trip != null);
        setText(R.id.bus_home_route_name, trip == null ? null :
                context.getString(R.string.bus_trip_direction, trip.origin(), trip.destination()));
        setText(R.id.bus_home_departure_time, trip == null ? null : formatTime(trip));
        setText(R.id.bus_home_countdown, trip == null ? null : departureCountdown(trip, now));
        setOptionalText(R.id.bus_home_live, trip == null ? null : trip.liveText(context));
        setOptionalText(R.id.bus_home_tags, trip == null ? null : trip.tagText());
        screen.findViewById(R.id.bus_home_detail_hint).setVisibility(trip == null ? View.GONE : View.VISIBLE);
        // 기사가 보고한 탑승 인원 (출발 전 출발지에서 미리 탄 인원 포함)
        setText(R.id.bus_home_seat_label, trip != null && trip.remainingSeats() != null
                ? context.getString(R.string.home_seats_with_boarded, trip.passengerCount)
                : context.getString(R.string.home_remaining_seats));
        setText(R.id.bus_home_remaining_seats, trip == null ? null
                : trip.isOnTheWay(now) && trip.remainingSeats() == null ? context.getString(R.string.bus_running)
                : seatText(trip, true));
        // 운행 중이면 "/ 45석"(남은 좌석 옆), 운행 전이면 "정원 45석"
        String capacityText = null;
        if (trip != null && trip.capacity != null && trip.capacity > 0) {
            capacityText = context.getString(R.string.bus_total_seats, trip.capacity);
        } else if (trip != null && trip.remainingSeats() == null && trip.live != BusTrip.Live.DONE
                && trip.plannedCapacity != null && trip.plannedCapacity > 0) {
            capacityText = context.getString(R.string.bus_planned_capacity, trip.plannedCapacity);
        }
        setText(R.id.bus_home_capacity, capacityText);
        updateSeatProgress(trip);
    }

    private void updateSeatProgress(BusTrip trip) {
        ProgressBar progress = screen.findViewById(R.id.bus_home_seat_progress);
        boolean hasSeatData = trip != null && trip.remainingSeats() != null;
        progress.setVisibility(hasSeatData ? View.VISIBLE : View.GONE);
        if (hasSeatData) {
            int percent = Math.round(100f * trip.passengerCount / trip.capacity);
            progress.setProgress(Math.min(100, percent));
        }
    }

    private View createTripRow(BusTrip trip, boolean isNext, long now) {
        View row = LayoutInflater.from(context).inflate(R.layout.item_bus_trip, timetable, false);
        ((TextView) row.findViewById(R.id.bus_trip_departure_time)).setText(formatTime(trip));
        String route = context.getString(R.string.bus_trip_direction, trip.origin(), trip.destination());
        // 관리자 시간표의 "순번" 열처럼 회차 번호를 앞에 표시
        ((TextView) row.findViewById(R.id.bus_trip_direction)).setText(trip.turn == Integer.MAX_VALUE ? route
                : context.getString(R.string.bus_trip_turn, trip.turn) + " · " + route);
        TextView live = row.findViewById(R.id.bus_trip_live);
        String liveText = trip.liveText(context);
        live.setVisibility(liveText == null ? View.GONE : View.VISIBLE);
        live.setText(liveText);
        TextView tags = row.findViewById(R.id.bus_trip_tags);
        String tagText = trip.tagText();
        tags.setVisibility(tagText == null ? View.GONE : View.VISIBLE);
        tags.setText(tagText);
        TextView seats = row.findViewById(R.id.bus_trip_remaining_seats);
        if (trip.isDelayed(now)) {
            seats.setText(trip.live == BusTrip.Live.WAITING ? R.string.bus_delayed_coming : R.string.bus_at_origin);
        } else if (trip.isOnTheWay(now) && trip.remainingSeats() == null) {
            seats.setText(R.string.bus_running);   // 출발 후 도착 전 (기사 보고가 있으면 남은 좌석)
        } else if (trip.remainingSeats() != null && trip.passengerCount != null) {
            seats.setText(context.getString(R.string.bus_seats_with_boarded, seatText(trip, false), trip.passengerCount));
        } else {
            seats.setText(seatText(trip, false));
        }
        if (isNext) row.setBackgroundResource(R.drawable.bus_stop_recent_background);
        if (trip.isFinished(now)) row.setAlpha(0.58f);   // 도착까지 끝난 운행만 흐리게 (운행 중인 버스는 또렷하게)
        // 누르면 메인 카드에 이 운행을 띄움, [상세] 버튼은 바로 상세 화면
        row.setOnClickListener(view -> pinTrip(trip));
        row.findViewById(R.id.bus_trip_detail).setOnClickListener(view -> openTrip(trip));
        row.setFocusable(true);
        return row;
    }

    private String formatTime(BusTrip trip) {
        return timeFormat.format(new Date(trip.departureAt));
    }

    private void pinTrip(BusTrip trip) {
        pinnedTripId = trip.id;
        renderTrips();
        View scroll = screen.findViewById(R.id.bus_home_scroll);
        if (scroll instanceof android.widget.ScrollView) ((android.widget.ScrollView) scroll).smoothScrollTo(0, 0);
    }

    private String departureCountdown(BusTrip trip, long now) {
        // 시간표에서 고른 운행은 이미 출발했거나 끝났을 수 있음
        if (trip.isFinished(now)) return context.getString(R.string.bus_trip_done);
        if (trip.isOnTheWay(now)) {
            return context.getString(R.string.bus_card_on_the_way, timeFormat.format(new Date(trip.arrivalAt)));
        }
        // 예정 시각이 지났지만 기사 보고상 아직 출발지를 떠나지 않은 버스
        if (trip.isDelayed(now)) {
            return context.getString(trip.live == BusTrip.Live.WAITING ? R.string.bus_delayed_countdown : R.string.bus_at_origin_now);
        }
        long remaining = trip.departureAt - now;
        if (remaining <= 0) return context.getString(R.string.bus_departing_now);
        return context.getString(R.string.bus_departure_minutes, (remaining + 59_999) / 60_000);
    }

    /** 남은 좌석. 기사 보고가 없으면 운행 전 정원, 운행이 끝났으면 "운행 종료" */
    private String seatText(BusTrip trip, boolean card) {
        Integer seats = trip.remainingSeats();
        if (seats == null) {
            if (trip.live == BusTrip.Live.DONE) return context.getString(R.string.bus_trip_done);
            if (trip.plannedCapacity != null && trip.plannedCapacity > 0) {
                return card ? context.getString(R.string.bus_before_departure)
                        : context.getString(R.string.bus_planned_capacity, trip.plannedCapacity);
            }
            return context.getString(R.string.bus_seats_unknown);
        }
        return seats == 0 ? context.getString(R.string.bus_full)
                : context.getString(R.string.bus_seats_count, seats);
    }

    private void showTimetableStatus(int message) {
        timetableStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) timetableStatus.setText(message);
    }

    private void showRefreshCountdown(int seconds) {
        refreshCountdown.setText(seconds == 0 ? context.getString(R.string.bus_refresh_loading)
                : context.getString(R.string.bus_refresh_countdown, seconds));
    }

    private void setText(int id, CharSequence value) {
        TextView text = screen.findViewById(id);
        text.setText(value);
    }

    /** 값이 없으면 칸을 숨김 */
    private void setOptionalText(int id, CharSequence value) {
        TextView text = screen.findViewById(id);
        text.setText(value);
        text.setVisibility(value == null || value.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void openTrip(BusTrip trip) {
        context.startActivity(BusDetailActivity.createIntent(context, trip.id));
    }
}
