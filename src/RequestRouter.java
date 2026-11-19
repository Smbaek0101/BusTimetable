import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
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
    private static final Set<String> PLANNED_COMMANDS = Set.of(
            "GET_ROUTES", "GET_SCHEDULE", "GET_SERVICE_DAY",
            "GET_NOTICES", "GET_POSTS", "GET_POST", "CREATE_POST");

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");
    private static final Map<String, String> PUBLIC_ROUTES = Map.of(
            "cheonan", "천안역", "cheonan_asan", "천안아산역",
            "cheonan_terminal", "천안터미널", "onyang", "온양온천역");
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
                case "GET_BUS_STATUS":
                    return getBusStatus(data);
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

        // 같은 기사가 다른 기기에서 이미 로그인해 있으면 그 연결은 GUEST 로 되돌리고 FORCE_LOGOUT 전송
        server.claimDriverSession(client, info.driverId);
        client.becomeDriver(info.driverId, info.name);
        server.log(client.describe() + " 로그인 성공: " + info.name);

        JsonObject res = new JsonObject();
        res.addProperty("role", ClientHandler.Role.DRIVER.name());
        res.addProperty("driverId", info.driverId);
        res.addProperty("name", info.name);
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
            date = (dateText == null || dateText.isBlank()) ? LocalDate.now(SERVICE_ZONE) : LocalDate.parse(dateText.trim());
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
            JsonArray path = new JsonArray();
            for (ShuttleDTO.TripStop s : service.getTripPathStops(t.dispatchId)) {
                JsonObject po = new JsonObject();
                po.addProperty("station", s.stationName);
                po.addProperty("stop", !"PASS_THROUGH".equals(s.status));
                if (s.leg != null) po.addProperty("leg", s.leg);
                if (s.time != null) po.addProperty("time", s.time);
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
        String requestedLeg = ClientHandler.getString(data, "leg");
        if (requestedLeg != null && !"TO_CAMPUS".equals(requestedLeg) && !"FROM_CAMPUS".equals(requestedLeg)) {
            throw ApiException.validation("leg", "운행 구간은 등교 또는 하교여야 합니다.");
        }
        String status = ClientHandler.getString(data, "status");
        if (status == null || status.isBlank()) status = "RUNNING";
        if (!REPORT_STATUSES.contains(status)) throw ApiException.validation("status", "운행 상태 값이 올바르지 않습니다.");

        // 오늘 이 기사에게 실제로 배정된 운행인지 확인 (기본 담당 + 임시 배정 기준)
        LocalDate today = LocalDate.now(SERVICE_ZONE);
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
        String leg = reportLeg(mine, station, requestedLeg);

        ShuttleDTO.OperationReport saved = service.saveReport(today, dispatchId, vehicleSeq, client.getDriverId(),
                bus != null ? (Integer) bus[0] : null, station, leg, passengers, status);
        server.log(client.describe() + " 운행 보고: " + lineOf(mine.routeName) + " " + mine.turnNumber + "회 "
                + passengers + "명" + (station != null ? " @ " + station : ""));
        return reportJson(saved);
    }

    private String reportLeg(ShuttleDTO.AssignedTrip trip, String station, String requestedLeg)
            throws ApiException, SQLException {
        if (station == null) {
            if (requestedLeg != null) throw ApiException.validation("station", "운행 구간을 저장하려면 정거장이 필요합니다.");
            return "ROUND_TRIP".equals(trip.directionType) ? null : trip.directionType;
        }

        boolean stationFound = false;
        Set<String> legs = new java.util.HashSet<>();
        for (ShuttleDTO.TripStop stop : service.getTripPathStops(trip.dispatchId)) {
            if (!station.equals(stop.stationName)) continue;
            stationFound = true;
            if (stop.leg != null) legs.add(stop.leg);
        }
        if (!stationFound) throw ApiException.validation("station", "이 회차에 없는 정거장입니다: " + station);
        if (legs.isEmpty() && !"ROUND_TRIP".equals(trip.directionType)) legs.add(trip.directionType);
        if (requestedLeg != null) {
            if (!legs.contains(requestedLeg)) {
                throw ApiException.validation("leg", "선택한 정거장과 운행 구간이 일치하지 않습니다.");
            }
            return requestedLeg;
        }
        return legs.size() == 1 ? legs.iterator().next() : null;
    }

    private JsonObject getBusStatus(JsonObject data) throws ApiException, SQLException {
        String routeKey = ClientHandler.getString(data, "routeKey");
        String line = routeKey == null ? null : PUBLIC_ROUTES.get(routeKey);
        if (line == null) throw ApiException.validation("routeKey", "지원하는 노선을 선택해 주세요.");

        String dateText = ClientHandler.getString(data, "date");
        LocalDate date;
        try {
            date = dateText == null ? LocalDate.now(SERVICE_ZONE) : LocalDate.parse(dateText);
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.validation("date", "날짜는 yyyy-MM-dd 형식이어야 합니다.");
        }
        DriverTripDAO.ServiceDay day = service.getServiceDay(date);
        JsonArray trips = new JsonArray();
        if (day.dayCode != null) {
            String prefix = switch (day.dayCode) {
                case "SAT" -> "6";
                case "SUN" -> "7";
                default -> "weekday";
            };
            for (ShuttleDTO.PublicBusStatus bus : service.getPublicBusStatuses(day, line)) {
                if (bus.departure == null) continue;
                String direction = "TO_CAMPUS".equals(bus.report.leg) ? "in" : "out";
                JsonObject trip = new JsonObject();
                trip.addProperty("scheduleKey", prefix + "-" + bus.turn + "-" + direction);
                trip.addProperty("departure", bus.departure);
                trip.addProperty("dispatchId", bus.dispatchId);
                trip.addProperty("vehicleSeq", bus.vehicleSeq);
                trip.addProperty("capacity", bus.capacity);
                trip.add("lastReport", reportJson(bus.report));
                trips.add(trip);
            }
        }
        JsonObject response = new JsonObject();
        response.addProperty("date", date.toString());
        response.addProperty("routeKey", routeKey);
        response.add("trips", trips);
        return response;
    }

    private static JsonObject reportJson(ShuttleDTO.OperationReport r) {
        JsonObject o = new JsonObject();
        o.addProperty("passengers", r.passengers);
        if (r.stationName != null) o.addProperty("station", r.stationName);
        else o.add("station", JsonNull.INSTANCE);
        o.addProperty("status", r.status);
        o.addProperty("updatedAt", r.updatedAt);
        o.addProperty("leg", r.leg);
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
