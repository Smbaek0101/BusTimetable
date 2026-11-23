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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 홈·상세 화면의 시간표. (소켓 통신 명세서 6장)
 * 서버(관리자 프로그램)의 GET_SERVICE_DAY → GET_ROUTES → GET_SCHEDULE 로 그날 시간표를 받아
 * 방향별 구간(legs)을 BusTrip 으로 바꾼다. 서버에 연결할 수 없을 때만 예비 시간표를 쓰며,
 * isLastFromServer() 로 어느 쪽인지 알려준다.
 * 예비 시간표: 서버에 연결될 때마다(또는 관리자가 시간표를 바꾸면) GET_OFFLINE_SCHEDULE 로 받은 최신 시간표를
 * 폰에 저장해 두고(offline_schedule.json) 그것을 쓴다. 한 번도 받지 못했으면 앱에 들어 있는 bus_schedule.json.
 * 모든 메서드는 작업 스레드(BusRefresh)에서 호출된다.
 */
final class BusRepository {
    static final String SERVICE_TIME_ZONE = "Asia/Seoul";
    private static final String SCHEDULE_FILE = "bus_schedule.json";          // 앱 내장 (설치 직후용)
    private static final String OFFLINE_CACHE_FILE = "offline_schedule.json"; // 서버에서 받아 저장한 최신 시간표

    /** true 면 다음 서버 조회 때 예비 시간표를 다시 받아 저장 (앱 시작, 시간표 변경 알림, 서버 주소 변경) */
    private static volatile boolean offlineCacheDirty = true;

    /** GET_ROUTES 결과: "천안역|WEEKDAY" → "천안역_평일" (노선 목록은 자주 바뀌지 않으므로 앱 실행 동안 보관) */
    private static volatile Map<String, String> routeNames;

    private final Context appContext;
    private volatile boolean lastFromServer;
    private volatile String offlineSavedAt;   // 마지막 예비 시간표가 저장된 시각 (앱 내장 파일이면 null)

    BusRepository(Context context) {
        appContext = context.getApplicationContext();
    }

    /** 마지막으로 불러온 시간표가 서버에서 온 것인지 (false 면 앱 내장 예비 시간표) */
    boolean isLastFromServer() {
        return lastFromServer;
    }

    /** 서버 대신 보여 준 예비 시간표를 서버에서 받은 시각 ("2026-11-20 20:51"), 앱 내장 파일이면 null */
    String getOfflineSavedAt() {
        return offlineSavedAt;
    }

    List<BusTrip> loadTodayTrips(BusRoute route) throws IOException, JSONException, ParseException {
        return loadTrips(route, new Date());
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
        for (BusTrip trip : loadTrips(BusRoute.fromKey(parts[1]), serviceDate)) {
            if (trip.id.equals(tripId)) return trip;
        }
        return null;
    }

    private List<BusTrip> loadTrips(BusRoute route, Date serviceDate)
            throws IOException, JSONException, ParseException {
        try {
            List<BusTrip> trips = loadTripsFromServer(route, serviceDate);
            lastFromServer = true;
            refreshOfflineCacheIfNeeded();
            return trips;
        } catch (IOException | JSONException serverError) {
            // 서버 미실행·네트워크 문제 → 앱 내장 시간표로 대신 표시
            lastFromServer = false;
            return loadTripsFromFile(route.key, serviceDate);
        }
    }

    // ------------------------------------------------------------------
    // 서버 시간표
    // ------------------------------------------------------------------

