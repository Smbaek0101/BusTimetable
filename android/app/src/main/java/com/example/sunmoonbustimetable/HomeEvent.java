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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

final class HomeEvent {
    private static final String PREFERENCES = "bus_home";
    private static final String SELECTED_ROUTE = "selected_route";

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

    void setup(View homeScreen) {
        screen = homeScreen;
        context = screen.getContext();
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        repository = new BusRepository(context);
        bindViews();
        setupRefresh();
        showRoute(BusRoute.fromKey(preferences.getString(SELECTED_ROUTE, null)));
    }

    void resume() {
        refresh.start();
    }

    void pause() {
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

    private void showRoute(BusRoute route) {
        selectedRoute = route;
        routeButton.setText(route.labelId);
        updateNextBus(null, 0);
        timetable.removeAllViews();
        showTimetableStatus(0);
        updatedAt.setText(null);
        refresh.setQuery(() -> repository.loadTodayTrips(route));
    }

    private void showTrips(List<BusTrip> trips) {
        long now = System.currentTimeMillis();
        BusTrip nextBus = findNextBus(trips, now);
        updateNextBus(nextBus, now);
        if (nextBus == null && !trips.isEmpty()) {
            setText(R.id.bus_home_countdown, context.getText(R.string.bus_no_departures_left));
        }

        showTimetableStatus(trips.isEmpty() ? R.string.bus_no_trips_today : 0);
        timetable.removeAllViews();
        for (BusTrip trip : trips) {
            timetable.addView(createTripRow(trip, trip == nextBus, now));
        }
    }

    private BusTrip findNextBus(List<BusTrip> trips, long now) {
        for (BusTrip trip : trips) {
            if (trip.departureAt >= now) return trip;
        }
        return null;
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
        setText(R.id.bus_home_remaining_seats, trip == null ? null : seatText(trip));
        Integer capacity = trip == null ? null : trip.capacity;
        setText(R.id.bus_home_capacity, capacity == null || capacity <= 0 ? null
                : context.getString(R.string.bus_total_seats, capacity));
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
        ((TextView) row.findViewById(R.id.bus_trip_direction)).setText(
                context.getString(R.string.bus_trip_direction, trip.origin(), trip.destination()));
        TextView seats = row.findViewById(R.id.bus_trip_remaining_seats);
        seats.setText(seatText(trip));
        if (isNext) row.setBackgroundResource(R.drawable.bus_stop_recent_background);
        if (trip.departureAt < now) row.setAlpha(0.58f);
        row.setOnClickListener(view -> openTrip(trip));
        row.setFocusable(true);
        return row;
    }

    private String formatTime(BusTrip trip) {
        return timeFormat.format(new Date(trip.departureAt));
    }

    private String departureCountdown(BusTrip trip, long now) {
        long remaining = trip.departureAt - now;
        if (remaining <= 0) return context.getString(R.string.bus_departing_now);
        return context.getString(R.string.bus_departure_minutes, (remaining + 59_999) / 60_000);
    }

    private String seatText(BusTrip trip) {
        Integer seats = trip.remainingSeats();
        if (seats == null) return context.getString(R.string.bus_seats_unknown);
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

    private void openTrip(BusTrip trip) {
        context.startActivity(BusDetailActivity.createIntent(context, trip.id));
    }
}
