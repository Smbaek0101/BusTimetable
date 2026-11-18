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
import java.util.Comparator;
import java.util.Date;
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

    List<BusTrip> loadTodayTrips(BusRoute route) throws IOException, JSONException, ParseException {
        return loadTrips(route.key, new Date());
    }

    BusTrip loadTrip(String tripId) throws IOException, JSONException, ParseException {
        if (tripId == null) return null;
        String[] parts = tripId.split("/", 3);
        if (parts.length != 3 || !parts[0].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return null;

        Date serviceDate;
        try {
            serviceDate = dateFormat("yyyy-MM-dd").parse(parts[0]);
        } catch (ParseException error) {
            return null;
        }
        for (BusTrip trip : loadTrips(parts[1], serviceDate)) {
            if (trip.id.equals(tripId)) return trip;
        }
        return null;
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
        String exception = schedule.getJSONObject("exceptions").optString(dateKey);
        if ("NO_SERVICE".equals(exception)) return "0";
        if ("AS_SUNDAY".equals(exception)) return "7";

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