    private List<BusTrip> loadTripsFromServer(BusRoute route, Date serviceDate)
            throws IOException, JSONException, ParseException {
        ShuttleClient client = ShuttleClient.getInstance();
        String dateKey = dateFormat("yyyy-MM-dd").format(serviceDate);
        List<BusTrip> trips = new ArrayList<>();

        // 1) 그날 운행 방식 (공휴일 운행 없음 / 일요일 시간표 등)
        JSONObject day = client.requestBlocking("GET_SERVICE_DAY", new JSONObject().put("date", dateKey));
        if (day.isNull("dayType")) return trips;   // 운행 없는 날
        String dayType = day.getString("dayType");
        String dayCode = day.getString("dayCode");

        // 2) 노선 이름 (예: 천안역 + WEEKDAY → 천안역_평일). 그 요일에 노선이 없으면 운행 없음
        String routeName = findRouteName(client, route.line, dayType);
        if (routeName == null) return trips;

        // 3) 시간표 → 방향별 구간(legs) 하나가 화면의 운행 1건
        JSONObject schedule = client.requestBlocking("GET_SCHEDULE",
                new JSONObject().put("routeName", routeName).put("day", dayCode));
        String prefix = "WEEKDAY".equals(dayType) ? "weekday" : "SATURDAY".equals(dayType) ? "6" : "7";
        JSONArray list = schedule.getJSONArray("trips");
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.getJSONObject(i);
            JSONArray legs = t.getJSONArray("legs");
            for (int j = 0; j < legs.length(); j++) {
                JSONObject leg = legs.getJSONObject(j);
                JSONArray legStops = leg.getJSONArray("stops");
                List<String> stops = new ArrayList<>();
                for (int k = 0; k < legStops.length(); k++) stops.add(legStops.getJSONObject(k).getString("name"));
                if (stops.size() < 2) continue;

                // 키 형식은 예전 파일과 같게: "weekday-3-in" (in = 등교, out = 하교) → BusTrip 이 순번·방향을 읽음
                String key = prefix + "-" + t.getInt("turn") + "-"
                        + ("TO_CAMPUS".equals(leg.getString("direction")) ? "in" : "out");
                long departureAt = dateFormat("yyyy-MM-dd HH:mm").parse(dateKey + " " + leg.getString("departure")).getTime();

                // 오늘 기사 보고로 만든 실시간 정보: 최근 도착 정거장, 이 구간을 달리는 중이면 인원·정원
                JSONObject live = leg.optJSONObject("live");
                Integer capacity = null, passengers = null;
                int recentStop = -1;
                BusTrip.Live state = BusTrip.Live.NONE;
                if (live != null) {
                    recentStop = live.optInt("stopIndex", -1);
                    if (!live.isNull("capacity")) capacity = live.getInt("capacity");
                    if (!live.isNull("passengers")) passengers = live.getInt("passengers");
                    state = liveState(live, recentStop, stops.size());
                }
                Integer planned = t.isNull("capacity") ? null : t.optInt("capacity");
                BusTrip trip = new BusTrip(dateKey + "/" + route.key + "/" + key, departureAt, stops, "",
                        capacity, passengers, recentStop, stopTimeLabels(legStops), planned, state,
                        readTags(leg));
                trip.arrivalAt = readArrival(leg, dateKey, departureAt);
                trip.dispatchId = t.optInt("dispatchId", 0) > 0 ? t.getInt("dispatchId") : null;
                if (live != null && state != BusTrip.Live.NONE) {
                    trip.liveStation = live.isNull("station") ? null : live.optString("station", null);
                    String updated = live.optString("updatedAt", "");
                    trip.liveTime = updated.length() >= 16 ? updated.substring(11, 16) : null;
                }
                trips.add(trip);
            }
        }
        trips.sort(Comparator.comparingLong(trip -> trip.departureAt));
        return trips;
    }

    /** 기사 보고가 이 시간 안에 있어야 "지금 운행 중/오는 중"으로 본다 (그보다 오래되면 보고를 안 하는 것으로 봄) */
    private static final long LIVE_FRESH_MILLIS = 60 * 60_000L;

    private static BusTrip.Live liveState(JSONObject live, int stopIndex, int stopCount) {
        if ("COMPLETED".equals(live.optString("status")) || stopIndex >= stopCount - 1) return BusTrip.Live.DONE;
        try {
            long updated = dateFormat("yyyy-MM-dd HH:mm:ss").parse(live.optString("updatedAt")).getTime();
            if (System.currentTimeMillis() - updated > LIVE_FRESH_MILLIS) return BusTrip.Live.NONE;
        } catch (ParseException e) {
            return BusTrip.Live.NONE;
        }
        return stopIndex < 0 ? BusTrip.Live.WAITING : BusTrip.Live.RUNNING;
    }

    /**
     * 정류장별 예정 시각 문구.
     * 정시: "08:30 출발" / "08:30" / "09:00 도착", 탄력(5~10분): 앞 정시 기준 "08:35~08:40 예상",
     * 경유(시각 없음): 앞뒤 시각 사이 "08:40~09:00 사이 경유". 알 수 없으면 null.
     */
    static List<String> stopTimeLabels(JSONArray legStops) throws JSONException {
        int n = legStops.length();
        List<String> labels = new ArrayList<>();
        Integer lastExact = null;      // 마지막 정시 (분)
        Integer low = null;            // 지금까지 알 수 있는 가장 이른 통과 시각 (분)
        for (int k = 0; k < n; k++) {
            JSONObject s = legStops.getJSONObject(k);
            String time = s.optString("time", null);
            if (time != null && !time.isEmpty()) {
                int m = toMinutes(time);
                lastExact = m;
                low = m;
                labels.add(k == 0 ? time + " 출발" : k == n - 1 ? time + " 도착" : time);
            } else if (s.has("offsetMin") && lastExact != null) {
                int a = lastExact + s.getInt("offsetMin"), b = lastExact + s.getInt("offsetMax");
                low = a;
                labels.add(hhmm(a) + "~" + hhmm(b) + " 예상");
            } else {
                Integer next = null;
                for (int j = k + 1; j < n && next == null; j++) {
                    String nt = legStops.getJSONObject(j).optString("time", null);
                    if (nt != null && !nt.isEmpty()) next = toMinutes(nt);
                }
                labels.add(low != null && next != null ? hhmm(low) + "~" + hhmm(next) + " 사이 경유" : null);
            }
        }
        return labels;
    }

    private static int toMinutes(String hhmm) {
        return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3, 5));
    }

    private static String hhmm(int minutes) {
        int m = ((minutes % 1440) + 1440) % 1440;
        return String.format(Locale.KOREA, "%02d:%02d", m / 60, m % 60);
    }

    /** 관리자가 시간표를 바꿨을 때(SCHEDULE_UPDATED) 노선 이름 목록·예비 시간표도 다시 받도록 */
    static void clearRouteCache() {
        routeNames = null;
        offlineCacheDirty = true;
    }

    /** 서버에 연결된 김에 예비 시간표(전체 노선·요일)를 받아 폰에 저장. 실패해도 화면에는 영향 없음 */
    private void refreshOfflineCacheIfNeeded() {
        if (!offlineCacheDirty) return;
        try {
            JSONObject schedule = ShuttleClient.getInstance().requestBlocking("GET_OFFLINE_SCHEDULE", new JSONObject());
            if (schedule.optJSONArray("trips") == null || schedule.getJSONArray("trips").length() == 0) return;
            java.io.File dir = appContext.getFilesDir();
            java.io.File tmp = new java.io.File(dir, OFFLINE_CACHE_FILE + ".tmp");
            try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                w.write(schedule.toString());
            }
            java.io.File target = new java.io.File(dir, OFFLINE_CACHE_FILE);
            if (!tmp.renameTo(target)) {
                target.delete();
                if (!tmp.renameTo(target)) return;
            }
            offlineCacheDirty = false;
        } catch (IOException | JSONException e) {
            android.util.Log.w("BusRepository", "예비 시간표 저장 실패", e);
        }
    }

    /** 서버 알림의 노선 이름(예: 천안역_평일)이 이 노선 것인지. 노선 이름이 없으면(전체 변경) true */
    static boolean isForLine(JSONObject data, BusRoute route) {
        if (data == null || data.isNull("routeName")) return true;
        return data.optString("routeName").startsWith(route.line + "_");
    }

    private static String findRouteName(ShuttleClient client, String line, String dayType) throws IOException, JSONException {
        Map<String, String> names = routeNames;
        if (names == null) {
            names = new HashMap<>();
            JSONArray routes = client.requestBlocking("GET_ROUTES", new JSONObject()).getJSONArray("routes");
            for (int i = 0; i < routes.length(); i++) {
                JSONObject r = routes.getJSONObject(i);
                names.put(r.getString("line") + "|" + r.getString("dayType"), r.getString("routeName"));
            }
            routeNames = names;
        }
        return names.get(line + "|" + dayType);
    }

    // ------------------------------------------------------------------
    // 앱 내장 예비 시간표 (서버에 연결할 수 없을 때만)
    // ------------------------------------------------------------------

    private List<BusTrip> loadTripsFromFile(String routeKey, Date serviceDate)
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

    /** 예비 시간표: 서버에서 받아 저장한 것이 있으면 그것, 없거나 깨졌으면 앱 내장 파일 */
    private JSONObject readSchedule() throws IOException, JSONException {
        java.io.File cache = new java.io.File(appContext.getFilesDir(), OFFLINE_CACHE_FILE);
        if (cache.isFile()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new java.io.FileInputStream(cache), StandardCharsets.UTF_8))) {
                StringBuilder json = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) json.append(line);
                JSONObject saved = new JSONObject(json.toString());
                if (saved.optJSONArray("trips") != null && saved.has("exceptions")) {
                    String at = saved.optString("generatedAt", "");
                    offlineSavedAt = at.length() >= 16 ? at.substring(0, 16) : at;
                    return saved;
                }
            } catch (IOException | JSONException e) {
                android.util.Log.w("BusRepository", "저장된 예비 시간표를 읽지 못해 앱 내장 시간표를 씀", e);
            }
        }
        offlineSavedAt = null;
        return readBundledSchedule();
    }

    private JSONObject readBundledSchedule() throws IOException, JSONException {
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
        BusTrip trip = new BusTrip(id, departureAt, stops, entry.optString("vehicle"),
                readOptionalInt(entry, "capacity"), readOptionalInt(entry, "passengerCount"),
                entry.optInt("recentStopIndex", -1), null, null, BusTrip.Live.NONE, readTags(entry));
        trip.arrivalAt = readArrival(entry, dateKey, departureAt);
        return trip;
    }

    /** 구간 도착 시각 "arrival" (HH:mm). 없거나 출발보다 이르면 출발 시각 */
    private static long readArrival(JSONObject entry, String dateKey, long departureAt) {
        String arrival = entry.isNull("arrival") ? null : entry.optString("arrival", null);
        if (arrival == null || arrival.isEmpty()) return departureAt;
        try {
            long at = dateFormat("yyyy-MM-dd HH:mm").parse(dateKey + " " + arrival).getTime();
            return Math.max(at, departureAt);
        } catch (ParseException e) {
            return departureAt;
        }
    }

    /** 회차 안내 문구 "tags" (예전 서버·예비 시간표 파일에는 없을 수 있음) */
    private static List<String> readTags(JSONObject entry) throws JSONException {
        JSONArray array = entry.optJSONArray("tags");
        List<String> tags = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String tag = array.getString(i).trim();
                if (!tag.isEmpty()) tags.add(tag);
            }
        }
        return tags;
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
