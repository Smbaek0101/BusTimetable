package com.example.sunmoonbustimetable;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

final class BusRepository {
    static final String SERVICE_TIME_ZONE = "Asia/Seoul";
    private static final String SCHEDULE_FILE = "bus_schedule.json";

    private final Context appContext;

    BusRepository(Context context) {
        appContext = context.getApplicationContext();
    }

    void loadTodayTrips(BusRoute route, BusRefresh.Callback<List<BusTrip>> callback)
            throws IOException, JSONException, ParseException {
        Date today = new Date();
        List<BusTrip> trips = loadTrips(route.key, today);
        callback.onLocal(trips);
        if (trips.isEmpty()) {
            callback.onSuccess(trips);
            return;
        }
        loadStatuses(dateFormat("yyyy-MM-dd").format(today), route.key, trips, callback);
    }

    void loadTrip(String tripId, int vehicleSeq, BusRefresh.Callback<BusTrip> callback)
            throws IOException, JSONException, ParseException {
        List<BusTrip> trips = loadScheduledTrips(tripId);
        BusTrip trip = trips.stream().filter(t -> t.id.equals(tripId)).findFirst().orElse(null);
        if (trip == null) {
            callback.onSuccess(null);
            return;
        }

        if (vehicleSeq == 0) {
            callback.onSuccess(trip);
            return;
        }
        BusTrip scheduled = new BusTrip(trip.id, trip.departureAt, trip.stops, trip.vehicleName,
                trip.capacity, trip.passengerCount, trip.recentStopIndex, vehicleSeq, "", "");
        callback.onLocal(scheduled);
        String[] parts = trip.id.split("/", 3);
        loadStatuses(parts[0], parts[1], trips,
                new BusRefresh.Callback<List<BusTrip>>() {
                    @Override
                    public void onLocal(List<BusTrip> results) {
                    }

                    @Override
                    public void onSuccess(List<BusTrip> results) {
                        for (BusTrip result : results) {
                            if (result.id.equals(tripId) && result.vehicleSeq == vehicleSeq) {
                                callback.onSuccess(result);
                                return;
                            }
                        }
                        callback.onSuccess(scheduled);
                    }

                    @Override
                    public void onUnavailable(List<BusTrip> results) {
                        callback.onUnavailable(scheduled);
                    }

                    @Override
                    public void onError(Exception error) {
                        callback.onError(error);
                    }
                });
    }

