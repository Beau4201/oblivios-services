// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import java.time.Instant;

/**
 * The height of the sun above the horizon at a place and a moment, by the NOAA solar position algorithm (the
 * equations of Meeus, Astronomical Algorithms, as published on the NOAA Global Monitoring Laboratory calculation
 * pages). No refraction is applied; the algorithm is good to a fraction of a degree for years near 2000 to 2100,
 * which is far finer than a photo's light needs.
 */
public final class SunPosition {
    private static final double UNIX_EPOCH_JULIAN_DAY = 2440587.5;
    private static final double J2000 = 2451545.0;

    private SunPosition() {}

    /** Degrees above the horizon, negative below it; {@code lon} is east positive. */
    public static double altitude(double lat, double lon, Instant at) {
        double jd = UNIX_EPOCH_JULIAN_DAY + at.toEpochMilli() / 86_400_000.0;
        double t = (jd - J2000) / 36525.0;
        double meanLong = Math.toRadians(mod360(280.46646 + t * (36000.76983 + 0.0003032 * t)));
        double meanAnomaly = Math.toRadians(357.52911 + t * (35999.05029 - 0.0001537 * t));
        double eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t);
        double centre = Math.sin(meanAnomaly) * (1.914602 - t * (0.004817 + 0.000014 * t))
                + Math.sin(2 * meanAnomaly) * (0.019993 - 0.000101 * t) + Math.sin(3 * meanAnomaly) * 0.000289;
        double omega = Math.toRadians(125.04 - 1934.136 * t);
        double apparentLong = Math.toRadians(Math.toDegrees(meanLong) + centre - 0.00569 - 0.00478 * Math.sin(omega));
        double meanObliquity = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60;
        double obliquity = Math.toRadians(meanObliquity + 0.00256 * Math.cos(omega));
        double declination = Math.asin(Math.sin(obliquity) * Math.sin(apparentLong));
        double y = Math.pow(Math.tan(obliquity / 2), 2);
        double equationOfTime = 4 * Math.toDegrees(y * Math.sin(2 * meanLong) - 2 * eccentricity * Math.sin(meanAnomaly)
                + 4 * eccentricity * y * Math.sin(meanAnomaly) * Math.cos(2 * meanLong) - 0.5 * y * y * Math.sin(4 * meanLong)
                - 1.25 * eccentricity * eccentricity * Math.sin(2 * meanAnomaly));
        double utcMinutes = (at.getEpochSecond() % 86_400 + 86_400) % 86_400 / 60.0 + at.getNano() / 6e10;
        double solarMinutes = ((utcMinutes + equationOfTime + 4 * lon) % 1440 + 1440) % 1440;
        double hourAngle = Math.toRadians(solarMinutes / 4 - 180);
        double latRad = Math.toRadians(lat);
        double sine = Math.sin(latRad) * Math.sin(declination) + Math.cos(latRad) * Math.cos(declination) * Math.cos(hourAngle);
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, sine))));
    }

    private static double mod360(double degrees) {
        return ((degrees % 360) + 360) % 360;
    }
}
