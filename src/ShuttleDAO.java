import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ShuttleDAO {

    // ResultSet에서 ScheduleRow 공통 매핑 헬퍼
    private ShuttleDTO.ScheduleRow mapDispatchRow(ResultSet rs, PreparedStatement detailStmt) throws SQLException {
        ShuttleDTO.ScheduleRow row = new ShuttleDTO.ScheduleRow();
        row.dispatchId = rs.getInt("dispatch_id");
        row.turnNumber = rs.getInt("turn_number");
        row.allowStudentHall = rs.getBoolean("allow_student_hall");
        row.busCount = rs.getInt("bus_count");
        row.specialNote = rs.getString("special_note");
        row.primaryDriverId = rs.getString("primary_driver_id");
        row.driverName = rs.getString("drivers") != null ? rs.getString("drivers") : "미배정";

        row.mon = rs.getBoolean("mon");
        row.tue = rs.getBoolean("tue");
        row.wed = rs.getBoolean("wed");
        row.thu = rs.getBoolean("thu");
        row.fri = rs.getBoolean("fri");
        row.sat = rs.getBoolean("sat");
        row.sun = rs.getBoolean("sun");

        if (row.sat) row.dayInfo = "토";
        else if (row.sun) row.dayInfo = "일";
        else row.dayInfo = row.fri ? "월~금" : "월~목";

        detailStmt.setInt(1, row.dispatchId);
        try (ResultSet drs = detailStmt.executeQuery()) {
            while (drs.next()) {
                String stName = drs.getString("station_name");
                String status = drs.getString("stop_status");
                switch (status) {
                    case "SCHEDULED":
                        Time t = drs.getTime("scheduled_time");
                        row.stationTimes.put(stName, t != null ? t.toString().substring(0, 5) : "");
                        break;
                    case "CONDITIONAL":
                        row.stationTimes.put(stName, drs.getInt("min_offset_min") + "~" + drs.getInt("max_offset_min") + "분");
                        break;
                    case "PASS_THROUGH":
                        row.stationTimes.put(stName, "경유");
                        break;
                    case "SKIP":
                    default:
                        row.stationTimes.put(stName, "X");
                        break;
                }
            }
        }
        return row;
    }

    // [시간표 조회] 노선명으로 해당 노선의 전체 회차 및 정거장별 상세 시각 조회
    public List<ShuttleDTO.ScheduleRow> selectSchedulesByRouteName(String routeName) throws SQLException {
        List<ShuttleDTO.ScheduleRow> resultList = new ArrayList<>();

        boolean isWeekendAll = routeName.endsWith("_주말");
        String queryPattern = isWeekendAll
                ? routeName.replace("_주말", "_%")
                : routeName + "%";

        String dispatchSql =
                "SELECT d.dispatch_id, d.turn_number, d.mon, d.tue, d.wed, d.thu, d.fri, d.sat, d.sun, " +
                        "       d.allow_student_hall, d.bus_count, d.special_note, " +
                        "       MAX(CASE WHEN db.vehicle_seq = 1 THEN db.driver_id END) AS primary_driver_id, " +
                        "       GROUP_CONCAT(CONCAT(dr.name, IF(b.plate_number IS NOT NULL, CONCAT('(', b.plate_number, ')'), '')) " +
                        "                    ORDER BY db.vehicle_seq SEPARATOR ', ') AS drivers " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "LEFT JOIN dispatch_bus db ON d.dispatch_id = db.dispatch_id " +
                        "LEFT JOIN driver dr ON db.driver_id = dr.driver_id " +
                        "LEFT JOIN bus b ON db.bus_id = b.bus_id " +
                        "WHERE r.route_name LIKE ? " +
                        (isWeekendAll ? "AND r.route_name NOT LIKE '%평일%' " : "") +
                        "GROUP BY d.dispatch_id " +
                        "ORDER BY d.turn_number ASC, d.dispatch_id ASC";

        String detailSql =
                "SELECT s.station_name, td.stop_status, td.scheduled_time, td.min_offset_min, td.max_offset_min " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = ? " +
                        "ORDER BY td.detail_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(dispatchSql);
             PreparedStatement detailStmt = conn.prepareStatement(detailSql)) {

            pstmt.setString(1, queryPattern);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    resultList.add(mapDispatchRow(rs, detailStmt));
                }
            }
        }
        return resultList;
    }

    // [단건 시간표 조회] 수정 팝업에 띄울 특정 회차(dispatch_id)의 전체 정거장 및 메타 정보 조회
    public ShuttleDTO.ScheduleRow selectScheduleById(int dispatchId) throws SQLException {
        String dispatchSql =
                "SELECT d.dispatch_id, d.turn_number, d.mon, d.tue, d.wed, d.thu, d.fri, d.sat, d.sun, " +
                        "       d.allow_student_hall, d.bus_count, d.special_note, " +
                        "       MAX(CASE WHEN db.vehicle_seq = 1 THEN db.driver_id END) AS primary_driver_id, " +
                        "       GROUP_CONCAT(CONCAT(dr.name, IF(b.plate_number IS NOT NULL, CONCAT('(', b.plate_number, ')'), '')) " +
                        "                    ORDER BY db.vehicle_seq SEPARATOR ', ') AS drivers " +
                        "FROM dispatch d " +
                        "LEFT JOIN dispatch_bus db ON d.dispatch_id = db.dispatch_id " +
                        "LEFT JOIN driver dr ON db.driver_id = dr.driver_id " +
                        "LEFT JOIN bus b ON db.bus_id = b.bus_id " +
                        "WHERE d.dispatch_id = ? " +
                        "GROUP BY d.dispatch_id";

        String detailSql =
                "SELECT s.station_name, td.stop_status, td.scheduled_time, td.min_offset_min, td.max_offset_min " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = ? " +
                        "ORDER BY td.detail_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(dispatchSql);
             PreparedStatement detailStmt = conn.prepareStatement(detailSql)) {

            pstmt.setInt(1, dispatchId);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return mapDispatchRow(rs, detailStmt);
                }
            }
        }
        throw new SQLException("선택한 시간표 데이터를 찾을 수 없습니다 (ID: " + dispatchId + ")");
    }

    // [선택 삭제 + ID 및 순번 자동 재정렬]
    public void deleteDispatch(int dispatchId) throws SQLException {
        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            Integer targetRouteId = null;
            try (PreparedStatement psRoute = conn.prepareStatement("SELECT route_id FROM dispatch WHERE dispatch_id = ?")) {
                psRoute.setInt(1, dispatchId);
                try (ResultSet rs = psRoute.executeQuery()) {
                    if (rs.next()) {
                        targetRouteId = rs.getInt("route_id");
                    }
                }
            }

            try (PreparedStatement ps1 = conn.prepareStatement("DELETE FROM timetable_detail WHERE dispatch_id = ?");
                 PreparedStatement ps2 = conn.prepareStatement("DELETE FROM dispatch_bus WHERE dispatch_id = ?");
                 PreparedStatement ps3 = conn.prepareStatement("DELETE FROM dispatch WHERE dispatch_id = ?")) {
                ps1.setInt(1, dispatchId);
                ps1.executeUpdate();

                ps2.setInt(1, dispatchId);
                ps2.executeUpdate();

                ps3.setInt(1, dispatchId);
                ps3.executeUpdate();
            }

            if (targetRouteId != null) {
                List<Integer> routeDispatchIds = new ArrayList<>();
                try (PreparedStatement psSelTurn = conn.prepareStatement(
                        "SELECT dispatch_id FROM dispatch WHERE route_id = ? ORDER BY turn_number ASC, dispatch_id ASC")) {
                    psSelTurn.setInt(1, targetRouteId);
                    try (ResultSet rs = psSelTurn.executeQuery()) {
                        while (rs.next()) {
                            routeDispatchIds.add(rs.getInt("dispatch_id"));
                        }
                    }
                }

                try (PreparedStatement psUpdTurn = conn.prepareStatement(
                        "UPDATE dispatch SET turn_number = ? WHERE dispatch_id = ?")) {
                    for (int i = 0; i < routeDispatchIds.size(); i++) {
                        psUpdTurn.setInt(1, i + 1);
                        psUpdTurn.setInt(2, routeDispatchIds.get(i));
                        psUpdTurn.addBatch();
                    }
                    psUpdTurn.executeBatch();
                }
            }

            List<Integer> allDispatchIds = new ArrayList<>();
            try (PreparedStatement psAll = conn.prepareStatement("SELECT dispatch_id FROM dispatch ORDER BY dispatch_id ASC");
                 ResultSet rs = psAll.executeQuery()) {
                while (rs.next()) {
                    allDispatchIds.add(rs.getInt("dispatch_id"));
                }
            }

            try (Statement fkStmt = conn.createStatement();
                 PreparedStatement psUpdDetail = conn.prepareStatement("UPDATE timetable_detail SET dispatch_id = ? WHERE dispatch_id = ?");
                 PreparedStatement psUpdBus = conn.prepareStatement("UPDATE dispatch_bus SET dispatch_id = ? WHERE dispatch_id = ?");
                 PreparedStatement psUpdDisp = conn.prepareStatement("UPDATE dispatch SET dispatch_id = ? WHERE dispatch_id = ?")) {

                fkStmt.execute("SET FOREIGN_KEY_CHECKS = 0");
                for (int i = 0; i < allDispatchIds.size(); i++) {
                    int oldId = allDispatchIds.get(i);
                    int newId = i + 1;
                    if (oldId != newId) {
                        psUpdDetail.setInt(1, newId);
                        psUpdDetail.setInt(2, oldId);
                        psUpdDetail.executeUpdate();

                        psUpdBus.setInt(1, newId);
                        psUpdBus.setInt(2, oldId);
                        psUpdBus.executeUpdate();

                        psUpdDisp.setInt(1, newId);
                        psUpdDisp.setInt(2, oldId);
                        psUpdDisp.executeUpdate();
                    }
                }
                fkStmt.execute("SET FOREIGN_KEY_CHECKS = 1");
            }

            conn.commit();

            try (Statement aiStmt = conn.createStatement()) {
                aiStmt.execute("ALTER TABLE dispatch AUTO_INCREMENT = 1");
            }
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

    // [노선별 정거장 목록 조회]
    public List<String> selectStationsByRouteName(String routeName) throws SQLException {
        List<String> stations = new ArrayList<>();
        boolean isWeekendAll = routeName.endsWith("_주말");
        String queryPattern = isWeekendAll ? routeName.replace("_주말", "_%") : routeName + "%";

        String sql =
                "SELECT s.station_name " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = (" +
                        "    SELECT d.dispatch_id FROM dispatch d " +
                        "    JOIN route r ON d.route_id = r.route_id " +
                        "    WHERE r.route_name LIKE ? " +
                        (isWeekendAll ? "AND r.route_name NOT LIKE '%평일%' " : "") +
                        "    ORDER BY d.turn_number ASC LIMIT 1" +
                        ") " +
                        "ORDER BY td.detail_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, queryPattern);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    stations.add(rs.getString("station_name"));
                }
            }
        }
        return stations;
    }

    // [중복 시간대 검사] 신규 등록용 (excludeDispatchId = -1)
    public String findConflictingSchedule(
            String routeName,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            List<String> stationNames, List<String> statuses, List<String> times) throws SQLException {
        return findConflictingScheduleExcludingId(-1, routeName, mon, tue, wed, thu, fri, sat, sun, stationNames, statuses, times);
    }

    // [중복 시간대 검사] 수정 시 자기 자신(excludeDispatchId)을 제외하고 동일 노선 & 겹치는 요일의 중복 시간대 확인
    public String findConflictingScheduleExcludingId(
            int excludeDispatchId, String routeName,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            List<String> stationNames, List<String> statuses, List<String> times) throws SQLException {

        String sql =
                "SELECT d.turn_number, s.station_name, TIME_FORMAT(td.scheduled_time, '%H:%i') AS hhmm " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "JOIN timetable_detail td ON d.dispatch_id = td.dispatch_id " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE d.dispatch_id <> ? " +
                        "  AND r.route_name LIKE ? " +
                        "  AND td.stop_status = 'SCHEDULED' " +
                        "  AND s.station_name = ? " +
                        "  AND td.scheduled_time = ? " +
                        "  AND ((d.mon AND ?) OR (d.tue AND ?) OR (d.wed AND ?) OR (d.thu AND ?) " +
                        "       OR (d.fri AND ?) OR (d.sat AND ?) OR (d.sun AND ?)) " +
                        "LIMIT 1";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            for (int i = 0; i < stationNames.size(); i++) {
                if (!"SCHEDULED".equals(statuses.get(i)) || times.get(i) == null) continue;

                pstmt.setInt(1, excludeDispatchId);
                pstmt.setString(2, routeName + "%");
                pstmt.setString(3, stationNames.get(i));
                pstmt.setString(4, times.get(i));
                pstmt.setBoolean(5, mon);
                pstmt.setBoolean(6, tue);
                pstmt.setBoolean(7, wed);
                pstmt.setBoolean(8, thu);
                pstmt.setBoolean(9, fri);
                pstmt.setBoolean(10, sat);
                pstmt.setBoolean(11, sun);

                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt("turn_number") + "회차 (" +
                                rs.getString("station_name") + " " + rs.getString("hhmm") + ")";
                    }
                }
            }
        }
        return null;
    }

    // [신규 배차 등록] dispatch + timetable_detail 일괄 INSERT 후 생성된 dispatch_id 반환
    public int insertNewDispatch(
            String routeName, int turnNumber,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            boolean allowStudentHall, int busCount, String specialNote,
            List<String> stationNames, List<String> statuses, List<String> times,
            List<Integer> minOffsets, List<Integer> maxOffsets) throws SQLException {

        String findRouteSql = "SELECT route_id FROM route WHERE route_name LIKE ? LIMIT 1";
        String insertDispatchSql =
                "INSERT INTO dispatch (route_id, turn_number, mon, tue, wed, thu, fri, sat, sun, " +
                        "                      allow_student_hall, bus_count, special_note) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String findStationSql = "SELECT station_id FROM station WHERE station_name = ? LIMIT 1";
        String insertDetailSql =
                "INSERT INTO timetable_detail (dispatch_id, station_id, stop_status, scheduled_time, min_offset_min, max_offset_min) " +
                        "VALUES (?, ?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            int routeId;
            try (PreparedStatement psRoute = conn.prepareStatement(findRouteSql)) {
                psRoute.setString(1, routeName + "%");
                try (ResultSet rs = psRoute.executeQuery()) {
                    if (!rs.next()) throw new SQLException("DB에서 노선을 찾을 수 없습니다: " + routeName);
                    routeId = rs.getInt("route_id");
                }
            }

            int newDispatchId;
            try (PreparedStatement psDisp = conn.prepareStatement(insertDispatchSql, Statement.RETURN_GENERATED_KEYS)) {
                psDisp.setInt(1, routeId);
                psDisp.setInt(2, turnNumber);
                psDisp.setBoolean(3, mon);
                psDisp.setBoolean(4, tue);
                psDisp.setBoolean(5, wed);
                psDisp.setBoolean(6, thu);
                psDisp.setBoolean(7, fri);
                psDisp.setBoolean(8, sat);
                psDisp.setBoolean(9, sun);
                psDisp.setBoolean(10, allowStudentHall);
                psDisp.setInt(11, busCount);
                psDisp.setString(12, specialNote);
                psDisp.executeUpdate();

                try (ResultSet keys = psDisp.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("배차 ID 생성 실패");
                    newDispatchId = keys.getInt(1);
                }
            }

            try (PreparedStatement psSt = conn.prepareStatement(findStationSql);
                 PreparedStatement psDet = conn.prepareStatement(insertDetailSql)) {

                for (int i = 0; i < stationNames.size(); i++) {
                    psSt.setString(1, stationNames.get(i));
                    int stationId;
                    try (ResultSet rsSt = psSt.executeQuery()) {
                        if (!rsSt.next()) throw new SQLException("정거장을 찾을 수 없습니다: " + stationNames.get(i));
                        stationId = rsSt.getInt("station_id");
                    }

                    psDet.setInt(1, newDispatchId);
                    psDet.setInt(2, stationId);
                    psDet.setString(3, statuses.get(i));
                    psDet.setString(4, times.get(i));
                    if (minOffsets.get(i) != null) psDet.setInt(5, minOffsets.get(i));
                    else psDet.setNull(5, Types.INTEGER);
                    if (maxOffsets.get(i) != null) psDet.setInt(6, maxOffsets.get(i));
                    else psDet.setNull(6, Types.INTEGER);
                    psDet.addBatch();
                }
                psDet.executeBatch();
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

    // [기존 배차 수정 저장] 팝업창에서 수정된 dispatch + timetable_detail 일괄 UPDATE
    public void updateFullDispatch(
            int dispatchId, String routeName, int turnNumber,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            boolean allowStudentHall, int busCount, String specialNote,
            List<String> stationNames, List<String> statuses, List<String> times,
            List<Integer> minOffsets, List<Integer> maxOffsets) throws SQLException {

        String findRouteSql = "SELECT route_id FROM route WHERE route_name LIKE ? LIMIT 1";
        String updateDispatchSql =
                "UPDATE dispatch SET route_id = ?, turn_number = ?, mon = ?, tue = ?, wed = ?, thu = ?, fri = ?, sat = ?, sun = ?, " +
                        "                    allow_student_hall = ?, bus_count = ?, special_note = ? " +
                        "WHERE dispatch_id = ?";
        String updateDetailSql =
                "UPDATE timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "SET td.stop_status = ?, td.scheduled_time = ?, td.min_offset_min = ?, td.max_offset_min = ? " +
                        "WHERE td.dispatch_id = ? AND s.station_name = ?";

        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

            int routeId;
            try (PreparedStatement psRoute = conn.prepareStatement(findRouteSql)) {
                psRoute.setString(1, routeName + "%");
                try (ResultSet rs = psRoute.executeQuery()) {
                    if (!rs.next()) throw new SQLException("DB에서 노선을 찾을 수 없습니다: " + routeName);
                    routeId = rs.getInt("route_id");
                }
            }

            try (PreparedStatement psDisp = conn.prepareStatement(updateDispatchSql)) {
                psDisp.setInt(1, routeId);
                psDisp.setInt(2, turnNumber);
                psDisp.setBoolean(3, mon);
                psDisp.setBoolean(4, tue);
                psDisp.setBoolean(5, wed);
                psDisp.setBoolean(6, thu);
                psDisp.setBoolean(7, fri);
                psDisp.setBoolean(8, sat);
                psDisp.setBoolean(9, sun);
                psDisp.setBoolean(10, allowStudentHall);
                psDisp.setInt(11, busCount);
                psDisp.setString(12, specialNote);
                psDisp.setInt(13, dispatchId);
                psDisp.executeUpdate();
            }

            try (PreparedStatement psDet = conn.prepareStatement(updateDetailSql)) {
                for (int i = 0; i < stationNames.size(); i++) {
                    psDet.setString(1, statuses.get(i));
                    psDet.setString(2, times.get(i));
                    if (minOffsets.get(i) != null) psDet.setInt(3, minOffsets.get(i));
                    else psDet.setNull(3, Types.INTEGER);
                    if (maxOffsets.get(i) != null) psDet.setInt(4, maxOffsets.get(i));
                    else psDet.setNull(4, Types.INTEGER);
                    psDet.setInt(5, dispatchId);
                    psDet.setString(6, stationNames.get(i));
                    psDet.addBatch();
                }
                psDet.executeBatch();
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

    // [버스기사 배정 - 1:1 연결된 전담 버스 자동 조회 및 매핑]
    public void assignDriverToDispatch(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        String deleteSql = "DELETE FROM dispatch_bus WHERE dispatch_id = ? AND vehicle_seq = ?";
        String findBusSql = "SELECT bus_id FROM bus WHERE driver_id = ? LIMIT 1";
        String insertSql = "INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq) VALUES (?, ?, ?, ?)";

        try (Connection conn = DBConnectionManager.getConnection()) {
            try (PreparedStatement psDel = conn.prepareStatement(deleteSql)) {
                psDel.setInt(1, dispatchId);
                psDel.setInt(2, vehicleSeq);
                psDel.executeUpdate();
            }

            if (driverId == null || driverId.trim().isEmpty()) {
                return;
            }

            Integer assignedBusId = null;
            try (PreparedStatement psBus = conn.prepareStatement(findBusSql)) {
                psBus.setString(1, driverId);
                try (ResultSet rs = psBus.executeQuery()) {
                    if (rs.next()) {
                        assignedBusId = rs.getInt("bus_id");
                    }
                }
            }

            if (assignedBusId == null) {
                throw new SQLException("선택한 기사에게 1:1로 연결된 전담 버스가 없습니다.\n[버스 / 기사 통합 관리] 탭에서 먼저 버스와 기사를 연결해 주세요.");
            }

            try (PreparedStatement psIns = conn.prepareStatement(insertSql)) {
                psIns.setInt(1, dispatchId);
                psIns.setInt(2, assignedBusId);
                psIns.setString(3, driverId);
                psIns.setInt(4, vehicleSeq);
                psIns.executeUpdate();
            }
        }
    }

    // [기사 관리] 전체 기사 목록 + 1:1 연결된 차량번호 함께 조회
    public List<ShuttleDTO.DriverInfo> selectAllDrivers() throws SQLException {
        List<ShuttleDTO.DriverInfo> list = new ArrayList<>();
        String sql =
                "SELECT d.driver_id, d.password, d.name, d.phone, b.plate_number " +
                        "FROM driver d " +
                        "LEFT JOIN bus b ON d.driver_id = b.driver_id " +
                        "ORDER BY d.driver_id ASC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.DriverInfo(
                        rs.getString("driver_id"),
                        rs.getString("password"),
                        rs.getString("name"),
                        rs.getString("phone"),
                        rs.getString("plate_number")
                ));
            }
        }
        return list;
    }

    // [기사 관리] 아직 어떤 버스에도 1:1 연결되지 않은 미배정 기사 목록만 조회
    public List<ShuttleDTO.DriverInfo> selectUnassignedDrivers() throws SQLException {
        List<ShuttleDTO.DriverInfo> list = new ArrayList<>();
        String sql =
                "SELECT d.driver_id, d.password, d.name, d.phone " +
                        "FROM driver d " +
                        "LEFT JOIN bus b ON d.driver_id = b.driver_id " +
                        "WHERE b.bus_id IS NULL " +
                        "ORDER BY d.driver_id ASC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.DriverInfo(
                        rs.getString("driver_id"),
                        rs.getString("password"),
                        rs.getString("name"),
                        rs.getString("phone"),
                        null
                ));
            }
        }
        return list;
    }

    public void insertDriver(ShuttleDTO.DriverInfo d) throws SQLException {
        String sql = "INSERT INTO driver (driver_id, password, name, phone) VALUES (?, ?, ?, ?)";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, d.driverId);
            pstmt.setString(2, d.password);
            pstmt.setString(3, d.name);
            pstmt.setString(4, d.phone);
            pstmt.executeUpdate();
        }
    }

    public void deleteDriver(String driverId) throws SQLException {
        String sql = "DELETE FROM driver WHERE driver_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, driverId);
            pstmt.executeUpdate();
        }
    }

    // [버스 차량 관리 - 1:1 전담 기사 포함]
    public List<ShuttleDTO.BusInfo> selectAllBuses() throws SQLException {
        List<ShuttleDTO.BusInfo> list = new ArrayList<>();
        String sql =
                "SELECT b.bus_id, b.plate_number, b.capacity, b.driver_id, d.name AS driver_name " +
                        "FROM bus b " +
                        "LEFT JOIN driver d ON b.driver_id = d.driver_id " +
                        "ORDER BY b.bus_id ASC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.BusInfo(
                        rs.getInt("bus_id"),
                        rs.getString("plate_number"),
                        rs.getInt("capacity"),
                        rs.getString("driver_id"),
                        rs.getString("driver_name")
                ));
            }
        }
        return list;
    }

    public void insertBus(String plateNumber, int capacity, String driverId) throws SQLException {
        String sql = "INSERT INTO bus (plate_number, capacity, driver_id) VALUES (?, ?, ?)";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, plateNumber);
            pstmt.setInt(2, capacity);
            if (driverId != null && !driverId.trim().isEmpty()) {
                pstmt.setString(3, driverId.trim());
            } else {
                pstmt.setNull(3, Types.VARCHAR);
            }
            pstmt.executeUpdate();
        }
    }

    public void updateBusDriver(int busId, String driverId) throws SQLException {
        String sql = "UPDATE bus SET driver_id = ? WHERE bus_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            if (driverId != null && !driverId.trim().isEmpty()) {
                pstmt.setString(1, driverId.trim());
            } else {
                pstmt.setNull(1, Types.VARCHAR);
            }
            pstmt.setInt(2, busId);
            pstmt.executeUpdate();
        }
    }

    public void deleteBus(int busId) throws SQLException {
        String sql = "DELETE FROM bus WHERE bus_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, busId);
            pstmt.executeUpdate();
        }
    }

    // [게시글 관리]
    public List<ShuttleDTO.PostInfo> selectAllPosts() throws SQLException {
        List<ShuttleDTO.PostInfo> list = new ArrayList<>();
        String sql = "SELECT post_id, category, title, content, author_name, DATE_FORMAT(created_at, '%Y-%m-%d') AS dt FROM board_post ORDER BY post_id DESC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.PostInfo(
                        rs.getInt("post_id"), rs.getString("category"), rs.getString("title"),
                        rs.getString("content"), rs.getString("author_name"), rs.getString("dt")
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

    // [공지사항 등록]
    public void insertNotice(String title, String content, boolean isScheduled, String scheduledTime) throws SQLException {
        String sql = "INSERT INTO notice (title, content, is_scheduled, scheduled_time, is_sent) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, title);
            pstmt.setString(2, content);
            pstmt.setBoolean(3, isScheduled);
            pstmt.setString(4, isScheduled ? scheduledTime + ":00" : null);
            pstmt.setBoolean(5, !isScheduled);
            pstmt.executeUpdate();
        }
    }
}