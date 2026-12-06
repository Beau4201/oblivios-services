// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * One file of the decoy gallery or downloads store.
 *
 * <p>{@code taken} is the capture or creation time, {@code added} the time the file is added to the gallery, a few
 * seconds later (with milliseconds). {@code sourceId} is a selection key, never a URL: for {@code CAMERA_CHOSEN} the owner's file path, for
 * {@code SAVED} a selection key naming season, light, subject and the 16-hex id of an Open Images picture of the list (ADR-380), for a boarding
 * pass screenshot {@code boardingpass:<trip id>}. {@code copyOf} names the item a {@code COPY} was made from.
 *
 * <p>{@code width} and {@code height} are the stored pixel size, 0 where the writer reads them from the file (screenshots
 * carry the device screen size). {@code exif} says whether the file carries a camera EXIF block; {@code lat} and
 * {@code lon} are the GPS tag (null for chosen photos per ADR-379). {@code stripFields} lists every metadata field the
 * writer must remove from a chosen photo (always GPS, camera serial, face tags and comments). {@code album} is the
 * sourced album name (a trip destination or empty), {@code exposure} the EXIF exposure (null when the item has none),
 * and {@code origin} the story entry or event that caused this item.
 */
public record MediaItem(MediaKind kind, String name, Instant taken, Instant added, String sourceId, String copyOf,
        int width, int height, boolean exif, String profileId, Double lat, Double lon, Set<String> stripFields,
        String album, Exposure exposure, Origin origin) implements Sourced {
    public MediaItem {
        Objects.requireNonNull(origin, "origin");
        stripFields = Set.copyOf(stripFields);
        album = album == null ? "" : album;
    }
}
