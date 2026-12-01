// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.List;
import java.util.Optional;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.SunPosition;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.Trip;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * {@code M-EXIF}: a photo whose EXIF exposure does not fit the solar altitude at its capture time and place (a daylight
 * exposure below civil twilight, or a night exposure with the sun clearly up). Reads GPS coordinates when present; when
 * absent (chosen photos strip GPS, ADR-379), reads the place of the event named by {@link MediaItem#origin()}, falling
 * back to the persona's home place.
 */
public final class MExif implements OriginRule {
    @Override
    public String id() {
        return "M-EXIF";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        for (MediaItem item : v.media().items()) {
            if (item.exposure() == null || item.taken() == null) {
                continue;
            }
            double[] coords = coordsOf(item, story);
            if (coords == null) {
                continue;
            }
            double alt = SunPosition.altitude(coords[0], coords[1], item.taken());
            if (!item.exposure().fitsSun(alt)) {
                out.add(new Violation(id(), item.name() + " has " + item.exposure().light()
                        + " exposure at sun altitude " + Math.round(alt) + " deg (" + item.taken() + ")",
                        List.of(item.origin())));
            }
        }
    }

    private static double[] coordsOf(MediaItem item, PlanStory story) {
        if (item.lat() != null && item.lon() != null) {
            return new double[] {item.lat(), item.lon()};
        }
        Origin o = item.origin();
        if (o != null && o.kind() == Origin.Kind.EVENT) {
            Optional<Event> ev = story.chronicle().event(o.id());
            if (ev.isPresent()) {
                WorldPlace place = placeOf(ev.get(), story);
                if (place != null) {
                    return new double[] {place.lat(), place.lon()};
                }
            }
        }
        return story.world().places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst()
                .map(p -> new double[] {p.lat(), p.lon()}).orElse(null);
    }

    private static WorldPlace placeOf(Event e, PlanStory story) {
        if (!e.placeId().isEmpty()) {
            Optional<WorldPlace> wp = story.world().place(e.placeId());
            if (wp.isPresent()) {
                return wp.get();
            }
            for (Trip trip : story.chronicle().trips()) {
                for (WorldPlace tp : trip.places()) {
                    if (tp.id().equals(e.placeId())) {
                        return tp;
                    }
                }
            }
        }
        for (Trip trip : story.chronicle().trips()) {
            if (trip.id().equals(e.id()) && !trip.places().isEmpty()) {
                return trip.places().get(0);
            }
        }
        return null;
    }
}
