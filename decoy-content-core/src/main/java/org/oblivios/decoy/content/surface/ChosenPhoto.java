// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Set;

/**
 * A photo the owner picked at setup. {@code taken} is the real time of the file and {@code exposure} its real EXIF
 * exposure (null when absent from the file); the plan places it at an event whose season, time of day and solar
 * altitude fit. {@code stripFields} are the metadata fields the owner marked sensitive.
 */
public record ChosenPhoto(String path, Instant taken, Set<String> stripFields, Exposure exposure) {
    public ChosenPhoto {
        stripFields = Set.copyOf(stripFields);
    }

    public ChosenPhoto(String path, Instant taken, Set<String> stripFields) {
        this(path, taken, stripFields, null);
    }
}
