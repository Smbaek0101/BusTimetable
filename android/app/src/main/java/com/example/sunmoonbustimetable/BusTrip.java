package com.example.sunmoonbustimetable;

import android.content.Context;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BusTrip {
    // 회차 키 형식: "weekday-3-in", "6-1-out" → 순번 3, in = 등교(캠퍼스 도착), out = 하교(캠퍼스 출발)
    private static final Pattern KEY_PATTERN = Pattern.compile("-(\\d+)-(in|out)$");

    /** 기사 보고 기준 이 구간의 상태 (보고가 없거나 오래되면 NONE) */
    enum Live {
        NONE,       // 보고 없음 (운행 전이거나 기사 앱 미사용)
        WAITING,    // 버스가 아직 이 구간 출발지에 오지 않음 (앞 구간 운행 중) → 늦어도 아직 탈 수 있음
        RUNNING,    // 이 구간을 달리는 중 (recentStopIndex = 최근 도착 정거장)
        DONE        // 이 구간 운행 끝 (종점 도착 또는 운행 완료)
    }

    final String id;
    final long departureAt;
    final List<String> stops;
    final String vehicleName;
    final Integer capacity;          // 기사 보고 차량 정원 (이 구간을 달리는 중일 때만)
    final Integer passengerCount;
    final int recentStopIndex;
    final int turn;              // 시간표 순번 (알 수 없으면 Integer.MAX_VALUE → 정렬 시 맨 뒤)
    final boolean toCampus;      // true = 등교, false = 하교

    // 서버 시간표에서만 채움 (예비 시간표는 null / NONE)
    final List<String> stopTimes;    // 정류장별 예정 시각 문구 (예: "08:30", "08:20~08:25 예상")
    final Integer plannedCapacity;   // 기본 담당 차량 정원 (운행 전 표시용)
    final Live live;
    // 회차 안내 (예: "학생회관 승차 가능", "중간노선 전용"). 없으면 빈 목록
    final List<String> tags;

    // 서버 시간표의 회차 번호 (기사 앱에서 이 운행을 바로 고를 때 씀, 예비 시간표면 null)
    Integer dispatchId;
    // 시간표상 도착 시각 (모르면 출발 시각). 지난 운행은 이 시각 기준으로 접음
    long arrivalAt;
    // 기사가 마지막으로 보고한 버스 위치·시각 (실시간 정보가 있을 때만, 예: "천안역(출발)", "09:12")
    String liveStation;
    String liveTime;

    BusTrip(String id, long departureAt, List<String> stops, String vehicleName,
            Integer capacity, Integer passengerCount, int recentStopIndex) {
        this(id, departureAt, stops, vehicleName, capacity, passengerCount, recentStopIndex,
                null, null, Live.NONE, null);
    }

    BusTrip(String id, long departureAt, List<String> stops, String vehicleName,
            Integer capacity, Integer passengerCount, int recentStopIndex,
            List<String> stopTimes, Integer plannedCapacity, Live live, List<String> tags) {
        this.id = id;
        this.departureAt = departureAt;
        this.stops = Collections.unmodifiableList(stops);
        this.vehicleName = vehicleName;
        this.capacity = capacity;
        this.passengerCount = passengerCount;
        this.recentStopIndex = recentStopIndex >= 0 && recentStopIndex < stops.size()
                ? recentStopIndex : -1;
        this.stopTimes = stopTimes == null ? null : Collections.unmodifiableList(stopTimes);
        this.plannedCapacity = plannedCapacity;
        this.live = live == null ? Live.NONE : live;
        this.tags = tags == null ? Collections.emptyList() : Collections.unmodifiableList(tags);
        this.arrivalAt = departureAt;

        Matcher m = KEY_PATTERN.matcher(id);
        if (m.find()) {
            this.turn = Integer.parseInt(m.group(1));
            this.toCampus = "in".equals(m.group(2));
        } else {
            // 키 형식이 다르면 종점이 캠퍼스인지로 방향 판단
            this.turn = Integer.MAX_VALUE;
            this.toCampus = stops.get(stops.size() - 1).contains("캠퍼스");
        }
    }

    /** 안내 문구를 한 줄로 (없으면 null) */
    String tagText() {
        return tags.isEmpty() ? null : String.join(" · ", tags);
    }

    String origin() {
        return stops.get(0);
    }

    String destination() {
        return stops.get(stops.size() - 1);
    }

    Integer remainingSeats() {
        if (capacity == null || passengerCount == null || capacity <= 0 || passengerCount < 0) {
            return null;
        }
        return Math.max(0, capacity - passengerCount);
    }

    /**
     * 출발지에서 아직 탈 수 있는 버스인지: 예정 시각 전이거나,
     * 예정 시각이 지났어도 기사 보고상 버스가 아직 출발지에 오지 않았거나(지연) 출발지에 서 있음.
     */
    boolean isStillComing(long now) {
        if (departureAt >= now) return true;
        return live == Live.WAITING || (live == Live.RUNNING && recentStopIndex == 0);
    }

    /** 예정 시각은 지났지만 아직 출발지를 떠나지 않은 버스 */
    /**
     * 지난 운행: 도착 시각이 지났고 기사 보고상 아직 달리는 중도 아님, 또는 기사가 이 구간을 끝냄.
     * (출발했지만 아직 도착 전인 버스는 목록에 남겨 위치를 볼 수 있게 함)
     */
    boolean isFinished(long now) {
        if (live == Live.DONE) return true;
        if (live == Live.RUNNING || live == Live.WAITING) return false;
        return arrivalAt < now;
    }

    /**
     * 출발지는 떠났지만 아직 도착 전인 운행 (중간 정류장에서 기다리는 학생이 볼 버스).
     * 목록에서 흐리게 하지 않고 "운행 중"으로 보여 줌
     */
    boolean isOnTheWay(long now) {
        return departureAt < now && !isStillComing(now) && !isFinished(now);
    }

    /** 버스 현재 위치 한 줄 (실시간 정보가 없거나 운행이 끝났으면 null) */
    String liveText(Context context) {
        if (liveStation == null || liveStation.isEmpty()) return null;
        String station = liveStation.replace("(출발)", "").replace("(도착)", "").trim();
        String time = liveTime == null ? "" : liveTime;
        if (live == Live.RUNNING) return context.getString(R.string.bus_live_location, station, time);
        if (live == Live.WAITING) return context.getString(R.string.bus_live_waiting, station, time);
        return null;
    }

    boolean isDelayed(long now) {
        return departureAt < now && isStillComing(now);
    }
}
