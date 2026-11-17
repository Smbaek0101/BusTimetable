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

            pstmt.setString(1, routeName+ "%");
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    ShuttleDTO.ScheduleRow row = new ShuttleDTO.ScheduleRow();
                    row.dispatchId = rs.getInt("dispatch_id");
                    row.turnNumber = rs.getInt("turn_number");
                    row.allowStudentHall = rs.getBoolean("allow_student_hall");
                    row.busCount = rs.getInt("bus_count");
                    row.specialNote = rs.getString("special_note");
                    row.driverName = rs.getString("drivers") != null ? rs.getString("drivers") : "미배정";

                    // 요일 요약 문자열 생성
                    if (rs.getBoolean("sat")) row.dayInfo = "토";
                    else if (rs.getBoolean("sun")) row.dayInfo = "일";
                    else row.dayInfo = rs.getBoolean("fri") ? "월~금" : "월~목";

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

    public void deleteDispatch(int dispatchId) throws SQLException {
        String sql = "DELETE FROM dispatch WHERE dispatch_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, dispatchId);
            pstmt.executeUpdate();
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