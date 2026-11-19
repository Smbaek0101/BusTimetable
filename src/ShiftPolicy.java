import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 기사 로그인 허용 시간: 오늘 맡은 운행마다 [출발 - 30분, 도착 + 30분].
 * 구간이 겹치거나 맞닿으면 하나로 합친다. 운행 사이 간격이 길면 그 사이에는 로그인할 수 없다.
 * 운행 목록은 기본 담당 + 관리자 임시 배정을 반영한 실제 배정(DriverTripDAO.selectEffectiveTrips) 기준.
 */
public final class ShiftPolicy {

    public static final int MARGIN_MINUTES = 30;

    public static final class Result {
        public boolean allowed;
        public String until;          // 허용 중이면 이번 구간이 끝나는 시각 HH:mm
        public String nextFrom;       // 허용 밖이면 다음 로그인 가능 시각 HH:mm (없으면 null)
        public String message;        // 허용 밖일 때 기사에게 보여줄 안내
    }

    private ShiftPolicy() {
    }

    public static Result check(ShuttleAdminService service, String driverId, LocalDateTime now) throws SQLException {
        LocalDate date = now.toLocalDate();
        List<ShuttleDTO.AssignedTrip> trips = service.getEffectiveTrips(driverId, service.getServiceDay(date));

        // 운행별 허용 구간 [시작-30, 끝+30] (분 단위) + 그 구간의 첫 운행 이름
        List<int[]> windows = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<int[]> raw = new ArrayList<>();
        for (int i = 0; i < trips.size(); i++) {
            ShuttleDTO.AssignedTrip t = trips.get(i);
            if (t.startTime == null || t.endTime == null) continue;
            raw.add(new int[]{DriverTripDAO.toMinutes(t.startTime) - MARGIN_MINUTES,
                    DriverTripDAO.toMinutes(t.endTime) + MARGIN_MINUTES, i});
        }
        raw.sort(Comparator.comparingInt(a -> a[0]));
        for (int[] w : raw) {
            int[] last = windows.isEmpty() ? null : windows.get(windows.size() - 1);
            if (last != null && w[0] <= last[1]) {
                last[1] = Math.max(last[1], w[1]);
            } else {
                windows.add(new int[]{w[0], w[1]});
                ShuttleDTO.AssignedTrip t = trips.get(w[2]);
                String line = t.routeName.contains("_") ? t.routeName.substring(0, t.routeName.indexOf('_')) : t.routeName;
                labels.add(line + " " + t.turnNumber + "회 " + t.startTime);
            }
        }

        Result r = new Result();
        int nowMin = now.getHour() * 60 + now.getMinute();
        for (int i = 0; i < windows.size(); i++) {
            int[] w = windows.get(i);
            if (nowMin >= w[0] && nowMin <= w[1]) {
                r.allowed = true;
                r.until = hhmm(w[1]);
                return r;
            }
            if (w[0] > nowMin && r.nextFrom == null) {
                r.nextFrom = hhmm(w[0]);
                r.message = "지금은 운행 시간이 아닙니다. 다음 운행 " + labels.get(i) + " (" + r.nextFrom + "부터 로그인할 수 있습니다)";
            }
        }
        if (r.message == null) {
            r.message = windows.isEmpty() ? "오늘 배정된 운행이 없어 로그인할 수 없습니다."
                    : "오늘 운행이 모두 끝나 로그인할 수 없습니다.";
        }
        return r;
    }

    private static String hhmm(int minutes) {
        int m = Math.max(0, Math.min(minutes, 23 * 60 + 59));
        return String.format("%02d:%02d", m / 60, m % 60);
    }
}
