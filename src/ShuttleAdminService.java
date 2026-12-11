import javax.swing.table.DefaultTableModel;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
                if (pt.minOff > pt.maxOff) {
                    throw new IllegalArgumentException("조건부 시간의 최소값이 최대값보다 큽니다 (예: 5~10분): " + val);
                }
            } else {
                throw new IllegalArgumentException("조건부 시간 형식이 올바르지 않습니다 (예: 5~10분): " + val);
            }
        } else {
            if (val.matches("\\d:\\d{2}")) val = "0" + val;
            if (!val.matches("\\d{2}:\\d{2}(:\\d{2})?")) {
                throw new IllegalArgumentException("시간 형식이 올바르지 않습니다 (예: 08:30, X, 경유, 5~10분): " + val);
            }
            String full = (val.length() == 5) ? val + ":00" : val;
            try {
                LocalTime.parse(full);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("존재하지 않는 시각입니다 (00:00~23:59): " + val);
            }
            pt.status = "SCHEDULED";
            pt.timeStr = full;
        }
        return pt;
    }

    /**
     * 정거장 순서대로 정시(08:30 같은 값)가 늘어나는지 확인. "X·경유·5~10분"은 건너뜀.
     * 예: 출발 08:30 인데 도착 08:20 이면 오류 (앱 표시와 기사 로그인 허용 시간이 꼬이므로)
     */
    private static void checkTimeOrder(List<String> stationNames, List<String> statuses, List<String> times) {
        String prevStation = null, prevTime = null;
        for (int i = 0; i < statuses.size(); i++) {
            if (!"SCHEDULED".equals(statuses.get(i))) continue;
            String t = times.get(i);
            if (prevTime != null && t.compareTo(prevTime) <= 0) {
                throw new IllegalArgumentException("[" + stationNames.get(i) + "] " + t.substring(0, 5) + " 이(가) 앞 정거장 ["
                        + prevStation + "] " + prevTime.substring(0, 5) + " 보다 빠르거나 같습니다. 정거장 순서대로 시각이 늦어져야 합니다.");
            }
            prevStation = stationNames.get(i);
            prevTime = t;
        }
    }

    /** 금요일 운행 여부에 맞춰 특이사항의 "금(X)" 표시를 넣거나 뺌 */
    static String syncFridayNote(String note, boolean fri) {
        String n = note == null ? "" : note.trim();
        if (fri) {
            n = n.replaceAll("금\\(X\\)\\s*,?\\s*", "").trim();
            n = n.replaceAll("^,\\s*|\\s*,$", "").trim();
        } else if (!n.contains("금(X)")) {
            n = n.isEmpty() ? "금(X)" : "금(X), " + n;
        }
        return n;
    }

    public List<String> getStationsForRoute(String dayType, String route) throws SQLException {
        String routeName = resolveRouteName(dayType, route);
        List<String> stations = dao.selectStationsByRouteName(routeName);
        if (stations.isEmpty()) {
            if (route.contains("천안아산")) return List.of("아산캠퍼스(출발)", "천안아산역(출발)", "아산캠퍼스(도착)");
            if (route.contains("천안역")) return List.of("아산캠퍼스(출발)", "천안역(출발)", "하이렉스파건너편", "용암마을", "아산캠퍼스(도착)");
            if (route.contains("터미널")) return List.of("아산캠퍼스(출발)", "천안터미널", "두정동(대전한방병원 옆) 맥도날드", "홈마트 에브리데이", "서울대정병원", "아산캠퍼스(도착)");
            if (route.contains("온양")) return List.of("아산캠퍼스(출발)", "주은아파트 버스정류장", "온양온천역", "아산터미널", "권곡초 버스정류장", "아산캠퍼스(도착)");
        }
        return stations;
    }

    // 주말 다이얼로그에서 "토"/"일" 선택값에 맞는 노선의 다음 순번 조회
    public int getNextTurnNumber(String dayType, String route, String dayRule) throws SQLException {
        String effective = dayType;
        if ("토".equals(dayRule)) effective = "토요일";
        else if ("일".equals(dayRule)) effective = "일요일";
        return getNextTurnNumber(effective, route);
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

    // 앱 기사 로그인 (소켓 서버 LOGIN). 실패하면 null
    public ShuttleDTO.DriverBusInfo loginDriver(String driverId, String password) throws SQLException {
        if (driverId == null || driverId.isBlank() || password == null || password.isEmpty()) return null;
        return dao.authenticateDriver(driverId, password);
    }

    public boolean driverIdExists(String driverId) throws SQLException {
        if (driverId == null || driverId.isBlank()) return false;
        return dao.existsDriverId(driverId);
    }

    public List<ShuttleDTO.DriverInfo> getAllDrivers() throws SQLException {
        return dao.selectAllDrivers();
    }

    public void assignDriver(int dispatchId, String driverId, int vehicleSeq) throws SQLException {
        dao.assignDriverToDispatch(dispatchId, driverId, vehicleSeq);
    }

    // ------------------------------------------------------------------
    // 기사 배정: 영구(기본 담당) / 임시(날짜별)
    // ------------------------------------------------------------------

    private final DriverTripDAO tripDao = new DriverTripDAO();

    public static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text == null ? "" : text.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("날짜를 yyyy-MM-dd 형식으로 입력하세요. (예: " + LocalDate.now() + ")");
        }
    }

    /** 회차·호차의 기본 담당과 그 날짜 임시 배정 */
    public ShuttleDTO.SlotAssignment getSlotAssignment(int dispatchId, int vehicleSeq, LocalDate date) throws SQLException {
        return tripDao.selectSlot(dispatchId, vehicleSeq, date);
    }

    /** 배정하려는 기사의 시간이 겹치는 운행 목록. date 가 null 이면 기본 담당(영구) 기준, 있으면 그날 기준 */
    public List<String> findAssignConflicts(String driverId, int dispatchId, LocalDate date) throws SQLException {
        if (driverId == null || driverId.isBlank()) return List.of();
        return date == null ? tripDao.findPermanentConflicts(driverId, dispatchId)
                : tripDao.findDateConflicts(driverId, dispatchId, date);
    }

    /** 임시 배정: 그 날짜에만 driverId 가 운행 (null 이면 그날 이 호차는 담당 기사 없음) */
    public void assignTemporary(int dispatchId, int vehicleSeq, String driverId, LocalDate date, String reason) throws SQLException {
        if (date == null) throw new IllegalArgumentException("임시 배정할 날짜를 입력하세요.");
        if (date.isBefore(LocalDate.now())) throw new IllegalArgumentException("지난 날짜에는 임시 배정할 수 없습니다.");
        if (driverId != null && tripDao.selectDriverBus(driverId) == null) {
            throw new IllegalArgumentException("해당 기사(" + driverId + ")와 1:1 매칭된 전담 버스가 없습니다.");
        }
        if (reason != null && reason.trim().length() > 100) throw new IllegalArgumentException("변경 사유는 100자 이내로 입력하세요.");
        tripDao.upsertOverride(date, dispatchId, vehicleSeq, driverId, reason);
    }

    /** 임시 배정 해제: 그날도 기본 담당 기사가 운행 */
    public boolean clearTemporary(int dispatchId, int vehicleSeq, LocalDate date) throws SQLException {
        return tripDao.deleteOverride(date, dispatchId, vehicleSeq) > 0;
    }

    // ------------------------------------------------------------------
    // 기사 앱 (소켓 서버 GET_MY_TRIPS / REPORT_STATUS)
    // ------------------------------------------------------------------

    public DriverTripDAO.ServiceDay getServiceDay(LocalDate date) throws SQLException {
        return tripDao.resolveServiceDay(date);
    }

    public List<ShuttleDTO.AssignedTrip> getEffectiveTrips(String driverId, DriverTripDAO.ServiceDay day) throws SQLException {
        return tripDao.selectEffectiveTrips(driverId, day);
    }

    public List<ShuttleDTO.TripStop> getTripStops(int dispatchId) throws SQLException {
        return tripDao.selectStops(dispatchId);
    }

    // ------------------------------------------------------------------
    // 앱 공지·게시판 (소켓 서버 GET_NOTICES / GET_POSTS / GET_POST / CREATE_POST)
    // ------------------------------------------------------------------

    private final BoardDAO boardDao = new BoardDAO();
    private final ScheduleDAO scheduleDao = new ScheduleDAO();

    // 앱 시간표 (소켓 서버 GET_ROUTES / GET_SCHEDULE)
    public Map<String, String> getCalendarExceptions() throws SQLException {
        return scheduleDao.selectCalendarExceptions();
    }

    public List<ScheduleDAO.RouteRow> getRoutes() throws SQLException {
        return scheduleDao.selectRoutes();
    }

    public ScheduleDAO.Schedule getSchedule(String routeName, String dayCode) throws SQLException {
        return scheduleDao.selectSchedule(routeName, dayCode);
    }

    public List<BoardDAO.NoticeAdminRow> getAllNoticesForAdmin() throws SQLException {
        return boardDao.selectAllNoticesForAdmin();
    }

    public boolean removeNotice(int noticeId) throws SQLException {
        return boardDao.deleteNotice(noticeId);
    }

    public List<BoardDAO.NoticeRow> getSentNotices(int limit) throws SQLException {
        return boardDao.selectSentNotices(limit);
    }

    public List<BoardDAO.PostRow> getPosts(String category, Integer beforeId, int limit) throws SQLException {
        return boardDao.selectPosts(category, beforeId, limit);
    }

    public BoardDAO.PostRow getPost(int postId) throws SQLException {
        return boardDao.selectPost(postId);
    }

    public BoardDAO.PostRow createPost(String category, String title, String content, String authorName, String authorRole)
            throws SQLException {
        return boardDao.insertPost(category, title, content, authorName, authorRole);
    }

    /** 경유지까지 포함한 실제 운행 순서 정거장 (기사 앱의 이전/다음 정거장용) */
    public List<ShuttleDTO.TripStop> getTripPathStops(int dispatchId) throws SQLException {
        return tripDao.selectPathStops(dispatchId);
    }

    public String getTurnaroundStation(int dispatchId) throws SQLException {
        return tripDao.selectTurnaroundStation(dispatchId);
    }

    public Map<String, ShuttleDTO.OperationReport> getReports(LocalDate date) throws SQLException {
        return tripDao.selectReports(date);
    }

    /** 그날 운행 보고 목록 (routeName 이 null 이면 전체) */
    public List<ShuttleDTO.OperationReport> getReportList(LocalDate date, String routeName) throws SQLException {
        return tripDao.selectReportList(date, routeName);
    }

    /**
     * 실시간 표시용 운행 보고 (관리자 실시간 현황·학생 앱).
     * 시간표상 도착 시각 + 30분이 지난 회차는 기사가 [운행 완료]를 안 눌렀어도 빼서 화면을 초기화한다.
     */
    public List<ShuttleDTO.OperationReport> getLiveReportList(LocalDate date, String routeName) throws SQLException {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        List<ShuttleDTO.OperationReport> list = new java.util.ArrayList<>();
        for (ShuttleDTO.OperationReport r : tripDao.selectReportList(date, routeName)) {
            if (!r.isExpired(now)) list.add(r);
        }
        return list;
    }

    /** {@link #getLiveReportList} 를 "회차ID-호차" 키로 */
    public Map<String, ShuttleDTO.OperationReport> getLiveReports(LocalDate date) throws SQLException {
        Map<String, ShuttleDTO.OperationReport> map = new java.util.HashMap<>();
        for (ShuttleDTO.OperationReport r : getLiveReportList(date, null)) map.put(r.dispatchId + "-" + r.vehicleSeq, r);
        return map;
    }

    /** [bus_id, capacity, plate] 또는 null */
    public Object[] getDriverBus(String driverId) throws SQLException {
        return tripDao.selectDriverBus(driverId);
    }

    public ShuttleDTO.OperationReport saveReport(LocalDate date, int dispatchId, int vehicleSeq, String driverId,
                                                 Integer busId, String stationName, int passengers, String status)
            throws SQLException {
        return tripDao.upsertReport(date, dispatchId, vehicleSeq, driverId, busId, stationName, passengers, status);
    }

    /**
     * 신규 배차 등록. 새 배차 ID 를 돌려준다.
     * 담당 기사는 여기서 배정하지 않음: 화면에서 시간 겹침을 먼저 확인한 뒤 {@link #assignDriver} 로 배정.
     */
    public int addScheduleDispatch(
            String dayType, String route, int turnNumber, String dayRule,
            Map<String, String> stationTimeMap,
            boolean allowStudentHall, int busCount, String specialNote) throws SQLException {

        String effectiveDayType = dayType;
        if ("토".equals(dayRule)) effectiveDayType = "토요일";
        else if ("일".equals(dayRule)) effectiveDayType = "일요일";

        String routeName = resolveRouteName(effectiveDayType, route);

        boolean mon = false, tue = false, wed = false, thu = false, fri = false, sat = false, sun = false;
        if ("월~금".equals(dayRule)) {
            mon = tue = wed = thu = fri = true;
            specialNote = syncFridayNote(specialNote, true);
        } else if ("월~목".equals(dayRule)) {
            mon = tue = wed = thu = true;
            specialNote = syncFridayNote(specialNote, false);   // 월~목이면 특이사항에 "금(X)" 표시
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

        checkTimeOrder(stationNames, statuses, times);

        // 같은 노선에 같은 순번이 있으면 앱에서 회차가 섞이므로 막음
        for (ShuttleDTO.ScheduleRow existing : dao.selectSchedulesByRouteName(routeName)) {
            if (existing.turnNumber == turnNumber) {
                throw new IllegalArgumentException("이미 " + turnNumber + "회가 있습니다. 다른 순번을 입력하세요. (비어 있는 다음 순번: "
                        + getNextTurnNumber(effectiveDayType, route) + "회)");
            }
        }

        if (!statuses.contains("SCHEDULED")) {
            throw new IllegalArgumentException("최소 한 개 정거장에는 정시(예: 08:30)를 입력해야 합니다.");
        }
        if (!statuses.isEmpty()
                && "SKIP".equals(statuses.get(0))
                && "SKIP".equals(statuses.get(statuses.size() - 1))) {
            throw new IllegalArgumentException("아산캠퍼스(출발)과 아산캠퍼스(도착)이 모두 X입니다. 등교 또는 하교 중 하나는 운행해야 합니다.");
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

        return dao.insertNewDispatch(
                routeName, turnNumber, mon, tue, wed, thu, fri, sat, sun,
                allowStudentHall, busCount, specialNote,
                stationNames, statuses, times, minOffsets, maxOffsets
        );
    }

    private String getRoutePrefix(String route) {
        if (route == null) return "";
        if (route.contains("천안아산") || route.contains("탕정")) return "천안아산역";
        if (route.contains("온양") || route.contains("아산터미널")) return "온양온천역";
        if (route.contains("천안역")) return "천안역";
        if (route.contains("터미널")) return "천안터미널";
        return route;
    }

    // 주의: "토요일"·"평일"에도 '일' 글자가 들어 있으므로 토/주말/평일을 먼저 판별해야 함
    public String resolveRouteName(String dayType, String route) {
        String suffix = "평일";
        if (dayType != null) {
            if (dayType.contains("토") || dayType.contains("주말")) suffix = "토요일";
            else if (dayType.equals("일") || dayType.contains("일요일")) suffix = "일요일";
        }
        return getRoutePrefix(route) + "_" + suffix;
    }

    // 주말일 경우 토요일 + 일요일 노선명 목록 반환
    private List<String> resolveTargetRouteNames(String dayType, String route) {
        String prefix = getRoutePrefix(route);
        List<String> names = new ArrayList<>();
        if (dayType != null && dayType.contains("주말")) {
            names.add(prefix + "_토요일");
            names.add(prefix + "_일요일");
        } else if (dayType != null && dayType.contains("토")) {
            names.add(prefix + "_토요일");
        } else if (dayType != null && (dayType.equals("일") || dayType.contains("일요일"))) {
            names.add(prefix + "_일요일");
        } else {
            names.add(prefix + "_평일");
        }
        return names;
    }

    public String[] getRoutePaths(String dayType, String route) throws SQLException {
        return dao.selectRoutePaths(resolveRouteName(dayType, route));
    }

    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route) throws SQLException {
        loadScheduleToTable(model, dayType, route, "전체", "전체요일", "순번순");
    }

    public void loadScheduleToTable(DefaultTableModel model, String dayType, String route, String direction) throws SQLException {
        loadScheduleToTable(model, dayType, route, direction, "전체요일", "순번순");
    }

    // 메인 시간표 로드 (주중 + 주말 토/일 통합 + 등교/하교 분리 모두 지원)
    public void loadScheduleToTable(
            DefaultTableModel model, String dayType, String route,
            String direction, String specificDay, String sortBy) throws SQLException {

        model.setRowCount(0);
        String prefix = getRoutePrefix(route);

        if ("온양온천역".equals(prefix) && dayType != null && !dayType.contains("주중")) {
            model.setColumnIdentifiers(new String[]{"운행 안내"});
            model.addRow(new Object[]{"온양온천역/아산터미널 노선은 평일(월~금)에만 운행하며 주말에는 운행하지 않습니다."});
            return;
        }

        List<String> targetRoutes = resolveTargetRouteNames(dayType, route);
        List<ShuttleDTO.ScheduleRow> rows = new ArrayList<>();
        for (String rName : targetRoutes) {
            rows.addAll(dao.selectSchedulesByRouteName(rName));
        }

        if (rows.isEmpty()) {
            model.setColumnIdentifiers(new String[]{"안내"});
            model.addRow(new Object[]{"[" + dayType + " / " + route + "] 조건의 운행 시간표가 DB에 없습니다."});
            return;
        }

        String[] paths = dao.selectRoutePaths(targetRoutes.get(0));
        String toCampusPath = paths[0];
        String fromCampusPath = paths[1];

        // 1. 요일 및 등/하교 방향 필터링
        List<ShuttleDTO.ScheduleRow> filtered = new ArrayList<>();
        for (ShuttleDTO.ScheduleRow r : rows) {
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

            if ("등교".equals(direction)) {
                String arrTime = r.stationTimes.get("아산캠퍼스(도착)");
                if (arrTime == null || "X".equalsIgnoreCase(arrTime)) continue;
            } else if ("하교".equals(direction)) {
                String depTime = r.stationTimes.get("아산캠퍼스(출발)");
                if (depTime == null || "X".equalsIgnoreCase(depTime)) continue;
            }

            filtered.add(r);
        }

        if (filtered.isEmpty()) {
            model.setColumnIdentifiers(new String[]{"안내"});
            model.addRow(new Object[]{"선택한 필터([" + dayType + " / " + route + " / " + direction + " / " + specificDay + "])에 해당하는 배차가 없습니다."});
            return;
        }

        // 2. 정렬 적용 (주말은 토요일 -> 일요일 순서 유지 후 회차/시간 정렬)
        if ("출발시간순".equals(sortBy)) {
            filtered.sort((a, b) -> {
                String tA = "하교".equals(direction) ? a.stationTimes.getOrDefault("아산캠퍼스(출발)", "99:99") : a.getFirstDepartureTime();
                String tB = "하교".equals(direction) ? b.stationTimes.getOrDefault("아산캠퍼스(출발)", "99:99") : b.getFirstDepartureTime();
                int cmp = tA.compareTo(tB);
                return cmp != 0 ? cmp : Integer.compare(a.turnNumber, b.turnNumber);
            });
        } else if ("요일별".equals(sortBy)) {
            filtered.sort((a, b) -> {
                int cmp = Integer.compare(a.getDaySortRank(), b.getDaySortRank());
                if (cmp != 0) return cmp;
                return a.getFirstDepartureTime().compareTo(b.getFirstDepartureTime());
            });
        } else {
            filtered.sort((a, b) -> {
                int dayCmp = Integer.compare(a.getDaySortRank(), b.getDaySortRank());
                if (dayCmp != 0) return dayCmp;
                int turnCmp = Integer.compare(a.turnNumber, b.turnNumber);
                return turnCmp != 0 ? turnCmp : Integer.compare(a.dispatchId, b.dispatchId);
            });
        }

        List<String> allStationCols = new ArrayList<>(rows.get(0).stationTimes.keySet());

        // 3. [등교] 선택 시 테이블 출력
        if ("등교".equals(direction)) {
            List<String> toStationCols = new ArrayList<>();
            for (String st : allStationCols) {
                if (!"아산캠퍼스(출발)".equals(st)) {
                    toStationCols.add(st);
                }
            }

            List<String> headers = new ArrayList<>();
            headers.add("ID");
            headers.add("운행요일");
            headers.add("순번");
            headers.add("등교 운행노선");
            headers.addAll(toStationCols);
            headers.add("운행대수");
            headers.add("담당 기사 (전담차량)");
            headers.add("특이사항");
            model.setColumnIdentifiers(headers.toArray());

            for (ShuttleDTO.ScheduleRow r : filtered) {
                List<Object> rowData = new ArrayList<>();
                rowData.add(r.dispatchId);
                rowData.add(r.dayInfo);
                rowData.add(r.turnNumber + "회");
                rowData.add(toCampusPath);
                for (String st : toStationCols) {
                    rowData.add(r.stationTimes.getOrDefault(st, "X"));
                }
                rowData.add(r.busCount + "대");
                rowData.add(r.driverName);
                rowData.add(r.specialNote != null ? r.specialNote : "");
                model.addRow(rowData.toArray());
            }
            return;
        }

        // 4. [하교] 선택 시 테이블 출력
        if ("하교".equals(direction)) {
            model.setColumnIdentifiers(new String[]{
                    "ID", "운행요일", "순번", "하교 운행노선", "아산캠퍼스(출발)",
                    "학생회관승차", "운행대수", "담당 기사 (전담차량)", "특이사항"
            });

            for (ShuttleDTO.ScheduleRow r : filtered) {
                model.addRow(new Object[]{
                        r.dispatchId,
                        r.dayInfo,
                        r.turnNumber + "회",
                        fromCampusPath,
                        r.stationTimes.getOrDefault("아산캠퍼스(출발)", "X"),
                        r.allowStudentHall ? "가능(적색)" : "불가",
                        r.busCount + "대",
                        r.driverName,
                        r.specialNote != null ? r.specialNote : ""
                });
            }
            return;
        }

        // 5. [전체] 선택 시 테이블 출력
        List<String> headers = new ArrayList<>();
        headers.add("ID");
        headers.add("운행요일");
        headers.add("순번");
        headers.addAll(allStationCols);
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
            for (String st : allStationCols) {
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
        String fourthCol = model.getColumnName(3);
        if ("등교 운행노선".equals(fourthCol) || "하교 운행노선".equals(fourthCol)) {
            throw new IllegalStateException("등교/하교 필터 보기 상태에서는 셀 직접 수정 저장이 제한됩니다. [전체] 탭에서 수정 후 저장해 주세요.");
        }

        // 1차: 전체 셀 검증 (중간에 잘못된 셀이 있으면 아무것도 저장하지 않음)
        Map<Integer, Boolean> wasFriday = new HashMap<>();
        for (int r = 0; r < model.getRowCount(); r++) {
            String turn = String.valueOf(model.getValueAt(r, 2));
            int dispatchId = Integer.parseInt(model.getValueAt(r, 0).toString());

            // 운행요일: 평일 회차는 "월~금"/"월~목"만, 주말 회차는 바꿀 수 없음
            Set<String> days = tripDao.selectDispatchDays(dispatchId);
            String dayInfo = String.valueOf(model.getValueAt(r, 1)).trim();
            if (days.contains("SAT") || days.contains("SUN")) {
                String original = days.contains("SAT") ? "토" : "일";
                if (!original.equals(dayInfo)) {
                    throw new IllegalArgumentException(turn + " [운행요일] 주말 회차의 요일은 바꿀 수 없습니다. (" + original + ")");
                }
            } else if (!"월~금".equals(dayInfo) && !"월~목".equals(dayInfo)) {
                throw new IllegalArgumentException(turn + " [운행요일] \"월~금\" 또는 \"월~목\" 으로 입력하세요. 입력값: " + dayInfo);
            }
            wasFriday.put(dispatchId, days.contains("FRI"));

            List<String> names = new ArrayList<>(), statuses = new ArrayList<>(), times = new ArrayList<>();
            for (int c = 3; c <= colCount - 5; c++) {
                try {
                    ParsedTime pt = parseCellInput(String.valueOf(model.getValueAt(r, c)));
                    names.add(model.getColumnName(c));
                    statuses.add(pt.status);
                    times.add(pt.timeStr);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(turn + " [" + model.getColumnName(c) + "] " + e.getMessage());
                }
            }
            try {
                checkTimeOrder(names, statuses, times);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(turn + " " + e.getMessage());
            }
        }

        // 2차: 실제 저장
        for (int r = 0; r < model.getRowCount(); r++) {
            int dispatchId = Integer.parseInt(model.getValueAt(r, 0).toString());
            String dayInfo = model.getValueAt(r, 1).toString();
            boolean fri = dayInfo.contains("금");

            String studentHallStr = model.getValueAt(r, colCount - 4).toString();
            boolean allowStudentHall = studentHallStr.contains("가능") || "true".equalsIgnoreCase(studentHallStr);

            String busCountStr = model.getValueAt(r, colCount - 3).toString().replaceAll("[^0-9]", "");
            int busCount = busCountStr.isEmpty() ? 1 : Math.max(1, Integer.parseInt(busCountStr));

            boolean weekend = dayInfo.equals("토") || dayInfo.equals("일");
            String note = model.getValueAt(r, colCount - 1).toString();
            if (!weekend) note = syncFridayNote(note, fri);   // 월~목 ↔ 월~금 에 맞춰 "금(X)" 표시 정리

            dao.updateDispatchMeta(dispatchId, fri, allowStudentHall, busCount, note);
            // 금요일 운행이 바뀌면 담당 기사의 운행 요일(active_days)도 함께 맞춤
            if (!weekend && wasFriday.get(dispatchId) != fri) dao.updateFridayActiveDays(dispatchId, fri);

            Boolean hasCampusDep = null, hasCampusArr = null;
            for (int c = 3; c <= colCount - 5; c++) {
                String stationName = model.getColumnName(c);
                ParsedTime pt = parseCellInput(model.getValueAt(r, c).toString());
                dao.updateTimetableCell(dispatchId, stationName, pt.status, pt.timeStr, pt.minOff, pt.maxOff);
                if ("아산캠퍼스(출발)".equals(stationName)) hasCampusDep = !"SKIP".equals(pt.status);
                if ("아산캠퍼스(도착)".equals(stationName)) hasCampusArr = !"SKIP".equals(pt.status);
            }
            if (hasCampusDep != null && hasCampusArr != null) {
                String dirType = "ROUND_TRIP";
                if (!hasCampusDep && hasCampusArr) dirType = "TO_CAMPUS";
                else if (hasCampusDep && !hasCampusArr) dirType = "FROM_CAMPUS";
                dao.updateDirectionType(dispatchId, dirType);
            }
        }
    }

    public void deleteScheduleRow(int dispatchId) throws SQLException {
        dao.deleteDispatch(dispatchId);
    }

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

        if (driverId == null || driverId.trim().isEmpty()) throw new IllegalArgumentException("기사 ID를 입력하세요.");
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("기사 성함을 입력하세요.");
        if (phone == null || phone.trim().isEmpty()) throw new IllegalArgumentException("기사 연락처를 입력하세요.");
        if (plateNumber == null || plateNumber.trim().isEmpty()) throw new IllegalArgumentException("전담 차량번호를 입력하세요.");
        if (capacity <= 0) throw new IllegalArgumentException("좌석 정원은 1명 이상이어야 합니다.");

        String pw = (password == null || password.trim().isEmpty()) ? "1234" : password.trim();
        ShuttleDTO.DriverInfo driver = new ShuttleDTO.DriverInfo(
                driverId.trim(), pw, name.trim(), phone.trim()
        );
        validatePhone(driver.phone);
        validatePlate(plateNumber.trim());
        if (driver.driverId.length() > 30) throw new IllegalArgumentException("기사 ID는 30자 이내로 입력하세요.");
        if (driver.name.length() > 50) throw new IllegalArgumentException("기사 성함은 50자 이내로 입력하세요.");
        if (driver.phone.length() > 20) throw new IllegalArgumentException("연락처는 20자 이내로 입력하세요.");
        if (plateNumber.trim().length() > 20) throw new IllegalArgumentException("차량번호는 20자 이내로 입력하세요.");

        try {
            dao.insertDriverWithBus(driver, plateNumber.trim(), capacity);
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException("이미 등록된 기사 ID 또는 차량번호입니다. (" + driver.driverId + " / " + plateNumber.trim() + ")");
        }
    }

    /** 연락처: 010-1234-5678, 01012345678, 041-530-1234 처럼 0으로 시작하는 전화번호 */
    static void validatePhone(String phone) {
        if (phone == null || !phone.trim().matches("0\\d{1,2}-?\\d{3,4}-?\\d{4}")) {
            throw new IllegalArgumentException("연락처 형식이 올바르지 않습니다. (예: 010-1234-5678) 입력값: " + phone);
        }
    }

    /** 차량번호: 충남70자1001, 70자1001, 123가4567 (지역명은 생략 가능) */
    static void validatePlate(String plate) {
        if (plate == null || !plate.trim().matches("([가-힣]{2})?\\d{2,3}[가-힣]\\d{4}")) {
            throw new IllegalArgumentException("차량번호 형식이 올바르지 않습니다. (예: 충남70자1001) 입력값: " + plate);
        }
    }

    /**
     * 기사 정보·전담 버스 수정. newPassword 가 비어 있으면 비밀번호는 그대로.
     * 비밀번호를 바꿨으면 true (호출한 쪽에서 로그인 중인 기사를 로그아웃시킴)
     */
    public boolean updateDriverAndBus(String driverId, String name, String phone, String newPassword,
                                      String plateNumber, int capacity) throws SQLException {
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("기사 성함을 입력하세요.");
        if (name.trim().length() > 50) throw new IllegalArgumentException("기사 성함은 50자 이내로 입력하세요.");
        validatePhone(phone);
        validatePlate(plateNumber);
        if (capacity <= 0) throw new IllegalArgumentException("좌석 정원은 1명 이상이어야 합니다.");
        String pw = newPassword == null || newPassword.trim().isEmpty() ? null : newPassword.trim();
        if (pw != null && pw.length() < 4) throw new IllegalArgumentException("새 비밀번호는 4자 이상 입력하세요.");
        try {
            dao.updateDriverWithBus(driverId, name.trim(), phone.trim(), pw, plateNumber.trim(), capacity);
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException("이미 다른 기사가 쓰는 차량번호입니다: " + plateNumber.trim());
        }
        return pw != null;
    }

    public void removeDriverAndBus(String driverId) throws SQLException {
        if (driverId == null || driverId.trim().isEmpty()) {
            throw new IllegalArgumentException("삭제할 기사 ID가 유효하지 않습니다.");
        }
        dao.deleteDriverWithBus(driverId.trim());
    }

    public List<ShuttleDTO.PostInfo> loadPostsToTable(DefaultTableModel model) throws SQLException {
        model.setRowCount(0);
        List<ShuttleDTO.PostInfo> posts = dao.selectAllPosts();
        for (ShuttleDTO.PostInfo p : posts) {
            model.addRow(new Object[]{p.postId, toCategoryLabel(p.category), p.title, p.authorName, p.createdAt});
        }
        return posts;
    }

    public static String toCategoryLabel(String category) {
        if (category == null) return "기타";
        return switch (category) {
            case "INQUIRY" -> "문의";
            case "LOST_ITEM" -> "분실물";
            default -> "기타";
        };
    }

    public void removePost(int postId) throws SQLException {
        dao.deletePost(postId);
    }

    /** 공지 등록. 새 공지 번호 반환 (즉시 공지면 호출한 쪽이 앱에 NOTICE_PUSH 를 보냄) */
    public int sendOrScheduleNotice(String title, String content, boolean isScheduled, String timeHHmm) throws SQLException {
        return sendOrScheduleNotice(title, content, isScheduled, timeHHmm, false);
    }

    /** pinned = 중요 공지로 앱 공지 목록 맨 위에 고정 */
    public int sendOrScheduleNotice(String title, String content, boolean isScheduled, String timeHHmm,
                                    boolean pinned) throws SQLException {
        if (title == null || title.trim().isEmpty() || content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("공지 제목과 내용을 모두 입력하세요.");
        }
        if (title.trim().length() > 200) {
            throw new IllegalArgumentException("공지 제목은 200자 이내로 입력하세요.");
        }
        String time = null;
        if (isScheduled) {
            time = (timeHHmm == null) ? "" : timeHHmm.trim();
            if (time.matches("\\d:\\d{2}")) time = "0" + time;
            boolean valid = time.matches("\\d{2}:\\d{2}");
            if (valid) {
                try {
                    LocalTime.parse(time);
                } catch (DateTimeParseException e) {
                    valid = false;
                }
            }
            if (!valid) throw new IllegalArgumentException("예약 발송 시간을 HH:mm 형식(00:00~23:59)으로 입력하세요. 입력값: " + timeHHmm);
        }
        return dao.insertNotice(title.trim(), content.trim(), isScheduled, time, pinned);
    }

    /** 공지 상단 고정/해제. 바꿨으면 true */
    public boolean setNoticePinned(int noticeId, boolean pinned) throws SQLException {
        return boardDao.updateNoticePinned(noticeId, pinned);
    }

    public BoardDAO.NoticeRow getNotice(int noticeId) throws SQLException {
        return boardDao.selectNotice(noticeId);
    }

    /** 예약 시각이 된(지난) 미발송 예약 공지를 발송 처리하고 그 공지들을 돌려줌 */
    public List<BoardDAO.NoticeRow> releaseDueNotices() throws SQLException {
        return boardDao.releaseDueNotices();
    }
}