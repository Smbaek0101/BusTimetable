import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 요청의 cmd 값에 따라 처리할 코드를 고른다. (소켓 통신 명세서 5장)
 * 1단계 구현 범위: HELLO, PING, LOGIN, LOGOUT
 * 실제 DB 처리는 기존 ShuttleAdminService / ShuttleDAO 를 그대로 사용한다.
 */
public class RequestRouter {

    /** 명세서에는 있지만 아직 구현하지 않은 명령 (2~4단계) */
    private static final Set<String> PLANNED_COMMANDS = Set.of();
    private static final Set<String> DAY_CODES = Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private static final Set<String> POST_CATEGORIES = Set.of("INQUIRY", "LOST_ITEM", "ETC");
    private static final int MAX_TITLE = 200, MAX_CONTENT = 2000, MAX_AUTHOR = 50;

    private static final Set<String> REPORT_STATUSES = Set.of("WAITING", "RUNNING", "COMPLETED", "DELAYED");

    private final ShuttleServer server;
    private final ShuttleAdminService service;

    public RequestRouter(ShuttleServer server, ShuttleAdminService service) {
        this.server = server;
        this.service = service;
    }

    public JsonObject handle(ClientHandler client, String cmd, JsonObject data) throws ApiException {
        if ("HELLO".equals(cmd)) {
            return hello(client, data);
        }
        if (!client.isHelloDone()) {
            throw new ApiException(ApiException.HELLO_REQUIRED, "먼저 HELLO 를 보내야 합니다.");
        }

        try {
            switch (cmd) {
                case "PING":
                    return ping();
                case "LOGIN":
                    return login(client, data);
                case "LOGOUT":
                    return logout(client);
                case "GET_MY_TRIPS":
                    return getMyTrips(client, data);
                case "REPORT_STATUS":
                    return reportStatus(client, data);
                case "GET_ROUTES":
                    return getRoutes();
                case "GET_OFFLINE_SCHEDULE":
                    return getOfflineSchedule();
                case "GET_SCHEDULE":
                    return getSchedule(data);
                case "GET_SERVICE_DAY":
                    return getServiceDay(data);
                case "GET_BUS_STATUS":
                    return getBusStatus(data);
                case "GET_NOTICES":
                    return getNotices(data);
                case "GET_POSTS":
                    return getPosts(data);
                case "GET_POST":
                    return getPost(data);
                case "CREATE_POST":
                    return createPost(client, data);
                default:
                    if (PLANNED_COMMANDS.contains(cmd)) {
                        throw new ApiException(ApiException.UNKNOWN_COMMAND, "아직 지원하지 않는 명령입니다 (구현 예정): " + cmd);
                    }
                    throw new ApiException(ApiException.UNKNOWN_COMMAND, "알 수 없는 명령입니다: " + cmd);
            }
        } catch (SQLException e) {
            // SQL 오류 원문은 앱에 보내지 않고 서버 로그에만 남김 (명세서 10장)
            server.log("DB 오류 (" + cmd + "): " + e.getMessage());
            throw new ApiException(ApiException.SERVER_ERROR, "잠시 후 다시 시도해 주세요.");
        }
    }

    // ------------------------------------------------------------------
    // HELLO / PING
    // ------------------------------------------------------------------

    private JsonObject hello(ClientHandler client, JsonObject data) throws ApiException {
        String protocolText = ClientHandler.getString(data, "protocol");
        String clientName = ClientHandler.getString(data, "client");
        if (protocolText == null) throw ApiException.validation("protocol", "protocol 값이 필요합니다.");
        if (clientName == null || clientName.isBlank()) throw ApiException.validation("client", "client 값이 필요합니다.");

        if (ClientHandler.getInt(data, "protocol") != ShuttleServer.PROTOCOL_VERSION) {
            throw new ApiException(ApiException.UNSUPPORTED_PROTOCOL,
                    "앱 버전이 서버와 맞지 않습니다. 앱을 업데이트해 주세요.", null, true);
        }

        try {
            client.markHello();
        } catch (java.io.IOException e) {
            throw new ApiException(ApiException.SERVER_ERROR, "잠시 후 다시 시도해 주세요.");
        }

        JsonObject res = new JsonObject();
        res.addProperty("protocol", ShuttleServer.PROTOCOL_VERSION);
        res.addProperty("serverTime", now());
        res.addProperty("role", client.getRole().name());
        return res;
    }

    private JsonObject ping() {
        JsonObject res = new JsonObject();
        res.addProperty("serverTime", now());
        return res;
    }

