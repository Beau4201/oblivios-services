// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

/**
 * The exposure of a photo as its EXIF holds it: the time in seconds, the sensitivity (ISO) and the focal length in
 * millimetres. The aperture is not part of it, so the light is judged by the time times the sensitivity only: a scene
 * that is dark needs a longer time or a higher sensitivity ({@link #light()}).
 */
public record Exposure(double seconds, int iso, double focalMm) {
    /** At most this, the scene was lit by the sun; {@code [assumption]}, the two limits are a phone camera's habit. */
    static final double DAYLIGHT_LIMIT = 0.01;
    /** At least this, the scene was dark; {@code [assumption]}. */
    static final double DARK_LIMIT = 0.25;

    public enum Light { DAYLIGHT, DIM, DARK }

    public Exposure {
        if (!Double.isFinite(seconds) || !Double.isFinite(focalMm) || seconds <= 0 || iso <= 0 || focalMm <= 0) {
            throw new IllegalArgumentException(String.format(java.util.Locale.ROOT, "exposure %s s, ISO %d, %s mm", seconds, iso, focalMm));
        }
    }

    /** How dark the scene was: the time at ISO 100. */
    public double darkness() {
        return seconds * iso / 100.0;
    }

    /** Below this solar altitude (civil twilight), a bright daylight exposure is impossible; {@code [assumption]}. */
    public static final double NIGHT_ALTITUDE_DEGREES = -6.0;
    /** Above this solar altitude (sun clearly up), a night/dark exposure is impossible; {@code [assumption]}. */
    public static final double DAY_ALTITUDE_DEGREES = 6.0;

    public Light light() {
        double d = darkness();
        return d <= DAYLIGHT_LIMIT ? Light.DAYLIGHT : d >= DARK_LIMIT ? Light.DARK : Light.DIM;
    }

    /** Whether this exposure's light class is physically plausible at the given solar altitude in degrees. */
    public boolean fitsSun(double sunAltitudeDegrees) {
        return switch (light()) {
            case DAYLIGHT -> sunAltitudeDegrees >= NIGHT_ALTITUDE_DEGREES;
            case DARK -> sunAltitudeDegrees <= DAY_ALTITUDE_DEGREES;
            case DIM -> true;
        };
    }
}
