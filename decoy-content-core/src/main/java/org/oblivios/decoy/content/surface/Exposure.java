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
        if (seconds <= 0 || iso <= 0 || focalMm <= 0) {
            throw new IllegalArgumentException("exposure " + seconds + " s, ISO " + iso + ", " + focalMm + " mm");
        }
    }

    /** How dark the scene was: the time at ISO 100. */
    public double darkness() {
        return seconds * iso / 100.0;
    }

    public Light light() {
        double d = darkness();
        return d <= DAYLIGHT_LIMIT ? Light.DAYLIGHT : d >= DARK_LIMIT ? Light.DARK : Light.DIM;
    }
}
