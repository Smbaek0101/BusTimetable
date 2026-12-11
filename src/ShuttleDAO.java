import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ShuttleDAO {

    // 반환값: String[]{ to_campus_path (등교 경로), from_campus_path (하교 경로) }
    public String[] selectRoutePaths(String routeName) throws SQLException {
        String sql = "SELECT to_campus_path, from_campus_path FROM route WHERE route_name = ? LIMIT 1";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, routeName);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return new String[]{
                            rs.getString("to_campus_path"),
                            rs.getString("from_campus_path")
                    };
                }
            }
        }
        return new String[]{"-", "-"};
    }

    // 1. 노선명으로 경유 정거장 목록 순서대로 조회
    public List<String> selectStationsByRouteName(String routeName) throws SQLException {
        List<String> stations = new ArrayList<>();
        String sql = "SELECT s.station_name FROM route r " +
                "JOIN route_station rs ON r.route_id = rs.route_id " +
                "JOIN station s ON rs.station_id = s.station_id " +
                "WHERE r.route_name = ? ORDER BY rs.stop_order ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, routeName);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    stations.add(rs.getString("station_name"));
                }
            }
        }
        return stations;
    }

    // 2. 노선명 기준 전체 배차 및 정거장별 상세 시간표 조회
    public List<ShuttleDTO.ScheduleRow> selectSchedulesByRouteName(String routeName) throws SQLException {
        List<ShuttleDTO.ScheduleRow> list = new ArrayList<>();
        List<String> stationOrder = selectStationsByRouteName(routeName);

        String dispatchSql =
                "SELECT d.dispatch_id, d.turn_number, d.direction_type, d.mon, d.tue, d.wed, d.thu, d.fri, d.sat, d.sun, " +
                        "       d.allow_student_hall, d.bus_count, d.special_note, " +
                        "       GROUP_CONCAT(CONCAT(dr.name, '(', b.plate_number, ')') ORDER BY db.vehicle_seq SEPARATOR ', ') AS drivers, " +
                        // 오늘 날짜의 임시 배정 (있으면 기본 담당 옆에 표시)
                        "       (SELECT GROUP_CONCAT(CONCAT(o.vehicle_seq, '호차 ', IFNULL(CONCAT(od.name, '(', ob.plate_number, ')'), '기사 없음')) " +
                        "                            ORDER BY o.vehicle_seq SEPARATOR ', ') " +
                        "          FROM dispatch_bus_override o " +
                        "          LEFT JOIN driver od ON o.driver_id = od.driver_id " +
                        "          LEFT JOIN bus ob ON ob.driver_id = o.driver_id " +
                        "         WHERE o.dispatch_id = d.dispatch_id AND o.operation_date = CURDATE()) AS today_override " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "LEFT JOIN dispatch_bus db ON d.dispatch_id = db.dispatch_id " +
                        "LEFT JOIN driver dr ON db.driver_id = dr.driver_id " +
                        "LEFT JOIN bus b ON db.bus_id = b.bus_id " +
                        "WHERE r.route_name = ? " +
                        "GROUP BY d.dispatch_id " +
                        "ORDER BY d.turn_number ASC, d.dispatch_id ASC";

        String detailSql =
                "SELECT s.station_name, td.stop_status, TIME_FORMAT(td.scheduled_time, '%H:%i') AS fmt_time, " +
                        "       td.min_offset_min, td.max_offset_min " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = ?";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmtDisp = conn.prepareStatement(dispatchSql);
             PreparedStatement pstmtDet = conn.prepareStatement(detailSql)) {

            pstmtDisp.setString(1, routeName);
            try (ResultSet rsDisp = pstmtDisp.executeQuery()) {
                while (rsDisp.next()) {
                    ShuttleDTO.ScheduleRow row = new ShuttleDTO.ScheduleRow();
                    row.dispatchId = rsDisp.getInt("dispatch_id");
                    row.turnNumber = rsDisp.getInt("turn_number");
                    row.directionType = rsDisp.getString("direction_type");

                    row.mon = rsDisp.getBoolean("mon");
                    row.tue = rsDisp.getBoolean("tue");
                    row.wed = rsDisp.getBoolean("wed");
                    row.thu = rsDisp.getBoolean("thu");
                    row.fri = rsDisp.getBoolean("fri");
                    row.sat = rsDisp.getBoolean("sat");
                    row.sun = rsDisp.getBoolean("sun");

                    if (row.sat) row.dayInfo = "토";
                    else if (row.sun) row.dayInfo = "일";
                    else if (row.mon && row.tue && row.wed && row.thu && !row.fri) row.dayInfo = "월~목";
                    else row.dayInfo = "월~금";

                    row.allowStudentHall = rsDisp.getBoolean("allow_student_hall");
                    row.busCount = rsDisp.getInt("bus_count");
                    row.specialNote = rsDisp.getString("special_note");
                    String drivers = rsDisp.getString("drivers");
                    row.driverName = (drivers != null && !drivers.isEmpty()) ? drivers : "미배정";
                    String todayOverride = rsDisp.getString("today_override");
                    if (todayOverride != null && !todayOverride.isEmpty()) {
                        row.driverName += "  ⇒ 오늘 임시: " + todayOverride;
                    }

                    for (String st : stationOrder) {
                        row.stationTimes.put(st, "X");
                    }

                    pstmtDet.setInt(1, row.dispatchId);
                    try (ResultSet rsDet = pstmtDet.executeQuery()) {
                        while (rsDet.next()) {
                            String stName = rsDet.getString("station_name");
                            String status = rsDet.getString("stop_status");
                            String displayVal;
                            switch (status) {
                                case "SCHEDULED":
                                    displayVal = rsDet.getString("fmt_time");
                                    break;
                                case "CONDITIONAL":
                                    displayVal = rsDet.getInt("min_offset_min") + "~" + rsDet.getInt("max_offset_min") + "분";
                                    break;
                                case "PASS_THROUGH":
                                    displayVal = "경유";
                                    break;
                                default:
                                    displayVal = "X";
                                    break;
                            }
                            row.stationTimes.put(stName, displayVal);
                        }
                    }
                    list.add(row);
                }
            }
        }
        return list;
    }

    // 3. [신규] 등교(TO_CAMPUS) / 하교(FROM_CAMPUS) 전용 분리 조회
    public List<ShuttleDTO.DirectionScheduleRow> selectDirectionSchedules(
            String routeName, String targetDirection, String specificDay) throws SQLException {

        List<ShuttleDTO.DirectionScheduleRow> result = new ArrayList<>();

        String sql =
                "SELECT d.dispatch_id, d.turn_number, d.direction_type, " +
                        "       d.mon, d.tue, d.wed, d.thu, d.fri, d.sat, d.sun, " +
                        "       d.allow_student_hall, d.bus_count, d.special_note, " +
                        "       MAX(CASE WHEN s.station_name = '아산캠퍼스(출발)' THEN TIME_FORMAT(td.scheduled_time, '%H:%i') END) AS campus_dep, " +
                        "       MAX(CASE WHEN rs.direction = 'TURNAROUND' THEN s.station_name END) AS turn_station, " +
                        "       MAX(CASE WHEN rs.direction = 'TURNAROUND' THEN TIME_FORMAT(td.scheduled_time, '%H:%i') END) AS turn_time, " +
                        "       MAX(CASE WHEN s.station_name = '아산캠퍼스(도착)' THEN TIME_FORMAT(td.scheduled_time, '%H:%i') END) AS campus_arr, " +
                        "       GROUP_CONCAT(DISTINCT CASE " +
                        "            WHEN td.stop_status = 'CONDITIONAL' THEN CONCAT(s.station_name, '(', td.min_offset_min, '~', td.max_offset_min, '분)') " +
                        "            WHEN td.stop_status = 'SCHEDULED' AND rs.direction = 'TO_CAMPUS' AND s.is_campus = 0 THEN CONCAT(s.station_name, '(', TIME_FORMAT(td.scheduled_time, '%H:%i'), ')') " +
                        "       END ORDER BY rs.stop_order SEPARATOR ', ') AS via_stations, " +
                        "       IFNULL(GROUP_CONCAT(DISTINCT CONCAT(dr.name, '(', b.plate_number, ')') ORDER BY db.vehicle_seq SEPARATOR ', '), '미배정') AS assigned_info " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "JOIN timetable_detail td ON d.dispatch_id = td.dispatch_id " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "JOIN route_station rs ON rs.route_id = r.route_id AND rs.station_id = s.station_id " +
                        "LEFT JOIN dispatch_bus db ON d.dispatch_id = db.dispatch_id " +
                        "LEFT JOIN bus b ON db.bus_id = b.bus_id " +
                        "LEFT JOIN driver dr ON db.driver_id = dr.driver_id " +
                        "WHERE r.route_name = ? " +
                        "GROUP BY d.dispatch_id " +
                        "ORDER BY d.turn_number ASC, d.dispatch_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, routeName);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    boolean mon = rs.getBoolean("mon");
                    boolean tue = rs.getBoolean("tue");
                    boolean wed = rs.getBoolean("wed");
                    boolean thu = rs.getBoolean("thu");
                    boolean fri = rs.getBoolean("fri");
                    boolean sat = rs.getBoolean("sat");
                    boolean sun = rs.getBoolean("sun");

                    if (specificDay != null && !"전체요일".equals(specificDay)) {
                        boolean match = switch (specificDay) {
                            case "월" -> mon;
                            case "화" -> tue;
                            case "수" -> wed;
                            case "목" -> thu;
                            case "금" -> fri;
                            case "토" -> sat;
                            case "일" -> sun;
                            default -> true;
                        };
                        if (!match) continue;
                    }

                    String dayInfo;
                    if (sat) dayInfo = "토";
                    else if (sun) dayInfo = "일";
                    else if (mon && tue && wed && thu && !fri) dayInfo = "월~목";
                    else dayInfo = "월~금";

                    int dispId = rs.getInt("dispatch_id");
                    int turn = rs.getInt("turn_number");
                    String dirType = rs.getString("direction_type");
                    boolean hall = rs.getBoolean("allow_student_hall");
                    int busCount = rs.getInt("bus_count");
                    String note = rs.getString("special_note");
                    String campusDep = rs.getString("campus_dep");
                    String turnStation = rs.getString("turn_station");
                    String turnTime = rs.getString("turn_time");
                    String campusArr = rs.getString("campus_arr");
                    String via = rs.getString("via_stations");
                    String assigned = rs.getString("assigned_info");

                    // [하교] 캠퍼스 출발 -> 회차역/터미널 도착
                    if ("FROM_CAMPUS".equals(targetDirection)) {
                        boolean isFrom = ("FROM_CAMPUS".equals(dirType) || "ROUND_TRIP".equals(dirType)) && campusDep != null;
                        if (isFrom) {
                            ShuttleDTO.DirectionScheduleRow row = new ShuttleDTO.DirectionScheduleRow();
                            row.dispatchId = dispId;
                            row.dayInfo = dayInfo;
                            row.turnNumber = turn;
                            row.directionLabel = "하교";
                            row.departurePoint = hall ? "아산캠퍼스(공대/학생회관)" : "아산캠퍼스(공대 승강장)";
                            row.departureTime = campusDep;
                            row.viaInfo = routeName.startsWith("천안아산역") ? "탕정역 경유" : "-";
                            row.arrivalPoint = (turnStation != null) ? turnStation.replace("(출발)", "(도착)") : "시내 방면";
                            row.arrivalTime = (turnTime != null) ? turnTime : "-";
                            row.allowStudentHall = hall;
                            row.busCount = busCount;
                            row.assignedInfo = assigned;
                            row.specialNote = (note != null) ? note : "";
                            result.add(row);
                        }
                    }

                    // [등교] 외부 정거장/회차역 출발 -> 아산캠퍼스 도착
                    if ("TO_CAMPUS".equals(targetDirection)) {
                        boolean isTo = ("TO_CAMPUS".equals(dirType) || "ROUND_TRIP".equals(dirType)) && campusArr != null;
                        if (isTo) {
                            ShuttleDTO.DirectionScheduleRow row = new ShuttleDTO.DirectionScheduleRow();
                            row.dispatchId = dispId;
                            row.dayInfo = dayInfo;
                            row.turnNumber = turn;
                            row.directionLabel = "등교";
                            row.departurePoint = (turnStation != null && turnTime != null) ? turnStation : "중간 경유지 출발";
                            row.departureTime = (turnTime != null) ? turnTime : "-";
                            row.viaInfo = (via != null && !via.isEmpty()) ? via : "직통";
                            row.arrivalPoint = "아산캠퍼스(도착)";
                            row.arrivalTime = campusArr;
                            row.allowStudentHall = false; // 학생회관 승차는 하교 전용
                            row.busCount = busCount;
                            row.assignedInfo = assigned;
                            row.specialNote = (note != null) ? note : "";
                            result.add(row);
                        }
                    }
                }
            }
        }
        return result;
    }

    // 4. 동일 노선 및 겹치는 요일 내 중복 시간대 검사
    public String findConflictingSchedule(
            String routeName, boolean mon, boolean tue, boolean wed, boolean thu,
            boolean fri, boolean sat, boolean sun,
            List<String> stationNames, List<String> statuses, List<String> times) throws SQLException {

        String sql =
                "SELECT d.turn_number, s.station_name, TIME_FORMAT(td.scheduled_time, '%H:%i') AS fmt_time " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "JOIN timetable_detail td ON d.dispatch_id = td.dispatch_id " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE r.route_name = ? " +
                        "  AND s.station_name = ? " +
                        "  AND td.stop_status = 'SCHEDULED' " +
                        "  AND td.scheduled_time = ? " +
                        "  AND ((d.mon = 1 AND ? = 1) OR (d.tue = 1 AND ? = 1) OR (d.wed = 1 AND ? = 1) " +
                        "    OR (d.thu = 1 AND ? = 1) OR (d.fri = 1 AND ? = 1) OR (d.sat = 1 AND ? = 1) OR (d.sun = 1 AND ? = 1))";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            for (int i = 0; i < stationNames.size(); i++) {
                if (!"SCHEDULED".equals(statuses.get(i)) || times.get(i) == null) continue;

                pstmt.setString(1, routeName);
                pstmt.setString(2, stationNames.get(i));
                pstmt.setString(3, times.get(i));
                pstmt.setInt(4, mon ? 1 : 0);
                pstmt.setInt(5, tue ? 1 : 0);
                pstmt.setInt(6, wed ? 1 : 0);
                pstmt.setInt(7, thu ? 1 : 0);
                pstmt.setInt(8, fri ? 1 : 0);
                pstmt.setInt(9, sat ? 1 : 0);
                pstmt.setInt(10, sun ? 1 : 0);

                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt("turn_number") + "회차 (" +
                                rs.getString("station_name") + " " + rs.getString("fmt_time") + ")";
                    }
                }
            }
        }
        return null;
    }

    // 5. 신규 배차 + 정거장별 상세 시간표 트랜잭션 INSERT (direction_type 자동 판별 포함)
    public int insertNewDispatch(
            String routeName, int turnNumber,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            boolean allowStudentHall, int busCount, String specialNote,
            List<String> stationNames, List<String> statuses, List<String> times,
            List<Integer> minOffsets, List<Integer> maxOffsets) throws SQLException {

        String directionType = "ROUND_TRIP";
        if (!stationNames.isEmpty() && !statuses.isEmpty()) {
            boolean hasCampusDep = !"SKIP".equals(statuses.get(0));
            boolean hasCampusArr = !"SKIP".equals(statuses.get(statuses.size() - 1));
            if (!hasCampusDep && hasCampusArr) directionType = "TO_CAMPUS";
            else if (hasCampusDep && !hasCampusArr) directionType = "FROM_CAMPUS";
        }

        String findRouteSql = "SELECT route_id FROM route WHERE route_name = ? LIMIT 1";
        String insertDispSql = "INSERT INTO dispatch (route_id, turn_number, direction_type, mon, tue, wed, thu, fri, sat, sun, allow_student_hall, bus_count, special_note) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String findStationSql = "SELECT station_id FROM station WHERE station_name = ? LIMIT 1";
        String insertStationSql = "INSERT INTO station (station_name, is_campus) VALUES (?, ?)";
        String insertDetSql = "INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time, min_offset_min, max_offset_min) " +
                "VALUES (?, ?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            int routeId = -1;
            try (PreparedStatement ps = conn.prepareStatement(findRouteSql)) {
                ps.setString(1, routeName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) routeId = rs.getInt("route_id");
                }
            }
            if (routeId == -1) {
                throw new SQLException("DB에 해당 노선(" + routeName + ")이 등록되어 있지 않습니다.");
            }

            int newDispatchId = -1;
            try (PreparedStatement ps = conn.prepareStatement(insertDispSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, routeId);
                ps.setInt(2, turnNumber);
                ps.setString(3, directionType);
                ps.setInt(4, mon ? 1 : 0);
                ps.setInt(5, tue ? 1 : 0);
                ps.setInt(6, wed ? 1 : 0);
                ps.setInt(7, thu ? 1 : 0);
                ps.setInt(8, fri ? 1 : 0);
                ps.setInt(9, sat ? 1 : 0);
                ps.setInt(10, sun ? 1 : 0);
                ps.setInt(11, allowStudentHall ? 1 : 0);
                ps.setInt(12, busCount);
                ps.setString(13, (specialNote == null || specialNote.isBlank()) ? null : specialNote);
                ps.executeUpdate();

                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) newDispatchId = keys.getInt(1);
                }
            }

            for (int i = 0; i < stationNames.size(); i++) {
                String stName = stationNames.get(i);
                int stationId = -1;

                try (PreparedStatement ps = conn.prepareStatement(findStationSql)) {
                    ps.setString(1, stName);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) stationId = rs.getInt("station_id");
                    }
                }
                if (stationId == -1) {
                    try (PreparedStatement ps = conn.prepareStatement(insertStationSql, Statement.RETURN_GENERATED_KEYS)) {
                        ps.setString(1, stName);
                        ps.setInt(2, stName.contains("캠퍼스") || stName.contains("선문대") ? 1 : 0);
                        ps.executeUpdate();
                        try (ResultSet keys = ps.getGeneratedKeys()) {
                            if (keys.next()) stationId = keys.getInt(1);
                        }
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(insertDetSql)) {
                    ps.setInt(1, newDispatchId);
                    ps.setInt(2, stationId);
                    ps.setString(3, statuses.get(i));
                    if (times.get(i) != null) ps.setString(4, times.get(i));
                    else ps.setNull(4, Types.TIME);

                    if (minOffsets.get(i) != null) ps.setInt(5, minOffsets.get(i));
                    else ps.setNull(5, Types.INTEGER);

                    if (maxOffsets.get(i) != null) ps.setInt(6, maxOffsets.get(i));
                    else ps.setNull(6, Types.INTEGER);

                    ps.executeUpdate();
                }
            }

            conn.commit();
            return newDispatchId;
        } catch (SQLException e) {
            if (conn != null) conn.rollback();
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }
    }

    // 6. 시간표 회차에 기사 배정 (기사와 1:1 매칭된 전담 버스 자동 연동)
    public void assignDriverToDispatch(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        String deleteExistingSql = "DELETE FROM dispatch_bus WHERE dispatch_id = ? AND vehicle_seq = ?";
        String findMatchedBusSql = "SELECT bus_id FROM bus WHERE driver_id = ? LIMIT 1";
        String dupDriverSql = "SELECT vehicle_seq FROM dispatch_bus WHERE dispatch_id = ? AND driver_id = ? AND vehicle_seq <> ? LIMIT 1";
        String dispatchDaysSql = "SELECT mon, tue, wed, thu, fri, sat, sun FROM dispatch WHERE dispatch_id = ?";
        String insertSql = "INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq, active_days) VALUES (?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            // 기존 배정이 있으면 그 운행 요일(예: 2호차 "MON,TUE")은 그대로 유지하고 기사만 교체
            String keepDays = null;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT active_days FROM dispatch_bus WHERE dispatch_id = ? AND vehicle_seq = ?")) {
                ps.setInt(1, dispatchId);
                ps.setInt(2, vehicleSeq);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) keepDays = rs.getString(1);
                }
            }

            try (PreparedStatement psDel = conn.prepareStatement(deleteExistingSql)) {
                psDel.setInt(1, dispatchId);
                psDel.setInt(2, vehicleSeq);
                psDel.executeUpdate();
            }

            if (driverId != null && !driverId.isBlank()) {
                int busId = -1;
                try (PreparedStatement psBus = conn.prepareStatement(findMatchedBusSql)) {
                    psBus.setString(1, driverId);
                    try (ResultSet rs = psBus.executeQuery()) {
                        if (rs.next()) {
                            busId = rs.getInt("bus_id");
                        }
                    }
                }
                if (busId == -1) {
                    throw new SQLException("해당 기사(" + driverId + ")와 1:1 매칭된 전담 버스가 없습니다.");
                }

                try (PreparedStatement psDup = conn.prepareStatement(dupDriverSql)) {
                    psDup.setInt(1, dispatchId);
                    psDup.setString(2, driverId);
                    psDup.setInt(3, vehicleSeq);
                    try (ResultSet rs = psDup.executeQuery()) {
                        if (rs.next()) {
                            throw new SQLException("해당 기사(" + driverId + ")는 이미 이 회차의 " + rs.getInt(1) + "호차에 배정되어 있습니다.");
                        }
                    }
                }

                // 배차의 운행 요일을 그대로 active_days 로 저장 (주말 배차에 MON~FRI 가 들어가던 문제 수정)
                String activeDays = "MON,TUE,WED,THU,FRI";
                try (PreparedStatement psDays = conn.prepareStatement(dispatchDaysSql)) {
                    psDays.setInt(1, dispatchId);
                    try (ResultSet rs = psDays.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("배차(ID: " + dispatchId + ")가 존재하지 않습니다.");
                        }
                        String[] cols = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
                        List<String> days = new ArrayList<>();
                        for (String c : cols) {
                            if (rs.getBoolean(c)) days.add(c.toUpperCase());
                        }
                        if (!days.isEmpty()) activeDays = String.join(",", days);
                    }
                }
                if (keepDays != null) activeDays = keepDays;

                try (PreparedStatement psIns = conn.prepareStatement(insertSql)) {
                    psIns.setInt(1, dispatchId);
                    psIns.setInt(2, busId);
                    psIns.setString(3, driverId);
                    psIns.setInt(4, vehicleSeq);
                    psIns.setString(5, activeDays);
                    psIns.executeUpdate();
                }
            }

            conn.commit();
        } catch (SQLException e) {
            if (conn != null) conn.rollback();
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }
    }

    // 7. 시간표 테이블 수정사항 저장
    public void updateDispatchMeta(int dispatchId, boolean fri, boolean allowStudentHall, int busCount, String specialNote) throws SQLException {
        String sql = "UPDATE dispatch SET fri = ?, allow_student_hall = ?, bus_count = ?, special_note = ? WHERE dispatch_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, fri ? 1 : 0);
            pstmt.setInt(2, allowStudentHall ? 1 : 0);
            pstmt.setInt(3, busCount);
            pstmt.setString(4, (specialNote == null || specialNote.trim().isEmpty()) ? null : specialNote.trim());
            pstmt.setInt(5, dispatchId);
            pstmt.executeUpdate();
        }
    }

    /**
     * 회차의 금요일 운행이 바뀌었을 때 담당 기사의 운행 요일도 맞춤.
     * 월~목 전체를 맡던 기사는 월~금으로, 금요일을 빼면 모든 호차에서 FRI 제거.
     * (2호차 "MON,TUE"처럼 일부 요일만 맡는 배정은 금요일 추가 시 그대로 둠)
     */
    public void updateFridayActiveDays(int dispatchId, boolean fri) throws SQLException {
        String sql = fri
                ? "UPDATE dispatch_bus SET active_days = 'MON,TUE,WED,THU,FRI' WHERE dispatch_id = ? AND active_days = 'MON,TUE,WED,THU'"
                : "UPDATE dispatch_bus SET active_days = TRIM(BOTH ',' FROM REPLACE(CONCAT(',', active_days, ','), ',FRI,', ',')) "
                + "WHERE dispatch_id = ? AND FIND_IN_SET('FRI', active_days) > 0";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dispatchId);
            ps.executeUpdate();
        }
    }

    // 셀 수정으로 캠퍼스 출발/도착 운행 여부가 바뀌면 direction_type 도 함께 맞춤
    public void updateDirectionType(int dispatchId, String directionType) throws SQLException {
        String sql = "UPDATE dispatch SET direction_type = ? WHERE dispatch_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, directionType);
            pstmt.setInt(2, dispatchId);
            pstmt.executeUpdate();
        }
    }

    public void updateTimetableCell(int dispatchId, String stationName, String status,
                                    String scheduledTime, Integer minOffset, Integer maxOffset) throws SQLException {
        String sql = "UPDATE timetable_detail td " +
                "JOIN station s ON td.station_id = s.station_id " +
                "SET td.stop_status = ?, td.scheduled_time = ?, td.min_offset_min = ?, td.max_offset_min = ? " +
                "WHERE td.dispatch_id = ? AND s.station_name = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, status);
            if (scheduledTime != null) pstmt.setString(2, scheduledTime);
            else pstmt.setNull(2, Types.TIME);

            if (minOffset != null) pstmt.setInt(3, minOffset);
            else pstmt.setNull(3, Types.INTEGER);

            if (maxOffset != null) pstmt.setInt(4, maxOffset);
            else pstmt.setNull(4, Types.INTEGER);

            pstmt.setInt(5, dispatchId);
            pstmt.setString(6, stationName);
            pstmt.executeUpdate();
        }
    }

    // 8. 배차 삭제 + ID 및 turn_number(회차 순번) 1부터 연속 재정렬
    public void deleteDispatch(int dispatchId) throws SQLException {
        String delLogSql = "DELETE FROM operation_log WHERE dispatch_id = ?";
        String delOverrideSql = "DELETE FROM dispatch_bus_override WHERE dispatch_id = ?";
        String delBusSql = "DELETE FROM dispatch_bus WHERE dispatch_id = ?";
        String delDetSql = "DELETE FROM timetable_detail WHERE dispatch_id = ?";
        String delDispSql = "DELETE FROM dispatch WHERE dispatch_id = ?";

        String selectAllDispSql = "SELECT dispatch_id, route_id FROM dispatch ORDER BY dispatch_id ASC";
        String updateDispIdSql = "UPDATE dispatch SET dispatch_id = ? WHERE dispatch_id = ?";
        String updateDetIdSql = "UPDATE timetable_detail SET dispatch_id = ? WHERE dispatch_id = ?";
        String updateBusIdSql = "UPDATE dispatch_bus SET dispatch_id = ? WHERE dispatch_id = ?";
        String updateOverrideIdSql = "UPDATE dispatch_bus_override SET dispatch_id = ? WHERE dispatch_id = ?";
        String updateLogIdSql = "UPDATE operation_log SET dispatch_id = ? WHERE dispatch_id = ?";

        // 기존 순번 순서를 유지한 채 1부터 다시 매김 (dispatch_id 순으로 하면 중간 회차로 추가한 배차가 맨 뒤로 밀림)
        String selectByRouteSql = "SELECT dispatch_id FROM dispatch WHERE route_id = ? ORDER BY turn_number ASC, dispatch_id ASC";
        String updateTurnSql = "UPDATE dispatch SET turn_number = ? WHERE dispatch_id = ?";
        String findRouteSql = "SELECT route_id FROM dispatch WHERE dispatch_id = ?";

        Connection conn = null;
        int nextAi = 1;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            int deletedRouteId = -1;
            try (PreparedStatement ps = conn.prepareStatement(findRouteSql)) {
                ps.setInt(1, dispatchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) deletedRouteId = rs.getInt(1);
                }
            }
            if (deletedRouteId == -1) {
                throw new SQLException("삭제할 배차(ID: " + dispatchId + ")가 존재하지 않습니다. 화면을 새로고침해 주세요.");
            }

            try (PreparedStatement ps1 = conn.prepareStatement(delLogSql);
                 PreparedStatement ps1b = conn.prepareStatement(delOverrideSql);
                 PreparedStatement ps2 = conn.prepareStatement(delBusSql);
                 PreparedStatement ps3 = conn.prepareStatement(delDetSql);
                 PreparedStatement ps4 = conn.prepareStatement(delDispSql)) {
                ps1.setInt(1, dispatchId); ps1.executeUpdate();
                ps1b.setInt(1, dispatchId); ps1b.executeUpdate();
                ps2.setInt(1, dispatchId); ps2.executeUpdate();
                ps3.setInt(1, dispatchId); ps3.executeUpdate();
                ps4.setInt(1, dispatchId); ps4.executeUpdate();
            }

            List<Integer> oldIds = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(selectAllDispSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    oldIds.add(rs.getInt("dispatch_id"));
                }
            }

            try (Statement st = conn.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS = 0");
            }

            try (PreparedStatement psDisp = conn.prepareStatement(updateDispIdSql);
                 PreparedStatement psDet = conn.prepareStatement(updateDetIdSql);
                 PreparedStatement psBus = conn.prepareStatement(updateBusIdSql);
                 PreparedStatement psOverride = conn.prepareStatement(updateOverrideIdSql);
                 PreparedStatement psLog = conn.prepareStatement(updateLogIdSql)) {

                for (int i = 0; i < oldIds.size(); i++) {
                    int oldId = oldIds.get(i);
                    int newId = i + 1;
                    if (oldId != newId) {
                        psDisp.setInt(1, newId); psDisp.setInt(2, oldId); psDisp.executeUpdate();
                        psDet.setInt(1, newId);  psDet.setInt(2, oldId);  psDet.executeUpdate();
                        psBus.setInt(1, newId);  psBus.setInt(2, oldId);  psBus.executeUpdate();
                        psOverride.setInt(1, newId); psOverride.setInt(2, oldId); psOverride.executeUpdate();
                        psLog.setInt(1, newId);  psLog.setInt(2, oldId);  psLog.executeUpdate();
                    }
                }
            }

            // 삭제된 배차가 속한 노선만 순번 재정렬 (다른 노선 순번은 건드리지 않음)
            List<Integer> orderedIds = new ArrayList<>();
            try (PreparedStatement psSelRoute = conn.prepareStatement(selectByRouteSql)) {
                psSelRoute.setInt(1, deletedRouteId);
                try (ResultSet rs = psSelRoute.executeQuery()) {
                    while (rs.next()) orderedIds.add(rs.getInt("dispatch_id"));
                }
            }
            try (PreparedStatement psUpdTurn = conn.prepareStatement(updateTurnSql)) {
                int turn = 1;
                for (int dId : orderedIds) {
                    psUpdTurn.setInt(1, turn++);
                    psUpdTurn.setInt(2, dId);
                    psUpdTurn.executeUpdate();
                }
            }

            try (Statement st = conn.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS = 1");
            }

            conn.commit();
            nextAi = oldIds.size() + 1;
        } catch (SQLException e) {
            if (conn != null) {
                try (Statement st = conn.createStatement()) {
                    st.execute("SET FOREIGN_KEY_CHECKS = 1");
                } catch (SQLException ignored) {}
                conn.rollback();
            }
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }

        // ALTER TABLE 은 MySQL 에서 암묵적 COMMIT 을 일으키므로 트랜잭션 커밋 이후에 별도로 실행
        try (Connection c2 = DBConnectionManager.getConnection();
             Statement st = c2.createStatement()) {
            st.execute("ALTER TABLE dispatch AUTO_INCREMENT = " + nextAi);
        }
    }

    // 9. [1:1 통합] 버스기사 + 전담 버스 목록 전체 조회
    public List<ShuttleDTO.DriverBusInfo> selectAllDriverBusPairs() throws SQLException {
        List<ShuttleDTO.DriverBusInfo> list = new ArrayList<>();
        String sql = "SELECT d.driver_id, d.password, d.name, d.phone, " +
                "       b.bus_id, b.plate_number, b.capacity " +
                "FROM driver d " +
                "LEFT JOIN bus b ON d.driver_id = b.driver_id " +
                "ORDER BY d.driver_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.DriverBusInfo(
                        rs.getString("driver_id"),
                        rs.getString("password"),
                        rs.getString("name"),
                        rs.getString("phone"),
                        rs.getInt("bus_id"),
                        rs.getString("plate_number"),
                        rs.getInt("capacity")
                ));
            }
        }
        return list;
    }

    /**
     * 기사 정보와 전담 버스 수정 (트랜잭션). newPassword 가 null 이면 비밀번호는 그대로.
     * 전담 버스가 없던 기사면 새로 만든다.
     */
    public void updateDriverWithBus(String driverId, String name, String phone, String newPassword,
                                    String plateNumber, int capacity) throws SQLException {
        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);
            String driverSql = newPassword == null
                    ? "UPDATE driver SET name = ?, phone = ? WHERE driver_id = ?"
                    : "UPDATE driver SET name = ?, phone = ?, password = ? WHERE driver_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(driverSql)) {
                ps.setString(1, name);
                ps.setString(2, phone);
                if (newPassword == null) {
                    ps.setString(3, driverId);
                } else {
                    ps.setString(3, newPassword);
                    ps.setString(4, driverId);
                }
                if (ps.executeUpdate() == 0) throw new SQLException("기사(" + driverId + ")를 찾을 수 없습니다.");
            }
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE bus SET plate_number = ?, capacity = ? WHERE driver_id = ?")) {
                ps.setString(1, plateNumber);
                ps.setInt(2, capacity);
                ps.setString(3, driverId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO bus (plate_number, capacity, driver_id) VALUES (?, ?, ?)")) {
                    ps.setString(1, plateNumber);
                    ps.setInt(2, capacity);
                    ps.setString(3, driverId);
                    ps.executeUpdate();
                }
            }
            conn.commit();
        } catch (SQLException e) {
            if (conn != null) conn.rollback();
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }
    }

    // 10. [1:1 통합] 버스기사 + 전담 버스 동시 등록 (트랜잭션)
    public void insertDriverWithBus(ShuttleDTO.DriverInfo driver, String plateNumber, int capacity) throws SQLException {
        String insertDriverSql = "INSERT INTO driver (driver_id, password, name, phone) VALUES (?, ?, ?, ?)";
        String insertBusSql = "INSERT INTO bus (plate_number, capacity, driver_id) VALUES (?, ?, ?)";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            try (PreparedStatement psDriver = conn.prepareStatement(insertDriverSql)) {
                psDriver.setString(1, driver.driverId);
                psDriver.setString(2, driver.password);
                psDriver.setString(3, driver.name);
                psDriver.setString(4, driver.phone);
                psDriver.executeUpdate();
            }

            try (PreparedStatement psBus = conn.prepareStatement(insertBusSql)) {
                psBus.setString(1, plateNumber);
                psBus.setInt(2, capacity);
                psBus.setString(3, driver.driverId);
                psBus.executeUpdate();
            }

            conn.commit();
        } catch (SQLException e) {
            if (conn != null) conn.rollback();
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }
    }

    // 11. [1:1 통합] 버스기사 + 전담 버스 동시 삭제 (트랜잭션)
    public void deleteDriverWithBus(String driverId) throws SQLException {
        // 운행 기록(operation_log)은 남기고 기사·차량 연결만 끊음 (FK ON DELETE SET NULL 이 처리)
        // 이 기사의 날짜별 임시 배정은 함께 삭제
        String delLogSql = "DELETE FROM dispatch_bus_override WHERE driver_id = ?";
        String delDispatchBusSql = "DELETE db FROM dispatch_bus db " +
                "LEFT JOIN bus b ON db.bus_id = b.bus_id " +
                "WHERE db.driver_id = ? OR b.driver_id = ?";
        String delBusSql = "DELETE FROM bus WHERE driver_id = ?";
        String delDriverSql = "DELETE FROM driver WHERE driver_id = ?";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            try (PreparedStatement psLog = conn.prepareStatement(delLogSql);
                 PreparedStatement psDb = conn.prepareStatement(delDispatchBusSql);
                 PreparedStatement psBus = conn.prepareStatement(delBusSql);
                 PreparedStatement psDrv = conn.prepareStatement(delDriverSql)) {

                psLog.setString(1, driverId);
                psLog.executeUpdate();

                psDb.setString(1, driverId);
                psDb.setString(2, driverId);
                psDb.executeUpdate();

                psBus.setString(1, driverId);
                psBus.executeUpdate();

                psDrv.setString(1, driverId);
                psDrv.executeUpdate();
            }

            conn.commit();
        } catch (SQLException e) {
            if (conn != null) conn.rollback();
            throw e;
        } finally {
            if (conn != null) {
                conn.setAutoCommit(true);
                conn.close();
            }
        }
    }

    // 앱 기사 로그인: 해당 기사 ID 가 존재하는지 (대소문자까지 정확히 비교)
    public boolean existsDriverId(String driverId) throws SQLException {
        String sql = "SELECT driver_id FROM driver WHERE driver_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, driverId);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    if (driverId.equals(rs.getString(1))) return true;
                }
            }
        }
        return false;
    }

    // 앱 기사 로그인: ID·비밀번호가 맞으면 기사 + 전담 버스 정보, 틀리면 null
    // (전담 버스가 없으면 busId = 0, plateNumber = null)
    public ShuttleDTO.DriverBusInfo authenticateDriver(String driverId, String password) throws SQLException {
        String sql = "SELECT d.driver_id, d.password, d.name, d.phone, " +
                "       b.bus_id, b.plate_number, b.capacity " +
                "FROM driver d " +
                "LEFT JOIN bus b ON d.driver_id = b.driver_id " +
                "WHERE d.driver_id = ? AND d.password = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, driverId);
            pstmt.setString(2, password);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (!rs.next()) return null;
                // MySQL 기본 비교는 대소문자를 무시하므로 ID/비밀번호는 Java 에서 한 번 더 정확히 비교
                if (!driverId.equals(rs.getString("driver_id")) || !password.equals(rs.getString("password"))) {
                    return null;
                }
                return new ShuttleDTO.DriverBusInfo(
                        rs.getString("driver_id"), null, rs.getString("name"), rs.getString("phone"),
                        rs.getInt("bus_id"), rs.getString("plate_number"), rs.getInt("capacity"));
            }
        }
    }

    public List<ShuttleDTO.DriverInfo> selectAllDrivers() throws SQLException {
        List<ShuttleDTO.DriverInfo> list = new ArrayList<>();
        String sql = "SELECT driver_id, password, name, phone FROM driver ORDER BY driver_id ASC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.DriverInfo(
                        rs.getString("driver_id"), rs.getString("password"),
                        rs.getString("name"), rs.getString("phone")
                ));
            }
        }
        return list;
    }

    // 12. 게시글 및 공지사항 관리
    public List<ShuttleDTO.PostInfo> selectAllPosts() throws SQLException {
        List<ShuttleDTO.PostInfo> list = new ArrayList<>();
        String sql = "SELECT post_id, category, title, content, author_name, " +
                "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS fmt_date " +
                "FROM board_post ORDER BY post_id DESC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.PostInfo(
                        rs.getInt("post_id"), rs.getString("category"), rs.getString("title"),
                        rs.getString("content"), rs.getString("author_name"), rs.getString("fmt_date")
                ));
            }
        }
        return list;
    }

    public void deletePost(int postId) throws SQLException {
        String sql = "DELETE FROM board_post WHERE post_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, postId);
            pstmt.executeUpdate();
        }
    }

    /** 공지 등록. 새 공지 번호를 돌려줌 (즉시 공지는 앱에 바로 알림을 보내야 하므로) */
    public int insertNotice(String title, String content, boolean isScheduled, String scheduledTime) throws SQLException {
        return insertNotice(title, content, isScheduled, scheduledTime, false);
    }

    /** pinned = 관리자가 중요 공지로 상단 고정 */
    public int insertNotice(String title, String content, boolean isScheduled, String scheduledTime, boolean pinned) throws SQLException {
        BoardDAO.ensurePinColumn();
        String sql = "INSERT INTO notice (title, content, is_scheduled, scheduled_time, is_sent, is_pinned) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            pstmt.setString(1, title);
            pstmt.setString(2, content);
            pstmt.setInt(3, isScheduled ? 1 : 0);
            if (isScheduled && scheduledTime != null && !scheduledTime.isEmpty()) {
                pstmt.setString(4, scheduledTime + ":00");
                pstmt.setInt(5, 0);
            } else {
                pstmt.setNull(4, Types.TIME);
                pstmt.setInt(5, 1);
            }
            pstmt.setInt(6, pinned ? 1 : 0);
            pstmt.executeUpdate();
            try (ResultSet keys = pstmt.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }
}