// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pinned values of a review, parsed by their item kind. A pin sets a value after the builder has drawn it, and the
 * builder reads it from here at that point only, so a pinned value is never drawn again. Only the parts of a person
 * can be pinned yet; any other item kind is refused rather than dropped (plan Task 28, the slices after this one).
 */
public final class Pins {
    private static final Pattern PERSON_PART = Pattern.compile("person:([A-Za-z0-9]+)\\.(given|label|addressedAs|birthDate)");
    private static final Pattern EVENT_START = Pattern.compile("event:(.+)\\.start");
    /** {@code photo:<path of the chosen photo>.event}: the value is the id of the event the photo lands on. */
    private static final Pattern PHOTO_EVENT = Pattern.compile("photo:(.+)\\.event");
    private static final String HOME_SSID = "choice:homeSsid";
    private static final int MAX_TEXT = 60;
    private static final Pins NONE = new Pins(Map.of());

    private final Map<String, String> values;

    private Pins(Map<String, String> values) {
        this.values = values;
    }

    public static Pins none() {
        return NONE;
    }

    /** The pins of {@code edits}; throws {@link ReviewRefusal} for a pin whose item or value is malformed. */
    public static Pins of(ReviewEdits edits) {
        for (Map.Entry<String, String> e : edits.pins().entrySet()) {
            if (EVENT_START.matcher(e.getKey()).matches()) {
                try {
                    Instant.parse(e.getValue());
                } catch (DateTimeParseException ex) {
                    throw new ReviewRefusal("pin " + e.getKey() + ": '" + e.getValue() + "' is not an instant of the form 2026-11-20T09:00:00Z");
                }
                continue;
            }
            if (PHOTO_EVENT.matcher(e.getKey()).matches()) {
                if (e.getValue().isBlank()) {
                    throw new ReviewRefusal("pin " + e.getKey() + ": name the event that the photo moves to");
                }
                continue;
            }
            Matcher m = PERSON_PART.matcher(e.getKey());
            boolean ssid = e.getKey().equals(HOME_SSID);
            if (!m.matches() && !ssid) {
                throw new ReviewRefusal("pin " + e.getKey() + ": only the given name, label, form of address and birth date of a person, the start of an event, the event of a chosen photo and the name of the home network can be pinned");
            }
            String value = e.getValue();
            if (!ssid && m.group(2).equals("birthDate")) {
                try {
                    LocalDate.parse(value);
                } catch (DateTimeParseException ex) {
                    throw new ReviewRefusal("pin " + e.getKey() + ": '" + value + "' is not a date of the form 2001-02-03");
                }
            } else if (value.isBlank() || value.length() > MAX_TEXT || value.chars().anyMatch(Character::isISOControl)) {
                throw new ReviewRefusal("pin " + e.getKey() + ": a name is 1 to " + MAX_TEXT + " characters without control characters");
            }
        }
        return edits.pins().isEmpty() ? NONE : new Pins(Map.copyOf(edits.pins()));
    }

    /** The pinned text of a part of a person ({@code given}, {@code label} or {@code addressedAs}). */
    public Optional<String> text(String personId, String part) {
        return Optional.ofNullable(values.get("person:" + personId + "." + part));
    }

    /** The pinned name of the home network. */
    public Optional<String> homeSsid() {
        return Optional.ofNullable(values.get(HOME_SSID));
    }

    /** The pinned birth date of a person; refuses one after {@code today}. */
    public Optional<LocalDate> birthDate(String personId, LocalDate today) {
        Optional<LocalDate> date = text(personId, "birthDate").map(LocalDate::parse);
        if (date.isPresent() && date.get().isAfter(today)) {
            throw new ReviewRefusal("pin person:" + personId + ".birthDate: " + date.get() + " is after today");
        }
        return date;
    }

    /** The pinned starts of events, by event id. */
    public Map<String, Instant> eventStarts() {
        Map<String, Instant> out = new java.util.TreeMap<>();
        values.forEach((key, value) -> {
            Matcher m = EVENT_START.matcher(key);
            if (m.matches()) {
                out.put(m.group(1), Instant.parse(value));
            }
        });
        return out;
    }

    /** The refusals of a photo pin that the media view raises; they live here so that no message is written in a view. */
    public static ReviewRefusal noChosenPhoto(String path) {
        return new ReviewRefusal("pin photo:" + path + ".event: the setup has no such chosen photo");
    }

    public static ReviewRefusal noEventForPhoto(String path, String eventId) {
        return new ReviewRefusal("pin photo:" + path + ".event: the story has no event " + eventId);
    }

    public static ReviewRefusal eventCannotHoldPhoto(String path, String eventId) {
        return new ReviewRefusal("pin photo:" + path + ".event: " + eventId + " has no moment in the story that is awake"
                + " and fits the light of the photo, or holds as many photos as it can");
    }

    /** The pinned events of chosen photos, by the path of the photo. */
    public Map<String, String> photoEvents() {
        Map<String, String> out = new java.util.TreeMap<>();
        values.forEach((key, value) -> {
            Matcher m = PHOTO_EVENT.matcher(key);
            if (m.matches()) {
                out.put(m.group(1), value);
            }
        });
        return out;
    }

    /** The ids of the people that have a pin, for the planner to hold against the world it built. */
    public java.util.Set<String> personIds() {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (String key : values.keySet()) {
            Matcher m = PERSON_PART.matcher(key);
            if (m.matches()) {
                out.add(m.group(1));
            }
        }
        return out;
    }
}
