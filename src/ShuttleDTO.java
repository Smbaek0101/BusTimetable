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
        public String driverName;        // 담당 기사명 (2대 운행 시 "김철수 외 1명")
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

    // 2. 버스기사 정보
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

    // 3. 버스 차량 정보
    public static class BusInfo {
        public int busId;
        public String plateNumber;
        public int capacity;

        public BusInfo(int busId, String plateNumber, int capacity) {
            this.busId = busId;
            this.plateNumber = plateNumber;
            this.capacity = capacity;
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