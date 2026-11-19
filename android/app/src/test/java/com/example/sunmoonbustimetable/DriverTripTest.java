package com.example.sunmoonbustimetable;

import org.junit.Test;

import static org.junit.Assert.*;

public class DriverTripTest {
    private DriverActivity.Trip roundTrip() {
        DriverActivity.Trip trip = new DriverActivity.Trip();
        String[] stations = {"아산캠퍼스(출발)", "천안아산역(출발)", "천안아산역(출발)", "아산캠퍼스(도착)"};
        String[] legs = {"FROM_CAMPUS", "FROM_CAMPUS", "TO_CAMPUS", "TO_CAMPUS"};
        for (int i = 0; i < stations.length; i++) {
            trip.stops.add(stations[i]);
            trip.legs.add(legs[i]);
        }
        return trip;
    }

    @Test
    public void changingPassengersKeepsUnknownTurnaroundLeg() {
        DriverActivity.Trip trip = roundTrip();
        trip.restoreStop("천안아산역(출발)", null);
        trip.passengers++;
        assertEquals("천안아산역(출발)", trip.station());
        assertNull(trip.leg());
    }

    @Test
    public void eitherTurnaroundStageCanBeSelectedExplicitly() {
        DriverActivity.Trip trip = roundTrip();
        trip.restoreStop("천안아산역(출발)", null);
        assertTrue(trip.moveStop(-1));
        assertEquals("FROM_CAMPUS", trip.leg());
        assertTrue(trip.moveStop(1));
        assertEquals("천안아산역(출발)", trip.station());
        assertEquals("TO_CAMPUS", trip.leg());

        trip.restoreStop("천안아산역(출발)", null);
        assertTrue(trip.moveStop(1));
        assertEquals("천안아산역(출발)", trip.station());
        assertEquals("TO_CAMPUS", trip.leg());
    }

    @Test
    public void knownLegAndUnambiguousStationsAreRestored() {
        DriverActivity.Trip trip = roundTrip();
        trip.restoreStop("천안아산역(출발)", "TO_CAMPUS");
        assertEquals("TO_CAMPUS", trip.leg());
        assertTrue(trip.moveStop(1));
        assertEquals("아산캠퍼스(도착)", trip.station());
        assertFalse(trip.moveStop(1));

        trip.restoreStop("아산캠퍼스(출발)", null);
        assertEquals("FROM_CAMPUS", trip.leg());
        assertFalse(trip.moveStop(-1));
    }

    @Test
    public void missingStationStaysUnknownUntilFirstStopIsSelected() {
        DriverActivity.Trip trip = roundTrip();
        trip.restoreStop(null, null);
        assertNull(trip.station());
        assertNull(trip.leg());
        assertTrue(trip.moveStop(1));
        assertEquals("아산캠퍼스(출발)", trip.station());
    }
}
