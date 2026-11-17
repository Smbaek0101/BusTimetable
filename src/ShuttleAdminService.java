import javax.swing.table.DefaultTableModel;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ShuttleAdminService {
    private final ShuttleDAO dao = new ShuttleDAO();

    private static class ParsedTime {
        String status;
        String timeStr;
        Integer minOff;
        Integer maxOff;
    }

    private ParsedTime parseCellInput(String raw) {
        ParsedTime pt = new ParsedTime();
        String val = (raw == null) ? "" : raw.trim();
        Pattern condPattern = Pattern.compile("(\\d+)~(\\d+)");

        if (val.isEmpty() || "X".equalsIgnoreCase(val) || "Χ".equals(val)) {
            pt.status = "SKIP";
        } else if ("경유".equals(val)) {
            pt.status = "PASS_THROUGH";
        } else if (val.contains("~")) {
            Matcher m = condPattern.matcher(val);
            if (m.find()) {
                pt.status = "CONDITIONAL";
                pt.minOff = Integer.parseInt(m.group(1));
                pt.maxOff = Integer.parseInt(m.group(2));
            } else {
                throw new IllegalArgumentException("조건부 시간 형식이 올바르지 않습니다 (예: 5~10분): " + val);
            }
        } else {
            if (val.matches("\\d:\\d{2}")) val = "0" + val;
            if (!val.matches("\\d{2}:\\d{2}(:\\d{2})?")) {
                throw new IllegalArgumentException("시간 형식이 올바르지 않습니다 (예: 08:30, X, 경유, 5~10분): " + val);
            }
            pt.status = "SCHEDULED";
            pt.timeStr = (val.length() == 5) ? val + ":00" : val;
        }
        return pt;
    }

    public List<String> getStationsForRoute(String dayType, String route) throws SQLException {
        String routeName = resolveRouteName(dayType, route);
        List<String> stations = dao.selectStationsByRouteName(routeName);
        if (stations.isEmpty()) {
            if (route.contains("천안아산")) return List.of("아산캠퍼스(출발)", "천안아산역(출발)", "아산캠퍼스(도착)");
            if (route.contains("천안역")) return List.of("아산캠퍼스(출발)", "천안역(출발)", "하이렉스파 건너편", "용암마을", "아산캠퍼스(도착)");
            if (route.contains("터미널")) return List.of("아산캠퍼스(출발)", "천안터미널", "두정동 맥도날드", "홈마트 에브리데이", "서울대정병원", "아산캠퍼스(도착)");
            if (route.contains("온양")) return List.of("아산캠퍼스(출발)", "주은아파트", "온양온천역", "아산터미널", "권곡초", "아산캠퍼스(도착)");
        }
        return stations;
    }

    public int getNextTurnNumber(String dayType, String route) throws SQLException {
        String routeName = resolveRouteName(dayType, route);
        List<ShuttleDTO.ScheduleRow> rows = dao.selectSchedulesByRouteName(routeName);
        int maxTurn = 0;
        for (ShuttleDTO.ScheduleRow r : rows) {
            if (r.turnNumber > maxTurn) maxTurn = r.turnNumber;
        }
        return maxTurn + 1;
    }

    public List<ShuttleDTO.DriverBusInfo> getAllDriverBusPairs() throws SQLException {
        return dao.selectAllDriverBusPairs();
    }

    public List<ShuttleDTO.DriverInfo> getAllDrivers() throws SQLException {
        return dao.selectAllDrivers();
    }

    public void assignDriver(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        dao.assignDriverToDispatch(dispatchId, driverId, vehicleSeq);
    }

    public void addScheduleDispatch(
            String dayType, String route, int turnNumber, String dayRule,
            Map<String, String> stationTimeMap,
            boolean allowStudentHall, int busCount, String specialNote) throws SQLException {
        addScheduleDispatch(dayType, route, turnNumber, dayRule,
                stationTimeMap, allowStudentHall, busCount, specialNote, null);
    }

    public void addScheduleDispatch(
            String dayType, String route, int turnNumber, String dayRule,
            Map<String, String> stationTimeMap,
            boolean allowStudentHall, int busCount, String specialNote,
            String driverId) throws SQLException {

        String effectiveDayType = dayType;
        if ("토".equals(dayRule)) effectiveDayType = "토요일";
        else if ("일".equals(dayRule)) effectiveDayType = "일요일";

        String routeName = resolveRouteName(effectiveDayType, route);

        boolean mon = false, tue = false, wed = false, thu = false, fri = false, sat = false, sun = false;
        if ("월~금".equals(dayRule)) {
            mon = tue = wed = thu = fri = true;
        } else if ("월~목".equals(dayRule)) {
            mon = tue = wed = thu = true;
            if (specialNote == null || specialNote.isBlank()) specialNote = "금(X)";
        } else if ("토".equals(dayRule)) {
            sat = true;
        } else if ("일".equals(dayRule)) {
            sun = true;
        }

        List<String> stationNames = new ArrayList<>();
        List<String> statuses = new ArrayList<>();
        List<String> times = new ArrayList<>();
        List<Integer> minOffsets = new ArrayList<>();
        List<Integer> maxOffsets = new ArrayList<>();

        for (Map.Entry<String, String> entry : stationTimeMap.entrySet()) {
            ParsedTime pt = parseCellInput(entry.getValue());
            stationNames.add(entry.getKey());
            statuses.add(pt.status);
            times.add(pt.timeStr);
            minOffsets.add(pt.minOff);
            maxOffsets.add(pt.maxOff);
        }

        String conflict = dao.findConflictingSchedule(
                routeName, mon, tue, wed, thu, fri, sat, sun,
                stationNames, statuses, times
        );
        if (conflict != null) {
            throw new IllegalArgumentException(
                    "같은 노선에 이미 동일한 시간대의 배차가 존재합니다.\n중복 대상: " + conflict
            );
        }

        int newDispatchId = dao.insertNewDispatch(
                routeName, turnNumber, mon, tue, wed, thu, fri, sat, sun,
                allowStudentHall, busCount, specialNote,
                stationNames, statuses, times, minOffsets, maxOffsets
        );

        if (driverId != null && !driverId.isBlank()) {
            dao.assignDriverToDispatch(newDispatchId, driverId, 1);
        }
    }

    public String resolveRouteName(String dayType, String route) {
        String suffix = "평일";
        if (dayType != null) {
            if (dayType.contains("토")) suffix = "토요일";
            else if (dayType.contains("일")) suffix = "일요일";
            else if (dayType.contains("주말")) suffix = "주말";
        }

        String prefix = route;
        if (route != null) {
            if (route.contains("천안아산") || route.contains("탕정")) prefix = "천안아산역";
            else if (route.contains("온양") || route.contains("아산터미널")) prefix = "온양온천역";
            else if (route.contains("천안역")) prefix = "천안역";
            else if (route.contains("터미널")) prefix = "천안터미널";
        }

        return prefix + "_" + suffix;
    }

    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route) throws SQLException {
        loadScheduleToTable(model, dayType, route, "전체", "전체요일", "순번순");
    }

    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route, String direction) throws SQLException {
        loadScheduleToTable(model, dayType, route, direction, "전체요일", "순번순");
    }

    public void loadScheduleToTable(
            DefaultTableModel model, String dayType, String route,
            String direction, String specificDay, String sortBy) throws SQLException {

        model.setRowCount(0);
        String routeName = resolveRouteName(dayType, route);

        if (routeName.startsWith("온양온천역") && !routeName.endsWith("평일")) {
            model.setColumnIdentifiers(new String[]{"운행 안내"});
            model.addRow(new Object[]{"온양온천역/아산터미널 노선은 평일(월~금)에만 운행하며 주말에는 운행하지 않습니다."});
            return;
        }

        List<ShuttleDTO.ScheduleRow> rows = dao.selectSchedulesByRouteName(routeName);
        if (rows.isEmpty()) {
            model.setColumnIdentifiers(new String[]{"안내"});
            model.addRow(new Object[]{"[" + routeName + "] 조건의 운행 시간표가 DB에 없습니다."});
            return;
        }

        List<String> stationCols = new ArrayList<>(rows.get(0).stationTimes.keySet());
        String firstStation = stationCols.get(0);
        String lastStation = stationCols.get(stationCols.size() - 1);

        List<ShuttleDTO.ScheduleRow> filtered = new ArrayList<>();
        for (ShuttleDTO.ScheduleRow r : rows) {
            String campusDepart = r.stationTimes.getOrDefault(firstStation, "X");
            String campusArrive = r.stationTimes.getOrDefault(lastStation, "X");

            if ("하교".equals(direction)) {
                if ("X".equalsIgnoreCase(campusDepart) || campusDepart.isEmpty()) continue;
            } else if ("등교".equals(direction)) {
                if ("X".equalsIgnoreCase(campusArrive) || campusArrive.isEmpty()) continue;
            }

            if (specificDay != null && !"전체요일".equals(specificDay)) {
                boolean match = switch (specificDay) {
                    case "월" -> r.mon;
                    case "화" -> r.tue;
                    case "수" -> r.wed;
                    case "목" -> r.thu;
                    case "금" -> r.fri;
                    case "토" -> r.sat;
                    case "일" -> r.sun;
                    default -> true;
                };
                if (!match) continue;
            }
            filtered.add(r);
        }

        if ("출발시간순".equals(sortBy)) {
            filtered.sort((a, b) -> {
                int cmp = a.getFirstDepartureTime().compareTo(b.getFirstDepartureTime());
                return cmp != 0 ? cmp : Integer.compare(a.turnNumber, b.turnNumber);
            });
        } else if ("요일별".equals(sortBy)) {
            filtered.sort((a, b) -> {
                int cmp = Integer.compare(a.getDaySortRank(), b.getDaySortRank());
                if (cmp != 0) return cmp;
                return a.getFirstDepartureTime().compareTo(b.getFirstDepartureTime());
            });
        } else {
            filtered.sort(Comparator.comparingInt((ShuttleDTO.ScheduleRow r) -> r.turnNumber)
                    .thenComparingInt(r -> r.dispatchId));
        }

        List<String> headers = new ArrayList<>();
        headers.add("ID");
        headers.add("운행요일");
        headers.add("순번");
        headers.addAll(stationCols);
        headers.add("학생회관승차");
        headers.add("운행대수");
        headers.add("담당 기사 (전담차량)");
        headers.add("특이사항");
        model.setColumnIdentifiers(headers.toArray());

        for (ShuttleDTO.ScheduleRow r : filtered) {
            List<Object> rowData = new ArrayList<>();
            rowData.add(r.dispatchId);
            rowData.add(r.dayInfo);
            rowData.add(r.turnNumber + "회");
            for (String st : stationCols) {
                rowData.add(r.stationTimes.getOrDefault(st, "X"));
            }
            rowData.add(r.allowStudentHall ? "가능(적색)" : "불가");
            rowData.add(r.busCount + "대");
            rowData.add(r.driverName);
            rowData.add(r.specialNote != null ? r.specialNote : "");
            model.addRow(rowData.toArray());
        }
    }

    public void saveScheduleFromTable(DefaultTableModel model) throws SQLException {
        int colCount = model.getColumnCount();
        if (colCount <= 1 || model.getRowCount() == 0) {
            throw new IllegalStateException("저장할 시간표 데이터가 없습니다.");
        }

        for (int r = 0; r < model.getRowCount(); r++) {
            int dispatchId = Integer.parseInt(model.getValueAt(r, 0).toString());
            String dayInfo = model.getValueAt(r, 1).toString();
            boolean fri = dayInfo.contains("금");

            String studentHallStr = model.getValueAt(r, colCount - 4).toString();
            boolean allowStudentHall = studentHallStr.contains("가능") || "true".equalsIgnoreCase(studentHallStr);

            String busCountStr = model.getValueAt(r, colCount - 3).toString().replaceAll("[^0-9]", "");
            int busCount = busCountStr.isEmpty() ? 1 : Integer.parseInt(busCountStr);

            String note = model.getValueAt(r, colCount - 1).toString();

            dao.updateDispatchMeta(dispatchId, fri, allowStudentHall, busCount, note);

            for (int c = 3; c <= colCount - 5; c++) {
                String stationName = model.getColumnName(c);
                ParsedTime pt = parseCellInput(model.getValueAt(r, c).toString());
                dao.updateTimetableCell(dispatchId, stationName, pt.status, pt.timeStr, pt.minOff, pt.maxOff);
            }
        }
    }

    public void deleteScheduleRow(int dispatchId) throws SQLException {
        dao.deleteDispatch(dispatchId);
    }

    // =========================================================================
    // [1:1 통합] 버스기사 & 전담 버스 관리 연동
    // =========================================================================
    public void loadDriverBusToTable(DefaultTableModel model) throws SQLException {
        model.setRowCount(0);
        for (ShuttleDTO.DriverBusInfo item : dao.selectAllDriverBusPairs()) {
            String busIdStr = (item.busId > 0) ? String.valueOf(item.busId) : "-";
            String plateStr = (item.plateNumber != null) ? item.plateNumber : "미배정";
            String capStr = (item.busId > 0) ? item.capacity + "명" : "-";

            model.addRow(new Object[]{
                    item.driverId,
                    item.name,
                    item.phone,
                    busIdStr,
                    plateStr,
                    capStr
            });
        }
    }

    public void registerDriverAndBus(
            String driverId, String password, String name, String phone,
            String plateNumber, int capacity) throws SQLException {

        if (driverId == null || driverId.trim().isEmpty()) {
            throw new IllegalArgumentException("기사 ID를 입력하세요.");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("기사 성함을 입력하세요.");
        }
        if (phone == null || phone.trim().isEmpty()) {
            throw new IllegalArgumentException("기사 연락처를 입력하세요.");
        }
        if (plateNumber == null || plateNumber.trim().isEmpty()) {
            throw new IllegalArgumentException("전담 차량번호를 입력하세요.");
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("좌석 정원은 1명 이상이어야 합니다.");
        }

        String pw = (password == null || password.trim().isEmpty()) ? "1234" : password.trim();
        ShuttleDTO.DriverInfo driver = new ShuttleDTO.DriverInfo(
                driverId.trim(), pw, name.trim(), phone.trim()
        );
        dao.insertDriverWithBus(driver, plateNumber.trim(), capacity);
    }

    public void removeDriverAndBus(String driverId) throws SQLException {
        if (driverId == null || driverId.trim().isEmpty()) {
            throw new IllegalArgumentException("삭제할 기사 ID가 유효하지 않습니다.");
        }
        dao.deleteDriverWithBus(driverId.trim());
    }

    // 게시글 및 공지사항 연동
    public List<ShuttleDTO.PostInfo> loadPostsToTable(DefaultTableModel model) throws SQLException {
        model.setRowCount(0);
        List<ShuttleDTO.PostInfo> posts = dao.selectAllPosts();
        for (ShuttleDTO.PostInfo p : posts) {
            model.addRow(new Object[]{p.postId, p.title, p.authorName, p.createdAt});
        }
        return posts;
    }

    public void removePost(int postId) throws SQLException {
        dao.deletePost(postId);
    }

    public void sendOrScheduleNotice(String title, String content, boolean isScheduled, String timeHHmm) throws SQLException {
        if (title == null || title.trim().isEmpty() || content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("공지 제목과 내용을 모두 입력하세요.");
        }
        dao.insertNotice(title.trim(), content.trim(), isScheduled, timeHHmm);
    }
}