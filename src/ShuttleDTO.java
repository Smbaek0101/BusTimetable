import java.util.LinkedHashMap;
import java.util.Map;

public class ShuttleDTO {

    // 1. 시간표 1개 회차(Row) 정보
    public static class ScheduleRow {
        public int dispatchId;
        public String dayInfo;           // 예: "월~금", "월~목", "토", "일"
        public boolean mon, tue, wed, thu, fri, sat, sun; // 요일별 운행 여부
        public int turnNumber;           // 순번 (1, 2, 3...)
        public Map<String, String> stationTimes = new LinkedHashMap<>(); // 정거장명 -> "08:05" / "5~10분" / "경유" / "X"
        public String primaryDriverId;   // 1호차 담당 기사 ID (수정 팝업 초기값 선택용)
        public String driverName;        // 담당 기사명 및 차량번호 표시
        public boolean allowStudentHall; // 학생회관 승차 가능 여부 (빨간색 표시)
        public int busCount;             // 운행 대수 (노란색 표시: 1 또는 2)
        public String specialNote;       // 운행 특이사항

        // 가장 빠른 출발 시각("HH:mm") 추출 (출발 시간순 정렬용)
        public String getFirstDepartureTime() {
            for (String val : stationTimes.values()) {
                if (val != null && val.matches("\\d{2}:\\d{2}")) {
                    return val;
                }
            }
            return "99:99";
        }

        // 요일별 정렬 우선순위 반환 (월~목 -> 월~금 -> 개별요일 -> 토 -> 일)
        public int getDaySortRank() {
            if (mon && tue && wed && thu && !fri) return 1; // 월~목 (금X)
            if (mon && tue && wed && thu && fri) return 2;  // 월~금
            if (mon) return 3;
            if (tue) return 4;
            if (wed) return 5;
            if (thu) return 6;
            if (fri) return 7;
            if (sat) return 8;
            if (sun) return 9;
            return 10;
        }
    }

    // 2. 버스기사 정보 (1:1 연결된 차량번호 포함)
    public static class DriverInfo {
        public String driverId;
        public String password;
        public String name;
        public String phone;
        public String assignedPlateNumber; // 1:1 연결된 차량번호 (미연결 시 null)

        public DriverInfo(String driverId, String password, String name, String phone) {
            this(driverId, password, name, phone, null);
        }

        public DriverInfo(String driverId, String password, String name, String phone, String assignedPlateNumber) {
            this.driverId = driverId;
            this.password = password;
            this.name = name;
            this.phone = phone;
            this.assignedPlateNumber = assignedPlateNumber;
        }
    }

    // 3. 버스 차량 정보 (1:1 연결된 전담 기사 정보 포함)
    public static class BusInfo {
        public int busId;
        public String plateNumber;
        public int capacity;
        public String driverId;   // 전담 기사 ID (미배정 시 null)
        public String driverName; // 전담 기사 성함 (미배정 시 null)

        public BusInfo(int busId, String plateNumber, int capacity, String driverId, String driverName) {
            this.busId = busId;
            this.plateNumber = plateNumber;
            this.capacity = capacity;
            this.driverId = driverId;
            this.driverName = driverName;
        }
    }

    // 4. 게시글 정보
    public static class PostInfo {
        public int postId;
        public String category;
        public String title;
        public String content;
        public String authorName;
        public String createdAt;

        public PostInfo(int postId, String category, String title, String content, String authorName, String createdAt) {
            this.postId = postId;
            this.category = category;
            this.title = title;
            this.content = content;
            this.authorName = authorName;
            this.createdAt = createdAt;
        }
    }

    // 5. 공지사항 정보
    public static class NoticeInfo {
        public int noticeId;
        public String title;
        public String content;
        public boolean isScheduled;
        public String scheduledTime;
        public boolean isSent;
    }
}