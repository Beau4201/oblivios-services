// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SunPositionTest {
    private static final double UTRECHT_LAT = 52.09;
    private static final double UTRECHT_LON = 5.12;

    @Test
    void noonInJuneIsHigh() {
        // the culmination is 90 - 52.09 + 23.44 = 61.35 degrees
        double altitude = SunPosition.altitude(UTRECHT_LAT, UTRECHT_LON, Instant.parse("2026-06-21T11:40:00Z"));
        assertTrue(altitude > 60 && altitude < 62, "altitude " + altitude);
    }

    @Test
    void midnightIsBelowTheHorizon() {
        // the lower culmination is 52.09 + 23.44 - 90 = -14.47 degrees
        double altitude = SunPosition.altitude(UTRECHT_LAT, UTRECHT_LON, Instant.parse("2026-06-21T23:40:00Z"));
        assertTrue(altitude < -13 && altitude > -16, "altitude " + altitude);
    }

    @Test
    void noonInDecemberIsLow() {
        // 90 - 52.09 - 23.44 = 14.47 degrees
        double altitude = SunPosition.altitude(UTRECHT_LAT, UTRECHT_LON, Instant.parse("2026-12-21T11:40:00Z"));
        assertTrue(altitude > 13.5 && altitude < 15.5, "altitude " + altitude);
    }

    @Test
    void theSunStandsOverheadOnTheEquatorAtTheEquinox() {
        // the March equinox of 2026 is on 20 March at about 14:46 UTC; at 0 degrees east the sun culminates near 12:07 UTC
        double altitude = SunPosition.altitude(0, 0, Instant.parse("2026-03-20T12:07:00Z"));
        assertTrue(altitude > 88, "altitude " + altitude);
    }

    @Test
    void theEastSeesTheSunEarlier() {
        Instant at = Instant.parse("2026-06-21T03:00:00Z");
        assertTrue(SunPosition.altitude(UTRECHT_LAT, 140, at) > SunPosition.altitude(UTRECHT_LAT, 5.12, at));
    }

    @Test
    void aMomentIsNotMovedByTheZone() {
        // the altitude depends on the instant and the place only
        assertEquals(SunPosition.altitude(UTRECHT_LAT, UTRECHT_LON, Instant.parse("2026-06-21T10:00:00Z")),
                SunPosition.altitude(UTRECHT_LAT, UTRECHT_LON, Instant.parse("2026-06-21T12:00:00+02:00")), 1e-9);
    }
}
