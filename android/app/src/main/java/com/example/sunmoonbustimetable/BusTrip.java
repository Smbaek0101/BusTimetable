package com.example.sunmoonbustimetable;

import java.util.Collections;
import java.util.List;

final class BusTrip {
    final String id;
    final long departureAt;
    final List<String> stops;
    final String vehicleName;
    final Integer capacity;
    final Integer passengerCount;
    final int recentStopIndex;

    BusTrip(String id, long departureAt, List<String> stops, String vehicleName,
            Integer capacity, Integer passengerCount, int recentStopIndex) {
        this.id = id;
        this.departureAt = departureAt;
        this.stops = Collections.unmodifiableList(stops);
        this.vehicleName = vehicleName;
        this.capacity = capacity;
        this.passengerCount = passengerCount;
        this.recentStopIndex = recentStopIndex >= 0 && recentStopIndex < stops.size()
                ? recentStopIndex : -1;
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
