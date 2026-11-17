import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ShuttleDAO {

    // [시간표 조회] 노선명으로 해당 노선의 전체 회차 및 정거장별 상세 시각 조회
    public List<ShuttleDTO.ScheduleRow> selectSchedulesByRouteName(String routeName) throws SQLException {
        List<ShuttleDTO.ScheduleRow> resultList = new ArrayList<>();

        String dispatchSql =
                "SELECT d.dispatch_id, d.turn_number, d.mon, d.tue, d.wed, d.thu, d.fri, d.sat, d.sun, " +
                        "       d.allow_student_hall, d.bus_count, d.special_note, " +
                        "       GROUP_CONCAT(dr.name ORDER BY db.vehicle_seq SEPARATOR ', ') AS drivers " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "LEFT JOIN dispatch_bus db ON d.dispatch_id = db.dispatch_id " +
                        "LEFT JOIN driver dr ON db.driver_id = dr.driver_id " +
                        "WHERE r.route_name LIKE ? " +
                        "GROUP BY d.dispatch_id " +
                        "ORDER BY d.turn_number ASC";

        String detailSql =
                "SELECT s.station_name, td.stop_status, td.scheduled_time, td.min_offset_min, td.max_offset_min " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = ? " +
                        "ORDER BY td.detail_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(dispatchSql);
             PreparedStatement detailStmt = conn.prepareStatement(detailSql)) {

            pstmt.setString(1, routeName + "%");
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    ShuttleDTO.ScheduleRow row = new ShuttleDTO.ScheduleRow();
                    row.dispatchId = rs.getInt("dispatch_id");
                    row.turnNumber = rs.getInt("turn_number");
                    row.allowStudentHall = rs.getBoolean("allow_student_hall");
                    row.busCount = rs.getInt("bus_count");
                    row.specialNote = rs.getString("special_note");
                    row.driverName = rs.getString("drivers") != null ? rs.getString("drivers") : "미배정";

                    row.mon = rs.getBoolean("mon");
                    row.tue = rs.getBoolean("tue");
                    row.wed = rs.getBoolean("wed");
                    row.thu = rs.getBoolean("thu");
                    row.fri = rs.getBoolean("fri");
                    row.sat = rs.getBoolean("sat");
                    row.sun = rs.getBoolean("sun");

                    // 요일 요약 문자열 생성
                    if (row.sat) row.dayInfo = "토";
                    else if (row.sun) row.dayInfo = "일";
                    else row.dayInfo = row.fri ? "월~금" : "월~목";

                    // 정거장별 상세 시각 조회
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
                    resultList.add(row);
                }
            }
        }
        return resultList;
    }

    // [시간표 수정 저장] 회차 메타정보 및 특정 정거장 시간 업데이트
    public void updateDispatchMeta(int dispatchId, boolean fri, boolean allowStudentHall, int busCount, String note) throws SQLException {
        String sql = "UPDATE dispatch SET fri = ?, allow_student_hall = ?, bus_count = ?, special_note = ? WHERE dispatch_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setBoolean(1, fri);
            pstmt.setBoolean(2, allowStudentHall);
            pstmt.setInt(3, busCount);
            pstmt.setString(4, note);
            pstmt.setInt(5, dispatchId);
            pstmt.executeUpdate();
        }
    }

    public void updateTimetableCell(int dispatchId, String stationName, String status, String timeStr, Integer minOff, Integer maxOff) throws SQLException {
        String sql =
                "UPDATE timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "SET td.stop_status = ?, td.scheduled_time = ?, td.min_offset_min = ?, td.max_offset_min = ? " +
                        "WHERE td.dispatch_id = ? AND s.station_name = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, status);
            pstmt.setString(2, timeStr);
            if (minOff != null) pstmt.setInt(3, minOff); else pstmt.setNull(3, Types.INTEGER);
            if (maxOff != null) pstmt.setInt(4, maxOff); else pstmt.setNull(4, Types.INTEGER);
            pstmt.setInt(5, dispatchId);
            pstmt.setString(6, stationName);
            pstmt.executeUpdate();
        }
    }

    // [선택 삭제] 자식 테이블까지 안전하게 일괄 삭제
    public void deleteDispatch(int dispatchId) throws SQLException {
        Connection conn = null;
        try {
            conn = DBConnectionManager.getConnection();
            conn.setAutoCommit(false);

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

    // [노선별 정거장 목록 조회]
    public List<String> selectStationsByRouteName(String routeName) throws SQLException {
        List<String> stations = new ArrayList<>();
        String sql =
                "SELECT s.station_name " +
                        "FROM timetable_detail td " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE td.dispatch_id = (" +
                        "    SELECT d.dispatch_id FROM dispatch d " +
                        "    JOIN route r ON d.route_id = r.route_id " +
                        "    WHERE r.route_name LIKE ? ORDER BY d.turn_number ASC LIMIT 1" +
                        ") " +
                        "ORDER BY td.detail_id ASC";

        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, routeName + "%");
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    stations.add(rs.getString("station_name"));
                }
            }
        }
        return stations;
    }

    // [중복 시간대 검사] 동일 노선 & 겹치는 요일에 이미 존재하는 시간대가 있는지 확인
    public String findConflictingSchedule(
            String routeName,
            boolean mon, boolean tue, boolean wed, boolean thu, boolean fri, boolean sat, boolean sun,
            List<String> stationNames, List<String> statuses, List<String> times) throws SQLException {

        String sql =
                "SELECT d.turn_number, s.station_name, TIME_FORMAT(td.scheduled_time, '%H:%i') AS hhmm " +
                        "FROM dispatch d " +
                        "JOIN route r ON d.route_id = r.route_id " +
                        "JOIN timetable_detail td ON d.dispatch_id = td.dispatch_id " +
                        "JOIN station s ON td.station_id = s.station_id " +
                        "WHERE r.route_name LIKE ? " +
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

                pstmt.setString(1, routeName + "%");
                pstmt.setString(2, stationNames.get(i));
                pstmt.setString(3, times.get(i));
                pstmt.setBoolean(4, mon);
                pstmt.setBoolean(5, tue);
                pstmt.setBoolean(6, wed);
                pstmt.setBoolean(7, thu);
                pstmt.setBoolean(8, fri);
                pstmt.setBoolean(9, sat);
                pstmt.setBoolean(10, sun);

                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt("turn_number") + "회차 (" +
                                rs.getString("station_name") + " " + rs.getString("hhmm") + ")";
                    }
                }
            }
        }
        return null; // 중복 없음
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
            conn.setAutoCommit(false); // 트랜잭션 시작

            // 1. route_id 조회
            int routeId;
            try (PreparedStatement psRoute = conn.prepareStatement(findRouteSql)) {
                psRoute.setString(1, routeName + "%");
                try (ResultSet rs = psRoute.executeQuery()) {
                    if (!rs.next()) throw new SQLException("DB에서 노선을 찾을 수 없습니다: " + routeName);
                    routeId = rs.getInt("route_id");
                }
            }

            // 2. dispatch 테이블 INSERT 후 생성된 dispatch_id 획득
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

            // 3. 정거장별 timetable_detail INSERT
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

            conn.commit(); // 모두 성공 시 커밋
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

    // [버스기사 배정] 특정 회차(dispatch_id)에 버스기사 배정 또는 해제
    public void assignDriverToDispatch(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        String deleteSql = "DELETE FROM dispatch_bus WHERE dispatch_id = ? AND vehicle_seq = ?";
        String insertNullBusSql = "INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq) VALUES (?, NULL, ?, ?)";
        String insertWithBusSql = "INSERT INTO dispatch_bus (dispatch_id, bus_id, driver_id, vehicle_seq) " +
                "VALUES (?, (SELECT bus_id FROM bus ORDER BY bus_id ASC LIMIT 1), ?, ?)";

        try (Connection conn = DBConnectionManager.getConnection()) {
            // 1. 기존 호차 배정 삭제
            try (PreparedStatement psDel = conn.prepareStatement(deleteSql)) {
                psDel.setInt(1, dispatchId);
                psDel.setInt(2, vehicleSeq);
                psDel.executeUpdate();
            }

            // "미배정" 선택 시 종료
            if (driverId == null || driverId.trim().isEmpty()) {
                return;
            }

            // 2. 새 기사 배정 (bus_id NULL 허용 여부에 따라 자동 처리)
            try (PreparedStatement psIns = conn.prepareStatement(insertNullBusSql)) {
                psIns.setInt(1, dispatchId);
                psIns.setString(2, driverId);
                psIns.setInt(3, vehicleSeq);
                psIns.executeUpdate();
            } catch (SQLException ex) {
                try (PreparedStatement psInsFallback = conn.prepareStatement(insertWithBusSql)) {
                    psInsFallback.setInt(1, dispatchId);
                    psInsFallback.setString(2, driverId);
                    psInsFallback.setInt(3, vehicleSeq);
                    psInsFallback.executeUpdate();
                }
            }
        }
    }

    // [기사 관리]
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

    // [버스 차량 관리]
    public List<ShuttleDTO.BusInfo> selectAllBuses() throws SQLException {
        List<ShuttleDTO.BusInfo> list = new ArrayList<>();
        String sql = "SELECT bus_id, plate_number, capacity FROM bus ORDER BY bus_id ASC";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                list.add(new ShuttleDTO.BusInfo(
                        rs.getInt("bus_id"), rs.getString("plate_number"), rs.getInt("capacity")
                ));
            }
        }
        return list;
    }

    public void insertBus(String plateNumber, int capacity) throws SQLException {
        String sql = "INSERT INTO bus (plate_number, capacity) VALUES (?, ?)";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, plateNumber);
            pstmt.setInt(2, capacity);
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
            pstmt.setBoolean(5, !isScheduled); // 즉시 발송이면 바로 1(발송완료) 처리
            pstmt.executeUpdate();
        }
    }
}