    private List<BusTrip> loadScheduledTrips(String tripId) throws IOException, JSONException, ParseException {
        if (tripId == null) return Collections.emptyList();
        String[] parts = tripId.split("/", 3);
        if (parts.length != 3 || !parts[0].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return Collections.emptyList();

        Date serviceDate;
        try {
            serviceDate = dateFormat("yyyy-MM-dd").parse(parts[0]);
        } catch (ParseException error) {
            return Collections.emptyList();
        }
        return loadTrips(parts[1], serviceDate);
    }

    private void loadStatuses(String date, String routeKey, List<BusTrip> scheduled,
                              BusRefresh.Callback<List<BusTrip>> callback) throws JSONException {
        if (ServerConfig.needsLocalNetworkPermission(appContext)) {
            callback.onUnavailable(scheduled);
            return;
        }
        JSONObject request = new JSONObject();
        request.put("date", date);
        request.put("routeKey", routeKey);
        ShuttleClient.getInstance().request("GET_BUS_STATUS", request, new ShuttleClient.Callback() {
            @Override
            public void onSuccess(JSONObject response) {
                if (!date.equals(response.optString("date")) || !routeKey.equals(response.optString("routeKey"))
                        || response.optJSONArray("trips") == null) {
                    callback.onUnavailable(scheduled);
                    return;
                }
                callback.onSuccess(mergeStatuses(scheduled, response.optJSONArray("trips")));
            }

            @Override
            public void onError(String code, String message, String field) {
                callback.onUnavailable(scheduled);
            }
        });
    }

    private List<BusTrip> mergeStatuses(List<BusTrip> scheduled, JSONArray statuses) {
        if (statuses == null || statuses.length() == 0) return scheduled;
        List<BusTrip> result = new ArrayList<>();
        Map<String, Integer> sameDepartures = new HashMap<>();
        for (BusTrip trip : scheduled) {
            sameDepartures.merge(departureKey(trip), 1, Integer::sum);
        }
        SimpleDateFormat departureFormat = dateFormat("HH:mm");
        for (BusTrip trip : scheduled) {
            if (sameDepartures.get(departureKey(trip)) > 1) {
                result.add(trip);
                continue;
            }
            String departure = departureFormat.format(new Date(trip.departureAt));
            String scheduleKey = trip.id.substring(trip.id.lastIndexOf('/') + 1);
            int before = result.size();
            for (int i = 0; i < statuses.length(); i++) {
                JSONObject entry = statuses.optJSONObject(i);
                // 관리자가 순번을 바꿔도 출발 시각이 다른 내장 시간표에 보고를 붙이지 않음.
                if (entry == null || !scheduleKey.equals(entry.optString("scheduleKey"))
                        || !departure.equals(entry.optString("departure"))) continue;
                JSONObject report = entry.optJSONObject("lastReport");
                int vehicleSeq = entry.optInt("vehicleSeq", 0);
                if (report == null || vehicleSeq < 1) continue;
                String leg = report.optString("leg");
                if (!(trip.toCampus ? "TO_CAMPUS" : "FROM_CAMPUS").equals(leg)) continue;
                String station = report.isNull("station") ? "" : report.optString("station");
                int capacity = entry.optInt("capacity", -1);
                int passengers = report.optInt("passengers", -1);
                result.add(new BusTrip(trip.id, trip.departureAt, trip.stops, trip.vehicleName,
                        capacity > 0 ? capacity : null, passengers >= 0 ? passengers : null,
                        findReportedStop(trip.stops, station), vehicleSeq, station, report.optString("updatedAt", "")));
            }
            if (before == result.size()) result.add(trip);
        }
        return result;
    }

    private static String departureKey(BusTrip trip) {
        return trip.departureAt + (trip.toCampus ? "/in" : "/out");
    }

    private static int findReportedStop(List<String> stops, String station) {
        if (station.isEmpty()) return -1;
        int match = -1;
        String name = station.replace("(출발)", "").replace("(도착)", "").trim();
        for (int i = 0; i < stops.size(); i++) {
            String stop = stops.get(i).replace("(출발)", "").replace("(도착)", "").trim();
            if (!name.equals(stop)) continue;
            if (match != -1) return -1;
            match = i;
        }
        return match;
    }

    private List<BusTrip> loadTrips(String routeKey, Date serviceDate)
            throws IOException, JSONException, ParseException {
        JSONObject schedule = readSchedule();
        String dateKey = dateFormat("yyyy-MM-dd").format(serviceDate);
        String serviceDay = serviceDay(schedule, serviceDate, dateKey);
        List<BusTrip> trips = new ArrayList<>();

        JSONArray entries = schedule.getJSONArray("trips");
        for (int index = 0; index < entries.length(); index++) {
            JSONObject entry = entries.getJSONObject(index);
            if (entry.getString("route").equals(routeKey) && entry.getString("days").contains(serviceDay)) {
                trips.add(readTrip(entry, dateKey, routeKey));
            }
        }
        trips.sort(Comparator.comparingLong(trip -> trip.departureAt));
        return trips;
    }

    private JSONObject readSchedule() throws IOException, JSONException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                appContext.getAssets().open(SCHEDULE_FILE), StandardCharsets.UTF_8))) {
            StringBuilder json = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                json.append(line);
            }
            return new JSONObject(json.toString());
        }
    }

    private String serviceDay(JSONObject schedule, Date date, String dateKey) throws JSONException {
        String exception = schedule.getJSONObject("exceptions").optString(dateKey).replace("'", "").trim();
        if ("NO_SERVICE".equals(exception)) return "0";
        if ("AS_SUNDAY".equals(exception)) return "7";
        if ("AS_SATURDAY".equals(exception)) return "6";

        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone(SERVICE_TIME_ZONE));
        calendar.setTime(date);
        int androidDay = calendar.get(Calendar.DAY_OF_WEEK);
        return String.valueOf(androidDay == Calendar.SUNDAY ? 7 : androidDay - 1);
    }

    private BusTrip readTrip(JSONObject entry, String dateKey, String routeKey)
            throws JSONException, ParseException {
        String departure = dateKey + " " + entry.getString("departure");
        long departureAt = dateFormat("yyyy-MM-dd HH:mm").parse(departure).getTime();
        JSONArray stopNames = entry.getJSONArray("stops");
        List<String> stops = new ArrayList<>();
        for (int index = 0; index < stopNames.length(); index++) {
            stops.add(stopNames.getString(index));
        }
        if (stops.size() < 2) throw new JSONException("A trip needs an origin and destination");
        String id = dateKey + "/" + routeKey + "/" + entry.getString("key");
        return new BusTrip(id, departureAt, stops, entry.optString("vehicle"),
                readOptionalInt(entry, "capacity"), readOptionalInt(entry, "passengerCount"),
                entry.optInt("recentStopIndex", -1));
    }

    private Integer readOptionalInt(JSONObject entry, String name) throws JSONException {
        return entry.isNull(name) ? null : entry.getInt(name);
    }

    static SimpleDateFormat dateFormat(String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.KOREA);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone(SERVICE_TIME_ZONE));
        return format;
    }
}