    // ------------------------------------------------------------------
    // LOGIN / LOGOUT
    // ------------------------------------------------------------------

    private JsonObject login(ClientHandler client, JsonObject data) throws ApiException, SQLException {
        String driverId = ClientHandler.getString(data, "driverId");
        String password = ClientHandler.getString(data, "password");
        if (driverId == null || driverId.isBlank()) throw ApiException.validation("driverId", "기사 아이디를 입력해 주세요.");
        if (password == null || password.isEmpty()) throw ApiException.validation("password", "비밀번호를 입력해 주세요.");

        ShuttleDTO.DriverBusInfo info = service.loginDriver(driverId.trim(), password);
        if (info == null) {
            // 아이디가 없는지, 비밀번호가 틀렸는지 구분해서 알려줌 (field 로 어느 입력칸인지 표시)
            if (!service.driverIdExists(driverId.trim())) {
                throw new ApiException(ApiException.AUTH_FAILED, "존재하지 않는 아이디입니다.", "driverId", false);
            }
            throw new ApiException(ApiException.AUTH_FAILED, "비밀번호가 올바르지 않습니다.", "password", false);
        }

        // 운행 시간(각 운행 앞뒤 30분) 밖이면 로그인 거부 (관리자 화면에서 제한을 끌 수 있음)
        String loginUntil = null;
        if (server.isShiftLimitEnabled()) {
            ShiftPolicy.Result shift = ShiftPolicy.check(service, info.driverId, java.time.LocalDateTime.now());
            if (!shift.allowed) throw new ApiException(ApiException.FORBIDDEN, shift.message);
            loginUntil = shift.until;
        }

        // 같은 기사가 다른 기기에서 이미 로그인해 있으면 그 연결은 GUEST 로 되돌리고 FORCE_LOGOUT 전송
        server.claimDriverSession(client, info.driverId);
        client.becomeDriver(info.driverId, info.name);
        server.log(client.describe() + " 로그인 성공: " + info.name);

        JsonObject res = new JsonObject();
        res.addProperty("role", ClientHandler.Role.DRIVER.name());
        res.addProperty("driverId", info.driverId);
        res.addProperty("name", info.name);
        // 이번 운행 구간이 끝나는 시각 (이후 다음 운행 구간이 이어지지 않으면 자동 로그아웃). 제한이 꺼져 있으면 null
        if (loginUntil != null) res.addProperty("loginUntil", loginUntil);
        else res.add("loginUntil", JsonNull.INSTANCE);
        if (info.busId > 0) {
            res.addProperty("busId", info.busId);
            res.addProperty("plateNumber", info.plateNumber);
            res.addProperty("capacity", info.capacity);
        } else {
            res.add("busId", JsonNull.INSTANCE);
            res.add("plateNumber", JsonNull.INSTANCE);
            res.add("capacity", JsonNull.INSTANCE);
        }
        return res;
    }

    private JsonObject logout(ClientHandler client) throws ApiException {
        if (client.getRole() != ClientHandler.Role.DRIVER) {
            throw new ApiException(ApiException.LOGIN_REQUIRED, "로그인한 기사만 로그아웃할 수 있습니다.");
        }
        String name = client.getDriverName();
        client.becomeGuest();
        server.log(client.describe() + " 로그아웃: " + name);

        JsonObject res = new JsonObject();
        res.addProperty("role", ClientHandler.Role.GUEST.name());
        return res;
    }

    // ------------------------------------------------------------------
    // GET_MY_TRIPS / REPORT_STATUS (기사 운행, 명세서 8장)
    // ------------------------------------------------------------------

    private void requireDriver(ClientHandler client) throws ApiException {
        if (client.getRole() != ClientHandler.Role.DRIVER) {
            throw new ApiException(ApiException.LOGIN_REQUIRED, "기사 로그인이 필요합니다.");
        }
    }

