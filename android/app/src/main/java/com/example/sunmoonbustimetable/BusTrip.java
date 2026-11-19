package com.example.sunmoonbustimetable;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BusTrip {
    // 회차 키 형식: "weekday-3-in", "6-1-out" → 순번 3, in = 등교(캠퍼스 도착), out = 하교(캠퍼스 출발)
    private static final Pattern KEY_PATTERN = Pattern.compile("-(\\d+)-(in|out)$");

    final String id;
    final long departureAt;
    final List<String> stops;
    final String vehicleName;
    final Integer capacity;
    final Integer passengerCount;
    final int recentStopIndex;
    final int turn;              // 시간표 순번 (알 수 없으면 Integer.MAX_VALUE → 정렬 시 맨 뒤)
    final int vehicleSeq;
    final String reportedStation;
    final String reportedAt;
    final boolean toCampus;      // true = 등교, false = 하교

    BusTrip(String id, long departureAt, List<String> stops, String vehicleName,
            Integer capacity, Integer passengerCount, int recentStopIndex) {
        this(id, departureAt, stops, vehicleName, capacity, passengerCount, recentStopIndex, 0, "", "");
    }

    BusTrip(String id, long departureAt, List<String> stops, String vehicleName,
            Integer capacity, Integer passengerCount, int recentStopIndex,
            int vehicleSeq, String reportedStation, String reportedAt) {
        this.vehicleSeq = vehicleSeq;
        this.reportedStation = reportedStation;
        this.reportedAt = reportedAt;
        this.id = id;
        this.departureAt = departureAt;
        this.stops = Collections.unmodifiableList(stops);
        this.vehicleName = vehicleName;
        this.capacity = capacity;
        this.passengerCount = passengerCount;
        this.recentStopIndex = recentStopIndex >= 0 && recentStopIndex < stops.size()
                ? recentStopIndex : -1;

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
}
