// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ExposureTest {
    @Test
    void brightLightIsAShortTimeAtALowSensitivity() {
        assertEquals(Exposure.Light.DAYLIGHT, new Exposure(1.0 / 1000, 50, 6.9).light());
        assertEquals(Exposure.Light.DAYLIGHT, new Exposure(1.0 / 250, 100, 6.9).light());
    }

    @Test
    void aRoomIsInBetween() {
        assertEquals(Exposure.Light.DIM, new Exposure(1.0 / 60, 400, 6.9).light());
    }

    @Test
    void theNightIsALongTimeOrAHighSensitivity() {
        assertEquals(Exposure.Light.DARK, new Exposure(1.0 / 15, 800, 6.9).light());
        assertEquals(Exposure.Light.DARK, new Exposure(1.0 / 4, 100, 6.9).light());
    }

    @Test
    void theSameTimeAtADoubledSensitivityIsDarker() {
        Exposure low = new Exposure(1.0 / 125, 100, 6.9);
        Exposure high = new Exposure(1.0 / 125, 3200, 6.9);
        assertEquals(Exposure.Light.DAYLIGHT, low.light());
        assertEquals(Exposure.Light.DARK, high.light());
    }

    @Test
    void noValueIsZeroOrNegative() {
        assertThrows(IllegalArgumentException.class, () -> new Exposure(0, 100, 6.9));
        assertThrows(IllegalArgumentException.class, () -> new Exposure(0.01, 0, 6.9));
        assertThrows(IllegalArgumentException.class, () -> new Exposure(0.01, 100, -1));
    }
}