    /** 그날(기본: 오늘) 이 기사가 맡는 운행 목록. 기본 담당 + 관리자 임시 배정 반영 */
    private JsonObject getMyTrips(ClientHandler client, JsonObject data) throws ApiException, SQLException {
        requireDriver(client);
        String dateText = ClientHandler.getString(data, "date");
        LocalDate date;
        try {
            date = (dateText == null || dateText.isBlank()) ? LocalDate.now() : LocalDate.parse(dateText.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.validation("date", "날짜는 yyyy-MM-dd 형식이어야 합니다.");
        }

        DriverTripDAO.ServiceDay day = service.getServiceDay(date);
        List<ShuttleDTO.AssignedTrip> trips = service.getEffectiveTrips(client.getDriverId(), day);
        Map<String, ShuttleDTO.OperationReport> reports = service.getReports(date);
        Object[] bus = service.getDriverBus(client.getDriverId());

        JsonObject res = new JsonObject();
        res.addProperty("date", date.toString());
        res.addProperty("operation", day.operation);
        if (day.reason != null) res.addProperty("reason", day.reason);
        if (bus != null) {
            res.addProperty("capacity", (Integer) bus[1]);
            res.addProperty("plateNumber", (String) bus[2]);
        } else {
            res.add("capacity", JsonNull.INSTANCE);
            res.add("plateNumber", JsonNull.INSTANCE);
        }

        JsonArray arr = new JsonArray();
        for (ShuttleDTO.AssignedTrip t : trips) {
            JsonObject o = new JsonObject();
            o.addProperty("dispatchId", t.dispatchId);
            o.addProperty("vehicleSeq", t.vehicleSeq);
            o.addProperty("routeName", t.routeName);
            o.addProperty("line", lineOf(t.routeName));
            o.addProperty("turn", t.turnNumber);
            o.addProperty("directionType", t.directionType);
            o.addProperty("temporary", t.temporary);
            o.addProperty("firstTime", t.startTime);
            o.addProperty("lastTime", t.endTime);
            o.addProperty("label", (t.temporary ? "[임시] " : "") + lineOf(t.routeName) + " " + t.turnNumber + "회"
                    + (t.vehicleSeq > 1 ? "(" + t.vehicleSeq + "호차)" : "") + " · " + directionLabel(t.directionType)
                    + " " + t.startTime + "~" + t.endTime);

            JsonArray stops = new JsonArray();
            for (ShuttleDTO.TripStop s : service.getTripStops(t.dispatchId)) {
                JsonObject so = new JsonObject();
                so.addProperty("station", s.stationName);
                so.addProperty("status", s.status);
                if (s.time != null) so.addProperty("time", s.time);
                if (s.minOffset != null) so.addProperty("minOffset", s.minOffset);
                if (s.maxOffset != null) so.addProperty("maxOffset", s.maxOffset);
                stops.add(so);
            }
            o.add("stops", stops);

            // 경유지까지 포함한 운행 순서 (기사 앱의 이전/다음 정거장). stop=false 는 정차하지 않고 지나가는 경유지
            // turnaround=true: 회차 지점 (하교 손님이 모두 내리는 곳 → 기사 앱 [모두 하차] 버튼)
            JsonArray path = new JsonArray();
            List<ShuttleDTO.TripStop> pathStops = service.getTripPathStops(t.dispatchId);
            String turnaround = service.getTurnaroundStation(t.dispatchId);
            boolean turnaroundMarked = false;
            for (int i = 0; i < pathStops.size(); i++) {
                ShuttleDTO.TripStop s = pathStops.get(i);
                JsonObject po = new JsonObject();
                po.addProperty("station", s.stationName);
                po.addProperty("stop", !"PASS_THROUGH".equals(s.status));
                if (s.time != null) po.addProperty("time", s.time);
                if (!turnaroundMarked && i > 0 && i < pathStops.size() - 1 && s.stationName.equals(turnaround)) {
                    po.addProperty("turnaround", true);
                    turnaroundMarked = true;
                }
                path.add(po);
            }
            o.add("pathStops", path);

            ShuttleDTO.OperationReport r = reports.get(t.dispatchId + "-" + t.vehicleSeq);
            o.add("lastReport", r == null ? JsonNull.INSTANCE : reportJson(r));
            arr.add(o);
        }
        res.add("trips", arr);
        return res;
    }

    /** 기사가 오늘 맡은 운행의 탑승 인원·현재 정거장을 저장 (operation_log) */
    private JsonObject reportStatus(ClientHandler client, JsonObject data) throws ApiException, SQLException {
        requireDriver(client);
        if (ClientHandler.getString(data, "dispatchId") == null) throw ApiException.validation("dispatchId", "dispatchId 가 필요합니다.");
        int dispatchId = ClientHandler.getInt(data, "dispatchId");
        int vehicleSeq = ClientHandler.getString(data, "vehicleSeq") == null ? 1 : ClientHandler.getInt(data, "vehicleSeq");
        String passengersText = ClientHandler.getString(data, "passengers");
        if (passengersText == null) throw ApiException.validation("passengers", "탑승 인원이 필요합니다.");
        int passengers;
        try {
            passengers = Integer.parseInt(passengersText.trim());
        } catch (NumberFormatException e) {
            throw ApiException.validation("passengers", "탑승 인원은 숫자여야 합니다.");
        }
        String station = ClientHandler.getString(data, "station");
        String status = ClientHandler.getString(data, "status");
        if (status == null || status.isBlank()) status = "RUNNING";
        if (!REPORT_STATUSES.contains(status)) throw ApiException.validation("status", "운행 상태 값이 올바르지 않습니다.");

        // 오늘 이 기사에게 실제로 배정된 운행인지 확인 (기본 담당 + 임시 배정 기준)
        LocalDate today = LocalDate.now();
        ShuttleDTO.AssignedTrip mine = null;
        for (ShuttleDTO.AssignedTrip t : service.getEffectiveTrips(client.getDriverId(), service.getServiceDay(today))) {
            if (t.dispatchId == dispatchId && t.vehicleSeq == vehicleSeq) {
                mine = t;
                break;
            }
        }
        if (mine == null) throw new ApiException(ApiException.FORBIDDEN, "오늘 배정된 운행이 아닙니다. 운행 목록을 새로고침해 주세요.");

        Object[] bus = service.getDriverBus(client.getDriverId());
        int capacity = bus != null ? (Integer) bus[1] : 100;
        if (passengers < 0 || passengers > capacity) {
            throw ApiException.validation("passengers", "탑승 인원은 0~" + capacity + "명이어야 합니다.");
        }
        if (station != null) {
            boolean found = false;
            for (ShuttleDTO.TripStop s : service.getTripPathStops(dispatchId)) {
                if (station.equals(s.stationName)) {
                    found = true;
                    break;
                }
            }
            if (!found) throw ApiException.validation("station", "이 회차에 없는 정거장입니다: " + station);
        }

        ShuttleDTO.OperationReport saved = service.saveReport(today, dispatchId, vehicleSeq, client.getDriverId(),
                bus != null ? (Integer) bus[0] : null, station, passengers, status);
        server.log(client.describe() + " 운행 보고: " + lineOf(mine.routeName) + " " + mine.turnNumber + "회 "
                + passengers + "명" + (station != null ? " @ " + station : ""));

        // 접속 중인 모든 앱(학생 화면)에 실시간 현황 전달 (명세서 9장 BUS_STATUS = GET_BUS_STATUS 항목)
        saved.dispatchId = dispatchId;
        saved.vehicleSeq = vehicleSeq;
        saved.routeName = mine.routeName;
        saved.turnNumber = mine.turnNumber;
        saved.capacity = bus != null ? (Integer) bus[1] : null;
        server.broadcast("BUS_STATUS", busStatusJson(saved));
        server.fireBusStatus();   // 관리자 [실시간 운행 현황] 바로 갱신
        return reportJson(saved);
    }

    /** 오늘 기사 보고가 들어온 버스 현황 (학생용: 기사 이름·차량번호 제외) */
    private JsonObject getBusStatus(JsonObject data) throws SQLException {
        String routeName = ClientHandler.getString(data, "routeName");
        JsonArray arr = new JsonArray();
        for (ShuttleDTO.OperationReport r : service.getLiveReportList(LocalDate.now(), routeName)) arr.add(busStatusJson(r));
        JsonObject res = new JsonObject();
        res.add("buses", arr);
        return res;
    }

    static JsonObject busStatusJson(ShuttleDTO.OperationReport r) {
        JsonObject o = new JsonObject();
        o.addProperty("dispatchId", r.dispatchId);
        o.addProperty("vehicleSeq", r.vehicleSeq);
        o.addProperty("routeName", r.routeName);
        o.addProperty("turn", r.turnNumber);
        o.addProperty("status", r.status);
        o.addProperty("passengers", r.passengers);
        if (r.capacity != null) {
            o.addProperty("capacity", r.capacity);
            o.addProperty("remainingSeats", Math.max(0, r.capacity - r.passengers));
        } else {
            o.add("capacity", JsonNull.INSTANCE);
            o.add("remainingSeats", JsonNull.INSTANCE);
        }
        if (r.stationName != null) o.addProperty("station", r.stationName);
        else o.add("station", JsonNull.INSTANCE);
        o.addProperty("updatedAt", r.updatedAt);
        return o;
    }

    // ------------------------------------------------------------------
    // GET_ROUTES / GET_SCHEDULE / GET_SERVICE_DAY (시간표, 명세서 6장)
    // ------------------------------------------------------------------

    /**
     * 앱 예비 시간표 (서버에 연결할 수 없을 때 앱이 대신 보여 줌). 앱 내장 bus_schedule.json 과 같은 형식.
     * 앱은 서버에 연결될 때·시간표가 바뀔 때 이것을 받아 폰에 저장해 둔다 → 관리자가 학기마다 시간표를 바꿔도 예비 시간표가 따라감.
     * {generatedAt, exceptions{날짜: 운행방식}, trips[{route, key, days, departure, stops}]}
     */
    private JsonObject getOfflineSchedule() throws SQLException {
        JsonObject res = new JsonObject();
        res.addProperty("source", "server");
        res.addProperty("generatedAt", java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' '));

        JsonObject exceptions = new JsonObject();
        for (Map.Entry<String, String> e : service.getCalendarExceptions().entrySet()) {
            exceptions.addProperty(e.getKey(), e.getValue());
        }
        res.add("exceptions", exceptions);

        List<String> dayOrder = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
        JsonArray trips = new JsonArray();
        for (ScheduleDAO.RouteRow r : service.getRoutes()) {
            String routeKey = OFFLINE_ROUTE_KEYS.get(r.line);
            if (routeKey == null) continue;   // 앱이 모르는 노선
            String prefix = "WEEKDAY".equals(r.dayType) ? "weekday" : "SATURDAY".equals(r.dayType) ? "6" : "7";
            ScheduleDAO.Schedule s = service.getSchedule(r.routeName, null);
            if (s == null) continue;
            for (ScheduleDAO.ScheduleTrip t : s.trips) {
                StringBuilder days = new StringBuilder();
                for (String d : t.days) days.append(dayOrder.indexOf(d) + 1);
                for (ScheduleDAO.Leg leg : t.legs) {
                    JsonObject o = new JsonObject();
                    o.addProperty("route", routeKey);
                    o.addProperty("key", prefix + "-" + t.turn + "-" + ("TO_CAMPUS".equals(leg.direction) ? "in" : "out"));
                    o.addProperty("days", days.toString());
                    o.addProperty("departure", leg.departure);
                    if (leg.arrival != null) o.addProperty("arrival", leg.arrival);   // 지난 운행 판단용 (도착 시각 기준)
                    JsonArray stops = new JsonArray();
                    for (ScheduleDAO.LegStop ls : leg.stops) stops.add(ls.name);
                    o.add("stops", stops);
                    o.add("tags", legTags(t, leg.direction));
                    trips.add(o);
                }
            }
        }
        res.add("trips", trips);
        return res;
    }

