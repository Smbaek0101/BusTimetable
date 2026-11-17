import java.util.LinkedHashMap;
import java.util.Map;

public class ShuttleDTO {

    // 1. 시간표 1개 회차(Row) 정보 (전체 통합 보기용)
    public static class ScheduleRow {
        public int dispatchId;
        public String dayInfo;           // 예: "월~금", "월~목", "토", "일"
        public String directionType;     // TO_CAMPUS, FROM_CAMPUS, ROUND_TRIP
        public boolean mon, tue, wed, thu, fri, sat, sun;
        public int turnNumber;           // 순번 (1, 2, 3...)
        public Map<String, String> stationTimes = new LinkedHashMap<>();
        public String driverName;        // 담당 기사명 (전담 차량번호 포함)
        public boolean allowStudentHall; // 학생회관 승차 가능 여부
        public int busCount;             // 운행 대수
        public String specialNote;       // 운행 특이사항

        public String getFirstDepartureTime() {
            for (String val : stationTimes.values()) {
                if (val != null && val.matches("\\d{2}:\\d{2}")) {
                    return val;
                }
            }
            return "99:99";
        }

        public int getDaySortRank() {
            if (mon && tue && wed && thu && !fri) return 1;
            if (mon && tue && wed && thu && fri) return 2;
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

    // 2. [신규] 등교 / 하교 분리 시간표 1행 정보
    public static class DirectionScheduleRow {
        public int dispatchId;
        public String dayInfo;
        public int turnNumber;
        public String directionLabel;    // "등교" 또는 "하교"
        public String departurePoint;    // 출발지
        public String departureTime;     // 출발 시각
        public String viaInfo;           // 경유/소요 정보
        public String arrivalPoint;      // 도착지
        public String arrivalTime;       // 도착 시각
        public boolean allowStudentHall; // 학생회관 승차 가능 여부
        public int busCount;             // 운행 대수
        public String assignedInfo;      // 담당 기사(전담 차량)
        public String specialNote;       // 특이사항
    }

    // 3. 버스기사 정보
    public static class DriverInfo {
        public String driverId;
        public String password;
        public String name;
        public String phone;

        public DriverInfo(String driverId, String password, String name, String phone) {
            this.driverId = driverId;
            this.password = password;
            this.name = name;
            this.phone = phone;
        }
    }

    // 4. 버스 차량 정보
    public static class BusInfo {
        public int busId;
        public String plateNumber;
        public int capacity;
        public String driverId;

        public BusInfo(int busId, String plateNumber, int capacity) {
            this.busId = busId;
            this.plateNumber = plateNumber;
            this.capacity = capacity;
        }
    }

    // 5. 버스기사 + 전담 버스 1:1 통합 정보
    public static class DriverBusInfo {
        public String driverId;
        public String password;
        public String name;
        public String phone;
        public int busId;
        public String plateNumber;
        public int capacity;

        public DriverBusInfo(String driverId, String password, String name, String phone,
                             int busId, String plateNumber, int capacity) {
            this.driverId = driverId;
            this.password = password;
            this.name = name;
            this.phone = phone;
            this.busId = busId;
            this.plateNumber = plateNumber;
            this.capacity = capacity;
        }
    }

    // 6. 게시글 정보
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

    // 7. 공지사항 정보
    public static class NoticeInfo {
        public int noticeId;
        public String title;
        public String content;
        public boolean isScheduled;
        public String scheduledTime;
        public boolean isSent;
    }
}