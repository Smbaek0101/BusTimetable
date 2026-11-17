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

    // 시간 입력값("08:05", "8:05", "X", "경유", "5~10분") 파싱용 내부 클래스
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
            // "8:05"처럼 한 자리 시(hour)로 입력한 경우 "08:05"로 자동 보정
            if (val.matches("\\d:\\d{2}")) val = "0" + val;
            if (!val.matches("\\d{2}:\\d{2}(:\\d{2})?")) {
                throw new IllegalArgumentException("시간 형식이 올바르지 않습니다 (예: 08:30, X, 경유, 5~10분): " + val);
            }
            pt.status = "SCHEDULED";
            pt.timeStr = (val.length() == 5) ? val + ":00" : val;
        }
        return pt;
    }

    // 팝업창에 띄울 노선별 정거장 목록 반환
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

    // 다음 회차 번호 자동 계산
    public int getNextTurnNumber(String dayType, String route) throws SQLException {
        String routeName = resolveRouteName(dayType, route);
        List<ShuttleDTO.ScheduleRow> rows = dao.selectSchedulesByRouteName(routeName);
        int maxTurn = 0;
        for (ShuttleDTO.ScheduleRow r : rows) {
            if (r.turnNumber > maxTurn) maxTurn = r.turnNumber;
        }
        return maxTurn + 1;
    }

    // 등록된 전체 기사 목록 반환
    public List<ShuttleDTO.DriverInfo> getAllDrivers() throws SQLException {
        return dao.selectAllDrivers();
    }

    // 기존/신규 시간표 회차에 기사 배정
    public void assignDriver(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        dao.assignDriverToDispatch(dispatchId, driverId, vehicleSeq);
    }

    // 8개 인자 호환용 오버로딩
    public void addScheduleDispatch(
            String dayType, String route, int turnNumber, String dayRule,
            Map<String, String> stationTimeMap,
            boolean allowStudentHall, int busCount, String specialNote) throws SQLException {
        addScheduleDispatch(dayType, route, turnNumber, dayRule,
                stationTimeMap, allowStudentHall, busCount, specialNote, null);
    }

    // 새 창(ScheduleAddDialog)에서 입력한 배차 정보를 중복 검증 후 DB에 저장 + 기사 배정
    public void addScheduleDispatch(
            String dayType, String route, int turnNumber, String dayRule,
            Map<String, String> stationTimeMap,
            boolean allowStudentHall, int busCount, String specialNote,
            String driverId) throws SQLException {

        String routeName = resolveRouteName(dayType, route);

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

        // 1. 동일 노선 내 중복 시간대 검증
        String conflict = dao.findConflictingSchedule(
                routeName, mon, tue, wed, thu, fri, sat, sun,
                stationNames, statuses, times
        );
        if (conflict != null) {
            throw new IllegalArgumentException(
                    "같은 노선에 이미 동일한 시간대의 배차가 존재합니다.\n중복 대상: " + conflict
            );
        }

        // 2. 신규 배차 INSERT
        int newDispatchId = dao.insertNewDispatch(
                routeName, turnNumber, mon, tue, wed, thu, fri, sat, sun,
                allowStudentHall, busCount, specialNote,
                stationNames, statuses, times, minOffsets, maxOffsets
        );

        // 3. 선택된 기사가 있으면 즉시 배정
        if (driverId != null && !driverId.isBlank()) {
            dao.assignDriverToDispatch(newDispatchId, driverId, 1);
        }
    }

    // GUI 필터값을 DB route_name 접두사로 변환
    public String resolveRouteName(String dayType, String route) {
        String suffix = "평일";
        if (dayType != null) {
            if (dayType.contains("토") || dayType.contains("주말")) suffix = "토요일";
            else if (dayType.contains("일")) suffix = "일요일";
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

    // 3개 파라미터 호환용
    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route) throws SQLException {
        loadScheduleToTable(model, dayType, route, "전체", "전체요일", "순번순");
    }

    // 4개 파라미터 호환용
    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route, String direction) throws SQLException {
        loadScheduleToTable(model, dayType, route, direction, "전체요일", "순번순");
    }

    // 메인 시간표 로드 (요일 + 노선 + 등/하교 + 특정요일 필터 + 출발시간순/요일별 정렬)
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

        // 1) 등교/하교 및 특정 요일 필터링
        List<ShuttleDTO.ScheduleRow> filtered = new ArrayList<>();
        for (ShuttleDTO.ScheduleRow r : rows) {
            String campusDepart = r.stationTimes.getOrDefault(firstStation, "X");

            if ("하교".equals(direction)) {
                if ("X".equalsIgnoreCase(campusDepart) || campusDepart.isEmpty()) continue;
            } else if ("등교".equals(direction)) {
                if (!"X".equalsIgnoreCase(campusDepart) && !campusDepart.isEmpty()) continue;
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

        // 2) 정렬 적용 (출발 시간순 / 요일별 / 순번순)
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
            filtered.sort(Comparator.comparingInt(r -> r.turnNumber));
        }

        List<String> headers = new ArrayList<>();
        headers.add("ID");
        headers.add("운행요일");
        headers.add("순번");
        headers.addAll(stationCols);
        headers.add("학생회관승차");
        headers.add("운행대수");
        headers.add("담당 기사");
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

    // 2. 시간표 테이블 수정 내용 일괄 파싱 및 DB 저장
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

    // 3. 기사 관리 연동
    public void loadDriversToTable(DefaultTableModel model) throws SQLException {
        model.setRowCount(0);
        for (ShuttleDTO.DriverInfo d : dao.selectAllDrivers()) {
            model.addRow(new Object[]{d.driverId, d.name, d.phone});
        }
    }

    public void registerDriver(String id, String name, String phone) throws SQLException {
        if (id == null || id.trim().isEmpty() || name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("기사 ID와 이름은 필수입니다.");
        }
        dao.insertDriver(new ShuttleDTO.DriverInfo(id.trim(), "1234", name.trim(), phone.trim()));
    }

    public void removeDriver(String driverId) throws SQLException {
        dao.deleteDriver(driverId);
    }

    // 4. 버스 차량 관리 연동
    public void loadBusesToTable(DefaultTableModel model) throws SQLException {
        model.setRowCount(0);
        for (ShuttleDTO.BusInfo b : dao.selectAllBuses()) {
            model.addRow(new Object[]{b.busId, b.plateNumber, b.capacity + "명"});
        }
    }

    public void registerBus(String plateNumber, int capacity) throws SQLException {
        if (plateNumber == null || plateNumber.trim().isEmpty()) {
            throw new IllegalArgumentException("차량번호를 입력하세요.");
        }
        dao.insertBus(plateNumber.trim(), capacity);
    }

    public void removeBus(int busId) throws SQLException {
        dao.deleteBus(busId);
    }

    // 5. 게시글 및 공지사항 연동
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