    /** 앱 노선 키 (BusRoute.key) */
    /**
     * 학생 화면에 붙일 회차 안내 문구 (예: "학생회관 승차 가능", "중간노선 전용").
     * 특이사항을 쉼표로 나눠 쓰되, "금(X)" 는 요일 필터로 이미 반영되므로 빼고,
     * 학생회관 승차는 캠퍼스에서 출발하는 하교 구간에만 붙인다.
     */
    static JsonArray legTags(ScheduleDAO.ScheduleTrip t, String direction) {
        JsonArray tags = new JsonArray();
        boolean fromCampus = "FROM_CAMPUS".equals(direction);
        if (t.allowStudentHall && fromCampus) tags.add("학생회관 승차 가능");
        if (t.note != null) {
            for (String part : t.note.split(",")) {
                String p = part.trim();
                if (p.isEmpty() || p.equals("금(X)") || p.contains("학생회관")) continue;
                tags.add(p);
            }
        }
        return tags;
    }

    private static final Map<String, String> OFFLINE_ROUTE_KEYS = Map.of(
            "천안역", "cheonan", "천안아산역", "cheonan_asan", "천안터미널", "cheonan_terminal", "온양온천역", "onyang");

    private JsonObject getRoutes() throws SQLException {
        JsonArray arr = new JsonArray();
        for (ScheduleDAO.RouteRow r : service.getRoutes()) {
            JsonObject o = new JsonObject();
            o.addProperty("routeName", r.routeName);
            o.addProperty("line", r.line);
            o.addProperty("dayType", r.dayType);
            o.addProperty("toCampusPath", r.toCampusPath);
            o.addProperty("fromCampusPath", r.fromCampusPath);
            arr.add(o);
        }
        JsonObject res = new JsonObject();
        res.add("routes", arr);
        return res;
    }

