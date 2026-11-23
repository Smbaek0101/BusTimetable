import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 앱 시간표 조회 (소켓 통신 명세서 6장: GET_ROUTES, GET_SCHEDULE).
 * 노선 하나의 회차·정거장 시각을 쿼리 몇 번으로 한꺼번에 읽고, 회차마다
 *  - stops: 시간표 칸(route_station 순서, SKIP 포함)
 *  - legs : 앱 화면용 방향별 구간 (하교: 캠퍼스 → 회차 지점 / 등교: 출발 정거장 → 캠퍼스), 경유지 포함
 * 을 만든다. 경유지 계산은 기사 앱과 같은 DriverTripDAO.buildPathStops 를 쓴다.
 */
public class ScheduleDAO {

    private static final String[] DAY_CODES = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
    private static final String[] DAY_COLUMNS = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};

    public static class RouteRow {
        public String routeName;
        public String line;          // 천안역_평일 → 천안역
        public String dayType;       // WEEKDAY / SATURDAY / SUNDAY
        public String toCampusPath;
        public String fromCampusPath;
    }

    /** 방향별 구간 정거장 1개 */
    public static class LegStop {
        public String station;       // DB 정거장 이름 (운행 보고와 맞춰 볼 때 사용)
        public String name;          // 화면용 이름 ("(출발)/(도착)" 제거)
        public String time;          // 정시가 있으면 HH:mm
        public boolean stop;         // false = 정차하지 않는 경유지
        public Integer minOffset;    // "5~10분" 처럼 앞 정시 정거장 출발 후 걸리는 시간 (분)
        public Integer maxOffset;
    }

    public static class Leg {
        public String direction;     // FROM_CAMPUS (하교) / TO_CAMPUS (등교)
        public String departure;     // HH:mm
        public String arrival;       // HH:mm (없으면 null)
        public final List<LegStop> stops = new ArrayList<>();

        // 기사 운행 보고(오늘)로 채우는 실시간 정보. 보고가 없으면 liveStopIndex = null
        public Integer liveStopIndex;   // 최근 도착 정거장 위치 (-1 = 아직 이 구간에 오지 않음)
        public Integer livePassengers;  // 이 구간을 지금 달리는 중일 때만
        public Integer liveCapacity;
        public String liveUpdatedAt;
        public String liveStatus;       // 기사 보고 상태 (RUNNING / COMPLETED …)
        public String liveStation;      // 기사가 마지막으로 보고한 정거장 (앞 구간을 달리는 중이어도 채움)
    }

    public static class ScheduleTrip {
        public int dispatchId;
        public int turn;
        public final List<String> days = new ArrayList<>();
        public String directionType;
        public boolean allowStudentHall;
        public int busCount;
        public String note;
        public Integer capacity;     // 기본 담당 차량 좌석 수 합계 (운행 전 "정원 45석" 표시용, 배정 없으면 null)
        public final List<ShuttleDTO.TripStop> stops = new ArrayList<>();
        public final List<Leg> legs = new ArrayList<>();
    }

    public static class Schedule {
        public String routeName;
        public final List<String> stations = new ArrayList<>();
        public final List<ScheduleTrip> trips = new ArrayList<>();
    }

    // ------------------------------------------------------------------
    // GET_ROUTES
    // ------------------------------------------------------------------

    /** 특수일 운행 예외 (날짜 yyyy-MM-dd → NO_SERVICE / AS_SUNDAY / AS_SATURDAY), 날짜순 */
    public Map<String, String> selectCalendarExceptions() throws SQLException {
        Map<String, String> map = new LinkedHashMap<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT DATE_FORMAT(exception_date, '%Y-%m-%d'), operation_type FROM calendar_exception ORDER BY exception_date");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) map.put(rs.getString(1), rs.getString(2));
        }
        return map;
    }

    public List<RouteRow> selectRoutes() throws SQLException {
        String sql = "SELECT route_name, day_category, to_campus_path, from_campus_path FROM route ORDER BY route_id";
        List<RouteRow> list = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                RouteRow r = new RouteRow();
                r.routeName = rs.getString("route_name");
                int i = r.routeName.indexOf('_');
                r.line = i > 0 ? r.routeName.substring(0, i) : r.routeName;
                r.dayType = rs.getString("day_category");
                r.toCampusPath = rs.getString("to_campus_path");
                r.fromCampusPath = rs.getString("from_campus_path");
                list.add(r);
            }
        }
        return list;
    }

    // ------------------------------------------------------------------
    // GET_SCHEDULE
    // ------------------------------------------------------------------

    /** 노선 시간표. dayCode(MON~SUN)가 있으면 그 요일에 운행하는 회차만. 노선이 없으면 null */
    public Schedule selectSchedule(String routeName, String dayCode) throws SQLException {
        String dayColumn = null;
        if (dayCode != null) {
            for (int i = 0; i < DAY_CODES.length; i++) {
                if (DAY_CODES[i].equals(dayCode)) dayColumn = DAY_COLUMNS[i];   // SQL 에 넣는 컬럼명은 이 목록에서만
            }
            if (dayColumn == null) throw new IllegalArgumentException("잘못된 요일: " + dayCode);
        }

        try (Connection conn = DBConnectionManager.getConnection()) {
            // 1) 노선
            int routeId;
            String fromPath, toPath;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT route_id, from_campus_path, to_campus_path FROM route WHERE route_name = ?")) {
                ps.setString(1, routeName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    routeId = rs.getInt(1);
                    fromPath = rs.getString(2);
                    toPath = rs.getString(3);
                }
            }

            Schedule schedule = new Schedule();
            schedule.routeName = routeName;

            // 2) 노선 정거장 순서와 회차 지점(TURNAROUND)
            String turnaround = null;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT s.station_name, rs.direction FROM route_station rs JOIN station s ON rs.station_id = s.station_id " +
                    "WHERE rs.route_id = ? ORDER BY rs.stop_order")) {
                ps.setInt(1, routeId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        schedule.stations.add(rs.getString(1));
                        if ("TURNAROUND".equals(rs.getString(2))) turnaround = rs.getString(1);
                    }
                }
            }

            // 3) 회차
            Map<Integer, ScheduleTrip> byId = new LinkedHashMap<>();
            String dispatchSql = "SELECT dispatch_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, " +
                    "allow_student_hall, bus_count, special_note FROM dispatch WHERE route_id = ?" +
                    (dayColumn != null ? " AND " + dayColumn + " = 1" : "") +
                    " ORDER BY turn_number, dispatch_id";
            try (PreparedStatement ps = conn.prepareStatement(dispatchSql)) {
                ps.setInt(1, routeId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ScheduleTrip t = new ScheduleTrip();
                        t.dispatchId = rs.getInt("dispatch_id");
                        t.turn = rs.getInt("turn_number");
                        t.directionType = rs.getString("direction_type");
                        for (int i = 0; i < DAY_COLUMNS.length; i++) {
                            if (rs.getBoolean(DAY_COLUMNS[i])) t.days.add(DAY_CODES[i]);
                        }
                        t.allowStudentHall = rs.getBoolean("allow_student_hall");
                        t.busCount = rs.getInt("bus_count");
                        t.note = rs.getString("special_note");
                        byId.put(t.dispatchId, t);
                        schedule.trips.add(t);
                    }
                }
            }
            if (schedule.trips.isEmpty()) return schedule;

            // 4) 회차별 정거장 시각 (노선 정거장 순서)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT td.dispatch_id, s.station_name, td.stop_status, TIME_FORMAT(td.scheduled_time, '%H:%i') AS t, " +
                    "       td.min_offset_min, td.max_offset_min " +
                    "FROM timetable_detail td JOIN dispatch d ON td.dispatch_id = d.dispatch_id " +
                    "JOIN station s ON td.station_id = s.station_id " +
                    "LEFT JOIN route_station rs ON rs.route_id = d.route_id AND rs.station_id = td.station_id " +
                    "WHERE d.route_id = ? ORDER BY td.dispatch_id, IFNULL(rs.stop_order, 999), td.detail_id")) {
                ps.setInt(1, routeId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ScheduleTrip t = byId.get(rs.getInt("dispatch_id"));
                        if (t == null) continue;   // 요일 조건에 맞지 않는 회차
                        ShuttleDTO.TripStop s = new ShuttleDTO.TripStop();
                        s.stationName = rs.getString("station_name");
                        s.status = rs.getString("stop_status");
                        s.time = rs.getString("t");
                        s.minOffset = (Integer) rs.getObject("min_offset_min");
                        s.maxOffset = (Integer) rs.getObject("max_offset_min");
                        t.stops.add(s);
                    }
                }
            }

            // 5) 기본 담당 차량 좌석 수 (운행 전에도 정원을 보여 주기 위해)
            //    요일을 지정하면 그 요일에 실제로 다니는 호차만 더함 (예: 2호차는 월·화만 → 수요일은 1대 정원)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT db.dispatch_id, SUM(b.capacity) FROM dispatch_bus db JOIN bus b ON db.bus_id = b.bus_id " +
                    "JOIN dispatch d ON db.dispatch_id = d.dispatch_id WHERE d.route_id = ?" +
                    (dayCode != null ? " AND FIND_IN_SET(?, db.active_days) > 0" : "") +
                    " GROUP BY db.dispatch_id")) {
                ps.setInt(1, routeId);
                if (dayCode != null) ps.setString(2, dayCode);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ScheduleTrip t = byId.get(rs.getInt(1));
                        if (t != null) t.capacity = rs.getInt(2);
                    }
                }
            }

            // 6) 경유지 포함 방향별 구간
            Set<String> stationNames = new LinkedHashSet<>();
            try (PreparedStatement ps = conn.prepareStatement("SELECT station_name FROM station");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) stationNames.add(rs.getString(1));
            }
            for (ScheduleTrip t : schedule.trips) {
                List<ShuttleDTO.TripStop> path = DriverTripDAO.buildPathStops(t.directionType, fromPath, toPath, t.stops, stationNames);
                buildLegs(t, path, turnaround);
            }
            return schedule;
        }
    }

    /** 운행 순서 정거장을 회차 지점에서 나눠 하교(캠퍼스 출발)·등교(캠퍼스 도착) 구간으로 */
    private static void buildLegs(ScheduleTrip t, List<ShuttleDTO.TripStop> path, String turnaround) {
        if (path.isEmpty()) return;
        int split = -1;
        for (int i = 0; i < path.size(); i++) {
            if (path.get(i).stationName.equals(turnaround)) split = i;
        }
        if ("TO_CAMPUS".equals(t.directionType)) {
            addLeg(t, "TO_CAMPUS", path);
        } else if ("FROM_CAMPUS".equals(t.directionType) || split < 0) {
            addLeg(t, "FROM_CAMPUS", path);
        } else {   // ROUND_TRIP: 회차 지점까지 하교, 회차 지점부터 등교
            addLeg(t, "FROM_CAMPUS", path.subList(0, split + 1));
            addLeg(t, "TO_CAMPUS", path.subList(split, path.size()));
        }
    }

    private static void addLeg(ScheduleTrip t, String direction, List<ShuttleDTO.TripStop> stops) {
        if (stops.size() < 2) return;
        Leg leg = new Leg();
        leg.direction = direction;
        for (ShuttleDTO.TripStop s : stops) {
            LegStop ls = new LegStop();
            ls.station = s.stationName;
            ls.name = displayName(s.stationName);
            ls.time = "SCHEDULED".equals(s.status) ? s.time : null;
            ls.stop = !"PASS_THROUGH".equals(s.status);
            ls.minOffset = s.minOffset;
            ls.maxOffset = s.maxOffset;
            leg.stops.add(ls);
            if (ls.time != null) {
                if (leg.departure == null) leg.departure = ls.time;
                leg.arrival = ls.time;
            }
        }
        if (leg.departure != null) t.legs.add(leg);   // 정시가 하나도 없는 구간은 화면에 표시할 출발 시각이 없으므로 제외
    }

    /**
     * 오늘 운행 보고(operation_log)를 구간에 붙인다. 회차의 가장 최근 보고 기준.
     * 보고된 정거장이 들어 있는 구간 = 지금 달리는 구간(인원·정원·위치),
     * 그보다 앞 구간 = 지나감(위치 = 마지막 정거장), 뒤 구간 = 아직 오지 않음(위치 -1).
     * 회차 지점처럼 두 구간에 모두 있는 정거장이면 뒤(등교) 구간을 시작한 것으로 본다.
     */
    public static void attachLive(Schedule schedule, Map<String, ShuttleDTO.OperationReport> reports) {
        for (ScheduleTrip t : schedule.trips) {
            ShuttleDTO.OperationReport latest = null;
            for (int seq = 1; seq <= Math.max(1, t.busCount); seq++) {
                ShuttleDTO.OperationReport r = reports.get(t.dispatchId + "-" + seq);
                if (r != null && (latest == null || r.updatedAt.compareTo(latest.updatedAt) > 0)) latest = r;
            }
            if (latest == null || t.legs.isEmpty()) continue;

            int current = 0;
            int currentIndex = -1;
            for (int i = 0; i < t.legs.size(); i++) {
                List<LegStop> stops = t.legs.get(i).stops;
                for (int k = 0; k < stops.size(); k++) {
                    if (stops.get(k).station.equals(latest.stationName)) {
                        current = i;
                        currentIndex = k;
                        break;
                    }
                }
            }
            // 기사가 [운행 완료]를 누름 → 모든 구간 지나감
            if ("COMPLETED".equals(latest.status)) current = t.legs.size();
            for (int i = 0; i < t.legs.size(); i++) {
                Leg leg = t.legs.get(i);
                leg.liveUpdatedAt = latest.updatedAt;
                leg.liveStatus = latest.status;
                leg.liveStation = latest.stationName;
                if (i < current) {
                    leg.liveStopIndex = leg.stops.size() - 1;
                } else if (i > current) {
                    leg.liveStopIndex = -1;
                } else {
                    leg.liveStopIndex = currentIndex;
                    leg.livePassengers = latest.passengers;
                    leg.liveCapacity = latest.capacity;
                }
            }
        }
    }

    /** "아산캠퍼스(출발)" → "아산캠퍼스", "천안역(출발)" → "천안역" */
    static String displayName(String stationName) {
        return stationName.replace("(출발)", "").replace("(도착)", "").trim();
    }
}
