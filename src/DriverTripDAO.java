import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 기사 배정(기본 담당 / 날짜별 임시 배정)과 기사 앱 운행 보고(operation_log) 관련 DB 처리.
 *
 *  - 기본 담당: dispatch_bus (영구. active_days 에 적힌 요일마다 적용)
 *  - 임시 배정: dispatch_bus_override (그 날짜에만 적용. 같은 회차·호차의 기본 담당보다 우선)
 *  - 운행일 판단: calendar_exception (운행 없음 / 일요일 시간표 / 토요일 시간표)
 */
public class DriverTripDAO {

    /** 같은 기사가 연달아 운행할 때 필요한 최소 간격(분). 기본 배정표도 같은 값으로 계산함 */
    public static final int TURNAROUND_MINUTES = 10;

    private static final String[] DAY_CODES = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
    private static final String[] DAY_COLUMNS = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};

    // ------------------------------------------------------------------
    // 운행일
    // ------------------------------------------------------------------

    /** 그날 운행 방식과 적용할 요일. operation: NORMAL / NO_SERVICE / AS_SUNDAY / AS_SATURDAY, dayCode: MON~SUN (운행 없음이면 null) */
    public static class ServiceDay {
        public LocalDate date;
        public String operation;
        public String dayCode;
        public String reason;
    }

    public ServiceDay resolveServiceDay(LocalDate date) throws SQLException {
        ServiceDay sd = new ServiceDay();
        sd.date = date;
        sd.operation = "NORMAL";
        sd.dayCode = DAY_CODES[date.getDayOfWeek().getValue() - 1];

        String sql = "SELECT operation_type, reason FROM calendar_exception WHERE exception_date = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, date);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    sd.operation = rs.getString("operation_type");
                    sd.reason = rs.getString("reason");
                    switch (sd.operation) {
                        case "NO_SERVICE" -> sd.dayCode = null;
                        case "AS_SUNDAY" -> sd.dayCode = "SUN";
                        case "AS_SATURDAY" -> sd.dayCode = "SAT";
                        default -> { }
                    }
                }
            }
        }
        return sd;
    }

    private static String dayColumn(String dayCode) {
        for (int i = 0; i < DAY_CODES.length; i++) {
            if (DAY_CODES[i].equals(dayCode)) return DAY_COLUMNS[i];   // SQL 에 넣는 컬럼명은 이 목록에서만 고름
        }
        throw new IllegalArgumentException("잘못된 요일: " + dayCode);
    }

    // ------------------------------------------------------------------
    // 특정 날짜에 기사가 맡는 운행 (기본 담당 + 임시 배정)
    // ------------------------------------------------------------------

    private static final String WINDOW_COLUMNS =
            "(SELECT TIME_FORMAT(MIN(t.scheduled_time), '%H:%i') FROM timetable_detail t " +
            "  WHERE t.dispatch_id = d.dispatch_id AND t.stop_status = 'SCHEDULED') AS st, " +
            "(SELECT TIME_FORMAT(MAX(t.scheduled_time), '%H:%i') FROM timetable_detail t " +
            "  WHERE t.dispatch_id = d.dispatch_id AND t.stop_status = 'SCHEDULED') AS en ";

    public List<ShuttleDTO.AssignedTrip> selectEffectiveTrips(String driverId, ServiceDay day) throws SQLException {
        List<ShuttleDTO.AssignedTrip> list = new ArrayList<>();
        if (day.dayCode == null) return list;   // 운행 없는 날
        String col = dayColumn(day.dayCode);

        String sql =
                "SELECT d.dispatch_id, db.vehicle_seq, r.route_name, d.turn_number, d.direction_type, 0 AS temp, " + WINDOW_COLUMNS +
                "FROM dispatch_bus db JOIN dispatch d ON db.dispatch_id = d.dispatch_id JOIN route r ON d.route_id = r.route_id " +
                "WHERE db.driver_id = ? AND d." + col + " = 1 AND FIND_IN_SET(?, db.active_days) > 0 " +
                "  AND NOT EXISTS (SELECT 1 FROM dispatch_bus_override o WHERE o.operation_date = ? " +
                "                  AND o.dispatch_id = db.dispatch_id AND o.vehicle_seq = db.vehicle_seq) " +
                "UNION ALL " +
                "SELECT d.dispatch_id, o.vehicle_seq, r.route_name, d.turn_number, d.direction_type, 1 AS temp, " + WINDOW_COLUMNS +
                "FROM dispatch_bus_override o JOIN dispatch d ON o.dispatch_id = d.dispatch_id JOIN route r ON d.route_id = r.route_id " +
                "WHERE o.operation_date = ? AND o.driver_id = ? AND d." + col + " = 1 " +
                "ORDER BY st, dispatch_id, vehicle_seq";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, driverId);
            ps.setString(2, day.dayCode);
            ps.setObject(3, day.date);
            ps.setObject(4, day.date);
            ps.setString(5, driverId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ShuttleDTO.AssignedTrip t = new ShuttleDTO.AssignedTrip();
                    t.dispatchId = rs.getInt("dispatch_id");
                    t.vehicleSeq = rs.getInt("vehicle_seq");
                    t.routeName = rs.getString("route_name");
                    t.turnNumber = rs.getInt("turn_number");
                    t.directionType = rs.getString("direction_type");
                    t.temporary = rs.getInt("temp") == 1;
                    t.startTime = rs.getString("st");
                    t.endTime = rs.getString("en");
                    list.add(t);
                }
            }
        }
        return list;
    }

    // ------------------------------------------------------------------
    // 회차 정보
    // ------------------------------------------------------------------

    /** 회차의 정거장 목록 (노선 정거장 순서) */
    public List<ShuttleDTO.TripStop> selectStops(int dispatchId) throws SQLException {
        String sql = "SELECT s.station_name, td.stop_status, TIME_FORMAT(td.scheduled_time, '%H:%i') AS t, " +
                "       td.min_offset_min, td.max_offset_min " +
                "FROM timetable_detail td " +
                "JOIN station s ON td.station_id = s.station_id " +
                "JOIN dispatch d ON td.dispatch_id = d.dispatch_id " +
                "LEFT JOIN route_station rs ON rs.route_id = d.route_id AND rs.station_id = td.station_id " +
                "WHERE td.dispatch_id = ? " +
                "ORDER BY IFNULL(rs.stop_order, 999), td.detail_id";
        List<ShuttleDTO.TripStop> list = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dispatchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ShuttleDTO.TripStop s = new ShuttleDTO.TripStop();
                    s.stationName = rs.getString("station_name");
                    s.status = rs.getString("stop_status");
                    s.time = rs.getString("t");
                    s.minOffset = (Integer) rs.getObject("min_offset_min");
                    s.maxOffset = (Integer) rs.getObject("max_offset_min");
                    list.add(s);
                }
            }
        }
        return list;
    }

    /**
     * 기사가 실제로 지나가는 모든 정거장(경유지 포함)을 운행 순서대로.
     * 노선의 하교 경로(from_campus_path)·등교 경로(to_campus_path) 문자열을 기준으로 만들고,
     * 시간표(timetable_detail)에 있는 정거장은 그 상태·예정 시각을, 없는 곳은 PASS_THROUGH(경유)로 채운다.
     *  - 왕복: 하교 경로 전체 + 회차 지점부터의 등교 경로
     *  - 등교 전용: 등교 경로를 이 회차가 실제로 출발하는 정거장(SKIP 이 아닌 첫 정거장)부터
     *  - 하교 전용: 하교 경로 전체
     */
    public List<ShuttleDTO.TripStop> selectPathStops(int dispatchId) throws SQLException {
        String sql = "SELECT d.direction_type, r.from_campus_path, r.to_campus_path " +
                "FROM dispatch d JOIN route r ON d.route_id = r.route_id WHERE d.dispatch_id = ?";
        String direction = null, fromPath = null, toPath = null;
        Set<String> stationNames = new LinkedHashSet<>();
        try (Connection conn = DBConnectionManager.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, dispatchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        direction = rs.getString(1);
                        fromPath = rs.getString(2);
                        toPath = rs.getString(3);
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT station_name FROM station");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) stationNames.add(rs.getString(1));
            }
        }
        List<ShuttleDTO.TripStop> timetable = selectStops(dispatchId);
        if (direction == null || fromPath == null || toPath == null) return timetable;

        Map<String, ShuttleDTO.TripStop> byName = new HashMap<>();
        for (ShuttleDTO.TripStop s : timetable) byName.put(s.stationName, s);

        List<String> from = resolvePath(fromPath, stationNames, true);
        List<String> to = resolvePath(toPath, stationNames, false);

        List<ShuttleDTO.TripStop> result = new ArrayList<>();
        if ("FROM_CAMPUS".equals(direction)) {
            appendPathStops(result, from, byName, "FROM_CAMPUS");
        } else if ("TO_CAMPUS".equals(direction)) {
            int start = 0;
            for (int i = 0; i < to.size(); i++) {
                ShuttleDTO.TripStop t = byName.get(to.get(i));
                if (t != null && !"SKIP".equals(t.status)) {
                    start = i;
                    break;
                }
            }
            appendPathStops(result, to.subList(start, to.size()), byName, "TO_CAMPUS");
        } else {
            // 회차 지점의 하교 도착과 등교 출발을 별도 단계로 둠.
            String turnaround = from.isEmpty() ? null : from.get(from.size() - 1);
            int idx = to.indexOf(turnaround);
            appendPathStops(result, from, byName, "FROM_CAMPUS");
            if (idx >= 0 && !result.isEmpty()) {
                ShuttleDTO.TripStop arrival = result.get(result.size() - 1);
                if (turnaround.equals(arrival.stationName)) arrival.time = null;
            }
            appendPathStops(result, to.subList(Math.max(0, idx), to.size()), byName, "TO_CAMPUS");
        }
        return result.isEmpty() ? timetable : result;
    }

    private static void appendPathStops(List<ShuttleDTO.TripStop> result, List<String> names,
                                        Map<String, ShuttleDTO.TripStop> timetable, String leg) {
        for (String name : names) {
            ShuttleDTO.TripStop scheduled = timetable.get(name);
            if (scheduled != null && "SKIP".equals(scheduled.status)) continue;
            ShuttleDTO.TripStop stop = new ShuttleDTO.TripStop();
            stop.stationName = name;
            stop.leg = leg;
            stop.status = scheduled == null ? "PASS_THROUGH" : scheduled.status;
            if (scheduled != null) stop.time = scheduled.time;
            result.add(stop);
        }
    }

    /**
     * 경로 문자열 "아산캠퍼스 > 탕정역 > 천안아산역" 을 station 테이블 이름으로 바꿈.
     * 아산캠퍼스 → 하교 경로 첫 정거장이면 (출발), 등교 경로 마지막이면 (도착).
     * 그 외 이름이 station 에 없으면 "이름(출발)" 이 있는지 확인 (예: 천안아산역 → 천안아산역(출발))
     */
    private static List<String> resolvePath(String path, Set<String> stationNames, boolean fromCampus) {
        List<String> list = new ArrayList<>();
        String[] parts = path.split(">");
        for (int i = 0; i < parts.length; i++) {
            String raw = parts[i].trim();
            if (raw.isEmpty()) continue;
            String name = raw;
            if (!stationNames.contains(raw)) {
                if (raw.contains("캠퍼스")) {
                    name = raw + (fromCampus ? "(출발)" : "(도착)");
                } else if (stationNames.contains(raw + "(출발)")) {
                    name = raw + "(출발)";
                }
            }
            list.add(name);
        }
        return list;
    }

    /** 회차의 운행 시간대 [시작, 끝] (분 단위). 정시가 하나도 없으면 null */
    public int[] selectWindow(int dispatchId) throws SQLException {
        String sql = "SELECT TIME_FORMAT(MIN(scheduled_time), '%H:%i') st, TIME_FORMAT(MAX(scheduled_time), '%H:%i') en " +
                "FROM timetable_detail WHERE dispatch_id = ? AND stop_status = 'SCHEDULED'";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dispatchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString("st") != null) {
                    return new int[]{toMinutes(rs.getString("st")), toMinutes(rs.getString("en"))};
                }
            }
        }
        return null;
    }

    /** 회차가 운행하는 요일 코드 목록 (예: MON,TUE,WED,THU) */
    public Set<String> selectDispatchDays(int dispatchId) throws SQLException {
        String sql = "SELECT mon, tue, wed, thu, fri, sat, sun FROM dispatch WHERE dispatch_id = ?";
        Set<String> days = new LinkedHashSet<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dispatchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    for (int i = 0; i < DAY_COLUMNS.length; i++) {
                        if (rs.getBoolean(DAY_COLUMNS[i])) days.add(DAY_CODES[i]);
                    }
                }
            }
        }
        return days;
    }

    /** 기사의 전담 버스 [bus_id, capacity, plate] (없으면 null) */
    public Object[] selectDriverBus(String driverId) throws SQLException {
        String sql = "SELECT bus_id, capacity, plate_number FROM bus WHERE driver_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, driverId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new Object[]{rs.getInt(1), rs.getInt(2), rs.getString(3)};
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 배정 시간 충돌 검사 (관리자 배정 시 경고용)
    // ------------------------------------------------------------------

    /** 기본 담당(영구)으로 배정할 때: 같은 요일에 시간이 겹치는 이 기사의 다른 기본 담당 회차 */
    public List<String> findPermanentConflicts(String driverId, int dispatchId) throws SQLException {
        List<String> result = new ArrayList<>();
        int[] target = selectWindow(dispatchId);
        Set<String> targetDays = selectDispatchDays(dispatchId);
        if (target == null) return result;

        String sql = "SELECT r.route_name, d.turn_number, db.vehicle_seq, db.active_days, " + WINDOW_COLUMNS +
                "FROM dispatch_bus db JOIN dispatch d ON db.dispatch_id = d.dispatch_id JOIN route r ON d.route_id = r.route_id " +
                "WHERE db.driver_id = ? AND db.dispatch_id <> ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, driverId);
            ps.setInt(2, dispatchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (rs.getString("st") == null) continue;
                    Set<String> common = new LinkedHashSet<>(List.of(rs.getString("active_days").split(",")));
                    common.retainAll(targetDays);
                    if (common.isEmpty()) continue;
                    int st = toMinutes(rs.getString("st")), en = toMinutes(rs.getString("en"));
                    if (overlaps(target, st, en)) {
                        result.add(rs.getString("route_name") + " " + rs.getInt("turn_number") + "회 "
                                + rs.getString("st") + "~" + rs.getString("en") + " (" + String.join(",", common) + ")");
                    }
                }
            }
        }
        return result;
    }

    /** 임시 배정할 때: 그날 이 기사가 실제로 맡는 운행 중 시간이 겹치는 것 */
    public List<String> findDateConflicts(String driverId, int dispatchId, LocalDate date) throws SQLException {
        List<String> result = new ArrayList<>();
        int[] target = selectWindow(dispatchId);
        if (target == null) return result;
        for (ShuttleDTO.AssignedTrip t : selectEffectiveTrips(driverId, resolveServiceDay(date))) {
            if (t.dispatchId == dispatchId || t.startTime == null) continue;
            if (overlaps(target, toMinutes(t.startTime), toMinutes(t.endTime))) {
                result.add(t.routeName + " " + t.turnNumber + "회 " + t.startTime + "~" + t.endTime
                        + (t.temporary ? " (임시)" : ""));
            }
        }
        return result;
    }

    private static boolean overlaps(int[] a, int st, int en) {
        return !(en + TURNAROUND_MINUTES <= a[0] || a[1] + TURNAROUND_MINUTES <= st);
    }

    static int toMinutes(String hhmm) {
        String[] p = hhmm.split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    // ------------------------------------------------------------------
    // 임시 배정 (dispatch_bus_override)
    // ------------------------------------------------------------------

    /** 날짜 + 회차 + 호차의 임시 배정을 저장 (이미 있으면 바꿈). driverId 가 null 이면 그날 담당 기사 없음 */
    public void upsertOverride(LocalDate date, int dispatchId, int vehicleSeq, String driverId, String reason) throws SQLException {
        String sql = "INSERT INTO dispatch_bus_override (operation_date, dispatch_id, vehicle_seq, driver_id, reason) " +
                "VALUES (?, ?, ?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE driver_id = VALUES(driver_id), reason = VALUES(reason), created_at = CURRENT_TIMESTAMP";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, date);
            ps.setInt(2, dispatchId);
            ps.setInt(3, vehicleSeq);
            if (driverId == null) ps.setNull(4, Types.VARCHAR);
            else ps.setString(4, driverId);
            if (reason == null || reason.isBlank()) ps.setNull(5, Types.VARCHAR);
            else ps.setString(5, reason.trim());
            ps.executeUpdate();
        }
    }

    /** 임시 배정 해제 → 그날도 기본 담당 기사가 운행. 지운 행 수 반환 */
    public int deleteOverride(LocalDate date, int dispatchId, int vehicleSeq) throws SQLException {
        String sql = "DELETE FROM dispatch_bus_override WHERE operation_date = ? AND dispatch_id = ? AND vehicle_seq = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, date);
            ps.setInt(2, dispatchId);
            ps.setInt(3, vehicleSeq);
            return ps.executeUpdate();
        }
    }

    /** 회차·호차의 기본 담당과 그 날짜의 임시 배정 */
    public ShuttleDTO.SlotAssignment selectSlot(int dispatchId, int vehicleSeq, LocalDate date) throws SQLException {
        ShuttleDTO.SlotAssignment slot = new ShuttleDTO.SlotAssignment();
        String baseSql = "SELECT db.driver_id, CONCAT(d.name, '(', b.plate_number, ')') AS label " +
                "FROM dispatch_bus db JOIN driver d ON db.driver_id = d.driver_id JOIN bus b ON db.bus_id = b.bus_id " +
                "WHERE db.dispatch_id = ? AND db.vehicle_seq = ?";
        String overrideSql = "SELECT o.driver_id, o.reason, CONCAT(d.name, '(', IFNULL(b.plate_number, '차량 없음'), ')') AS label " +
                "FROM dispatch_bus_override o LEFT JOIN driver d ON o.driver_id = d.driver_id " +
                "LEFT JOIN bus b ON b.driver_id = o.driver_id " +
                "WHERE o.operation_date = ? AND o.dispatch_id = ? AND o.vehicle_seq = ?";
        try (Connection conn = DBConnectionManager.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(baseSql)) {
                ps.setInt(1, dispatchId);
                ps.setInt(2, vehicleSeq);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        slot.baseDriverId = rs.getString("driver_id");
                        slot.baseLabel = rs.getString("label");
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(overrideSql)) {
                ps.setObject(1, date);
                ps.setInt(2, dispatchId);
                ps.setInt(3, vehicleSeq);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        slot.hasOverride = true;
                        slot.overrideDriverId = rs.getString("driver_id");
                        slot.overrideLabel = slot.overrideDriverId == null ? null : rs.getString("label");
                        slot.overrideReason = rs.getString("reason");
                    }
                }
            }
        }
        return slot;
    }

    // ------------------------------------------------------------------
    // 운행 보고 (operation_log)
    // ------------------------------------------------------------------

    /** (날짜, 회차, 호차) 의 운행 현황을 저장 (이미 있으면 바꿈) */
    public ShuttleDTO.OperationReport upsertReport(LocalDate date, int dispatchId, int vehicleSeq, String driverId,
                                                   Integer busId, String stationName, String leg, int passengers, String status)
            throws SQLException {
        String sql = "INSERT INTO operation_log (operation_date, dispatch_id, vehicle_seq, driver_id, bus_id, " +
                "                           current_station_id, current_leg, current_passengers, status) " +
                "VALUES (?, ?, ?, ?, ?, (SELECT station_id FROM station WHERE station_name = ?), ?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE driver_id = VALUES(driver_id), bus_id = VALUES(bus_id), " +
                "  current_station_id = VALUES(current_station_id), current_leg = VALUES(current_leg), " +
                "  current_passengers = VALUES(current_passengers), " +
                "  status = VALUES(status), updated_at = CURRENT_TIMESTAMP";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, date);
            ps.setInt(2, dispatchId);
            ps.setInt(3, vehicleSeq);
            ps.setString(4, driverId);
            if (busId == null) ps.setNull(5, Types.INTEGER);
            else ps.setInt(5, busId);
            if (stationName == null) ps.setNull(6, Types.VARCHAR);
            else ps.setString(6, stationName);
            ps.setString(7, leg);
            ps.setInt(8, passengers);
            ps.setString(9, status);
            ps.executeUpdate();
        }
        return selectReports(date).get(dispatchId + "-" + vehicleSeq);
    }

    /** 그날의 운행 보고 전체. key = "회차ID-호차" */
    public Map<String, ShuttleDTO.OperationReport> selectReports(LocalDate date) throws SQLException {
        String sql = "SELECT ol.dispatch_id, ol.vehicle_seq, ol.current_passengers, s.station_name, ol.status, ol.current_leg, " +
                "       DATE_FORMAT(ol.updated_at, '%Y-%m-%d %H:%i:%s') AS updated " +
                "FROM operation_log ol LEFT JOIN station s ON ol.current_station_id = s.station_id " +
                "WHERE ol.operation_date = ?";
        Map<String, ShuttleDTO.OperationReport> map = new HashMap<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, date);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getInt("dispatch_id") + "-" + rs.getInt("vehicle_seq"), readReport(rs));
                }
            }
        }
        return map;
    }

    public List<ShuttleDTO.PublicBusStatus> selectPublicBusStatuses(ServiceDay day, String line) throws SQLException {
        List<ShuttleDTO.PublicBusStatus> result = new ArrayList<>();
        if (day.dayCode == null) return result;
        String column = dayColumn(day.dayCode);
        String dayType = switch (day.dayCode) {
            case "SAT" -> "SATURDAY";
            case "SUN" -> "SUNDAY";
            default -> "WEEKDAY";
        };
        // 같은 노선·운행일 안에서 순번, 방향, 출발 분이 모두 같은 배차만 구별할 수 없다.
        // 배정이나 보고가 없는 배차도 중복 판정에 포함하고, 호차는 운행 보고에서 개별 조회한다.
        String sql = """
                SELECT ol.dispatch_id, ol.vehicle_seq, trip.turn_number, trip.departure, b.capacity,
                       ol.current_passengers, s.station_name, ol.status, ol.current_leg,
                       DATE_FORMAT(ol.updated_at, '%Y-%m-%d %H:%i:%s') AS updated
                FROM (
                    SELECT MIN(leg.dispatch_id) AS dispatch_id, leg.turn_number, leg.report_leg, leg.departure
                    FROM (
                        SELECT d.dispatch_id, d.turn_number,
                               CASE WHEN rs.direction = 'FROM_CAMPUS' THEN 'FROM_CAMPUS' ELSE 'TO_CAMPUS' END AS report_leg,
                               TIME_FORMAT(MIN(td.scheduled_time), '%H:%i') AS departure
                        FROM dispatch d
                        JOIN route r ON r.route_id = d.route_id
                        JOIN timetable_detail td ON td.dispatch_id = d.dispatch_id
                        JOIN route_station rs ON rs.route_id = d.route_id AND rs.station_id = td.station_id
                        WHERE SUBSTRING_INDEX(r.route_name, '_', 1) = ? AND r.day_category = ? AND d.{day} = 1
                          AND td.stop_status = 'SCHEDULED' AND td.scheduled_time IS NOT NULL
                          AND (d.direction_type = 'ROUND_TRIP' OR d.direction_type = rs.direction
                               OR (d.direction_type = 'TO_CAMPUS' AND rs.direction = 'TURNAROUND'))
                        GROUP BY d.dispatch_id, d.turn_number, report_leg
                    ) leg
                    GROUP BY leg.turn_number, leg.report_leg, leg.departure
                    HAVING COUNT(*) = 1
                ) trip
                JOIN operation_log ol ON ol.dispatch_id = trip.dispatch_id AND ol.current_leg = trip.report_leg
                LEFT JOIN bus b ON b.bus_id = ol.bus_id
                LEFT JOIN station s ON s.station_id = ol.current_station_id
                LEFT JOIN dispatch_bus_override o ON o.operation_date = ol.operation_date
                     AND o.dispatch_id = ol.dispatch_id AND o.vehicle_seq = ol.vehicle_seq
                WHERE ol.operation_date = ?
                  AND ((o.override_id IS NOT NULL AND o.driver_id = ol.driver_id)
                       OR (o.override_id IS NULL AND EXISTS (
                           SELECT 1 FROM dispatch_bus db WHERE db.dispatch_id = ol.dispatch_id
                             AND db.vehicle_seq = ol.vehicle_seq AND db.driver_id = ol.driver_id
                             AND FIND_IN_SET(?, db.active_days) > 0)))
                ORDER BY trip.turn_number, trip.departure, ol.vehicle_seq
                """.replace("{day}", column);
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, line);
            ps.setString(2, dayType);
            ps.setObject(3, day.date);
            ps.setString(4, day.dayCode);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ShuttleDTO.PublicBusStatus bus = new ShuttleDTO.PublicBusStatus();
                    bus.dispatchId = rs.getInt("dispatch_id");
                    bus.vehicleSeq = rs.getInt("vehicle_seq");
                    bus.turn = rs.getInt("turn_number");
                    bus.departure = rs.getString("departure");
                    bus.capacity = rs.getObject("capacity", Integer.class);
                    bus.report = readReport(rs);
                    result.add(bus);
                }
            }
        }
        return result;
    }

    private static ShuttleDTO.OperationReport readReport(ResultSet rs) throws SQLException {
        ShuttleDTO.OperationReport report = new ShuttleDTO.OperationReport();
        report.passengers = rs.getInt("current_passengers");
        report.stationName = rs.getString("station_name");
        report.status = rs.getString("status");
        report.updatedAt = rs.getString("updated");
        report.leg = rs.getString("current_leg");
        return report;
    }
}