    /**
     * 노선 시간표. 회차마다 stops(시간표 칸) + legs(앱 화면용 방향별 구간, 경유지 포함).
     * 학생도 보는 응답이므로 담당 기사·차량 정보는 넣지 않는다.
     */
    private JsonObject getSchedule(JsonObject data) throws ApiException, SQLException {
        String routeName = ClientHandler.getString(data, "routeName");
        if (routeName == null || routeName.isBlank()) throw ApiException.validation("routeName", "routeName 이 필요합니다.");
        String day = ClientHandler.getString(data, "day");
        if (day != null && !DAY_CODES.contains(day)) throw ApiException.validation("day", "day 는 MON~SUN 중 하나여야 합니다.");
        String requested = ClientHandler.getString(data, "direction");
        final String direction = requested == null ? "ALL" : requested;
        if (!Set.of("ALL", "TO_CAMPUS", "FROM_CAMPUS").contains(direction)) {
            throw ApiException.validation("direction", "direction 은 ALL, TO_CAMPUS, FROM_CAMPUS 중 하나여야 합니다.");
        }

        ScheduleDAO.Schedule schedule = service.getSchedule(routeName.trim(), day);
        if (schedule == null) throw new ApiException(ApiException.NOT_FOUND, "해당 노선이 없습니다: " + routeName);
        // 오늘 기사 보고 → 실시간 좌석·위치 (도착 예정 + 30분이 지난 회차는 빼서 초기화)
        ScheduleDAO.attachLive(schedule, service.getLiveReports(LocalDate.now()));

        JsonArray stations = new JsonArray();
        schedule.stations.forEach(stations::add);

        JsonArray trips = new JsonArray();
        for (ScheduleDAO.ScheduleTrip t : schedule.trips) {
            // 등교 = 캠퍼스 도착 구간이 있는 회차, 하교 = 캠퍼스 출발 구간이 있는 회차
            if (!"ALL".equals(direction) && t.legs.stream().noneMatch(l -> l.direction.equals(direction))) continue;

            JsonObject o = new JsonObject();
            o.addProperty("dispatchId", t.dispatchId);
            o.addProperty("turn", t.turn);
            JsonArray days = new JsonArray();
            t.days.forEach(days::add);
            o.add("days", days);
            o.addProperty("directionType", t.directionType);
            o.addProperty("allowStudentHall", t.allowStudentHall);
            o.addProperty("busCount", t.busCount);
            if (t.note != null) o.addProperty("note", t.note);
            else o.add("note", JsonNull.INSTANCE);
            if (t.capacity != null) o.addProperty("capacity", t.capacity);   // 기본 담당 차량 좌석 수 (운행 전 표시용)

            JsonArray stops = new JsonArray();
            for (ShuttleDTO.TripStop s : t.stops) {
                JsonObject so = new JsonObject();
                so.addProperty("station", s.stationName);
                so.addProperty("status", s.status);
                if (s.time != null) so.addProperty("time", s.time);
                if (s.minOffset != null) so.addProperty("minOffset", s.minOffset);
                if (s.maxOffset != null) so.addProperty("maxOffset", s.maxOffset);
                stops.add(so);
            }
            o.add("stops", stops);

            JsonArray legs = new JsonArray();
            for (ScheduleDAO.Leg l : t.legs) {
                JsonObject lo = new JsonObject();
                lo.addProperty("direction", l.direction);
                lo.addProperty("departure", l.departure);
                if (l.arrival != null) lo.addProperty("arrival", l.arrival);
                else lo.add("arrival", JsonNull.INSTANCE);
                JsonArray ls = new JsonArray();
                for (ScheduleDAO.LegStop s : l.stops) {
                    JsonObject so = new JsonObject();
                    so.addProperty("name", s.name);
                    so.addProperty("stop", s.stop);
                    if (s.time != null) so.addProperty("time", s.time);
                    if (s.minOffset != null && s.maxOffset != null) {
                        so.addProperty("offsetMin", s.minOffset);
                        so.addProperty("offsetMax", s.maxOffset);
                    }
                    ls.add(so);
                }
                lo.add("stops", ls);
                lo.add("tags", legTags(t, l.direction));
                // 오늘 기사 보고로 만든 실시간 정보 (보고가 없으면 null)
                if (l.liveStopIndex == null) {
                    lo.add("live", JsonNull.INSTANCE);
                } else {
                    JsonObject live = new JsonObject();
                    live.addProperty("stopIndex", l.liveStopIndex);
                    if (l.livePassengers != null) live.addProperty("passengers", l.livePassengers);
                    else live.add("passengers", JsonNull.INSTANCE);
                    if (l.liveCapacity != null) live.addProperty("capacity", l.liveCapacity);
                    else live.add("capacity", JsonNull.INSTANCE);
                    live.addProperty("updatedAt", l.liveUpdatedAt);
                    live.addProperty("status", l.liveStatus);
                    if (l.liveStation != null) live.addProperty("station", l.liveStation);   // 버스가 지금 있는 정거장
                    else live.add("station", JsonNull.INSTANCE);
                    lo.add("live", live);
                }
                legs.add(lo);
            }
            o.add("legs", legs);
            trips.add(o);
        }

        JsonObject res = new JsonObject();
        res.addProperty("routeName", schedule.routeName);
        res.add("stations", stations);
        res.add("trips", trips);
        return res;
    }

    /** 그날 운행 방식(공휴일 예외 반영)과 보여줄 시간표 종류 */
    private JsonObject getServiceDay(JsonObject data) throws ApiException, SQLException {
        String dateText = ClientHandler.getString(data, "date");
        LocalDate date;
        try {
            date = (dateText == null || dateText.isBlank()) ? LocalDate.now() : LocalDate.parse(dateText.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.validation("date", "날짜는 yyyy-MM-dd 형식이어야 합니다.");
        }
        DriverTripDAO.ServiceDay day = service.getServiceDay(date);

        JsonObject res = new JsonObject();
        res.addProperty("date", date.toString());
        res.addProperty("weekday", date.getDayOfWeek().toString().substring(0, 3));
        res.addProperty("operation", day.operation);
        if (day.dayCode == null) {
            res.add("dayType", JsonNull.INSTANCE);
            res.add("dayCode", JsonNull.INSTANCE);
        } else {
            res.addProperty("dayType", "SAT".equals(day.dayCode) ? "SATURDAY" : "SUN".equals(day.dayCode) ? "SUNDAY" : "WEEKDAY");
            // 실제로 적용할 요일 (예: 일요일 시간표로 운행하는 월요일이면 SUN) → GET_SCHEDULE 의 day 로 사용
            res.addProperty("dayCode", day.dayCode);
        }
        if (day.reason != null) res.addProperty("reason", day.reason);
        else res.add("reason", JsonNull.INSTANCE);
        return res;
    }

    // ------------------------------------------------------------------
    // GET_NOTICES / GET_POSTS / GET_POST / CREATE_POST (공지·게시판, 명세서 7장)
    // ------------------------------------------------------------------

    /** limit 값 (기본 50, 1~100) */
    private static int readLimit(JsonObject data) {
        if (ClientHandler.getString(data, "limit") == null) return 50;
        return Math.max(1, Math.min(100, ClientHandler.getInt(data, "limit")));
    }

    private JsonObject getNotices(JsonObject data) throws SQLException {
        JsonArray arr = new JsonArray();
        for (BoardDAO.NoticeRow n : service.getSentNotices(readLimit(data))) arr.add(noticeJson(n));
        JsonObject res = new JsonObject();
        res.add("notices", arr);
        return res;
    }

    /** 공지 1건 (GET_NOTICES 항목 = NOTICE_PUSH 이벤트 data) */
    static JsonObject noticeJson(BoardDAO.NoticeRow n) {
        JsonObject o = new JsonObject();
        o.addProperty("noticeId", n.noticeId);
        o.addProperty("title", n.title);
        o.addProperty("content", n.content);
        o.addProperty("createdAt", n.createdAt);
        o.addProperty("pinned", n.pinned);   // 관리자가 상단 고정한 중요 공지 (목록 맨 위)
        return o;
    }

    private JsonObject getPosts(JsonObject data) throws ApiException, SQLException {
        String category = ClientHandler.getString(data, "category");
        if (category != null && !POST_CATEGORIES.contains(category)) {
            throw ApiException.validation("category", "분류는 INQUIRY, LOST_ITEM, ETC 중 하나여야 합니다.");
        }
        Integer beforeId = ClientHandler.getString(data, "beforeId") == null ? null : ClientHandler.getInt(data, "beforeId");
        int limit = readLimit(data);

        List<BoardDAO.PostRow> rows = service.getPosts(category, beforeId, limit + 1);   // 1개 더 읽어 다음 페이지 여부 확인
        JsonArray arr = new JsonArray();
        for (int i = 0; i < Math.min(limit, rows.size()); i++) arr.add(postJson(rows.get(i)));
        JsonObject res = new JsonObject();
        res.add("posts", arr);
        res.addProperty("hasMore", rows.size() > limit);
        return res;
    }

    private JsonObject getPost(JsonObject data) throws ApiException, SQLException {
        if (ClientHandler.getString(data, "postId") == null) throw ApiException.validation("postId", "postId 가 필요합니다.");
        BoardDAO.PostRow p = service.getPost(ClientHandler.getInt(data, "postId"));
        if (p == null) throw new ApiException(ApiException.NOT_FOUND, "삭제되었거나 없는 게시글입니다.");
        return postJson(p);
    }

    /**
     * 게시글 등록. 학생(GUEST): 건의(INQUIRY)·기타(ETC)만, 작성자 이름은 요청값(없으면 익명).
     * 기사(DRIVER): 분실물(LOST_ITEM)도 가능, 작성자는 로그인한 기사 이름으로 고정.
     */
    private JsonObject createPost(ClientHandler client, JsonObject data) throws ApiException, SQLException {
        boolean driver = client.getRole() == ClientHandler.Role.DRIVER;
        String category = ClientHandler.getString(data, "category");
        if (category == null || !POST_CATEGORIES.contains(category)) {
            throw ApiException.validation("category", "분류는 INQUIRY, LOST_ITEM, ETC 중 하나여야 합니다.");
        }
        if ("LOST_ITEM".equals(category) && !driver) {
            throw new ApiException(ApiException.FORBIDDEN, "분실물 습득 글은 기사만 등록할 수 있습니다.");
        }

        String title = trimOrNull(ClientHandler.getString(data, "title"));
        String content = trimOrNull(ClientHandler.getString(data, "content"));
        if (title == null) throw ApiException.validation("title", "제목을 입력해 주세요.");
        if (title.length() > MAX_TITLE) throw ApiException.validation("title", "제목은 " + MAX_TITLE + "자 이내로 입력해 주세요.");
        if (content == null) throw ApiException.validation("content", "내용을 입력해 주세요.");
        if (content.length() > MAX_CONTENT) throw ApiException.validation("content", "내용은 " + MAX_CONTENT + "자 이내로 입력해 주세요.");

        String author;
        if (driver) {
            author = client.getDriverName();
        } else {
            author = trimOrNull(ClientHandler.getString(data, "authorName"));
            if (author == null) author = "익명";
            if (author.length() > MAX_AUTHOR) throw ApiException.validation("authorName", "작성자 이름은 " + MAX_AUTHOR + "자 이내로 입력해 주세요.");
        }

        BoardDAO.PostRow saved = service.createPost(category, title, content, author, driver ? "DRIVER" : "STUDENT");
        server.log(client.describe() + " 게시글 등록: [" + category + "] " + title);
        server.firePostCreated(category, title);   // 관리자 [게시글 관리] 바로 새로고침

        JsonObject res = new JsonObject();
        res.addProperty("postId", saved.postId);
        res.addProperty("createdAt", saved.createdAt);
        return res;
    }

    private static JsonObject postJson(BoardDAO.PostRow p) {
        JsonObject o = new JsonObject();
        o.addProperty("postId", p.postId);
        o.addProperty("category", p.category);
        o.addProperty("title", p.title);
        if (p.content != null) o.addProperty("content", p.content);
        o.addProperty("authorName", p.authorName);
        o.addProperty("authorRole", p.authorRole);
        o.addProperty("createdAt", p.createdAt);
        return o;
    }

    private static String trimOrNull(String s) {
        if (s == null) return null;
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    private static JsonObject reportJson(ShuttleDTO.OperationReport r) {
        JsonObject o = new JsonObject();
        o.addProperty("passengers", r.passengers);
        if (r.stationName != null) o.addProperty("station", r.stationName);
        else o.add("station", JsonNull.INSTANCE);
        o.addProperty("status", r.status);
        o.addProperty("updatedAt", r.updatedAt);
        return o;
    }

    /** "천안역_평일" → "천안역" */
    private static String lineOf(String routeName) {
        int i = routeName.indexOf('_');
        return i > 0 ? routeName.substring(0, i) : routeName;
    }

    private static String directionLabel(String directionType) {
        if ("TO_CAMPUS".equals(directionType)) return "등교";
        if ("FROM_CAMPUS".equals(directionType)) return "하교";
        return "왕복";
    }

    static String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date());
    }
}
