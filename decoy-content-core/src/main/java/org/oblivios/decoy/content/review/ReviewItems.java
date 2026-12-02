// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.surface.ChosenPhoto;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The items of the review by their stable ids ({@code person:p3}, {@code person:p3.given}, {@code chat:<pool id>}) and
 * the streams of the builders they stand for. An id that names no item is refused, never ignored.
 */
public final class ReviewItems {
    private static final Pattern PERSON = Pattern.compile("person:([A-Za-z0-9]+)(?:\\.(given|label|addressedAs|birthDate))?");
    /** The part of an item id, and the name of its stream in {@code WorldBuilder}. */
    private static final Map<String, String> STREAM = Map.of("given", "given", "label", "label", "addressedAs", "addressed",
            "birthDate", "birth");
    private static final String CHAT = "chat:";
    private static final String PHOTO = "photo:";
    private static final String PLACE = "place:";
    private static final String HOME_SSID = "choice:homeSsid";

    private ReviewItems() {}

    /**
     * {@code base} with every redraw of {@code edits} salted into the streams of its item. {@code plain} is the plan
     * without the edits: it says which kind a place is and which contact a chat was placed with.
     */
    public static Draws redraw(Draws base, ReviewEdits edits, ContentPlan plain) {
        Draws out = base;
        for (Map.Entry<String, Integer> e : edits.redraws().entrySet()) {
            if (e.getValue() < 1) {
                throw new ReviewRefusal("redraw " + e.getKey() + ": the count of redraws is at least 1");
            }
            for (String stream : streams(e.getKey(), plain)) {
                out = out.redraw(stream, e.getValue());
            }
        }
        return out;
    }

    /** The draw streams that an item id stands for. */
    private static List<String> streams(String item, ContentPlan plain) {
        Matcher person = PERSON.matcher(item);
        if (person.matches()) {
            return List.of("world.person." + person.group(1) + (person.group(2) == null ? "" : "." + STREAM.get(person.group(2))));
        }
        if (item.startsWith(PLACE)) {
            WorldPlace place = plain.world().place(item.substring(PLACE.length()))
                    .orElseThrow(() -> new ReviewRefusal(item + ": the story has no such place"));
            return placeStreams(item, place);
        }
        if (item.equals(HOME_SSID)) {
            return List.of("world.choices.homeSsid");
        }
        if (item.startsWith(CHAT)) {
            FilledConversation chat = plain.conversations().stream().filter(c -> c.poolId().equals(item.substring(CHAT.length())))
                    .findFirst().orElseThrow(() -> new ReviewRefusal(item + ": the plan holds no such conversation"));
            // a one-to-one conversation is drawn with the places of its contact, a group with the groups
            return chat.contactIds().size() == 1 ? List.of("place." + chat.contactIds().get(0)) : List.of("groups");
        }
        throw new ReviewRefusal("redraw " + item + ": only a person, a place, the home network or a chat can be drawn again");
    }

    /**
     * A place of a venue kind is drawn with all places of that kind, so the redraw is that of the kind; the home, the
     * work and the family home have a point of their own.
     */
    private static List<String> placeStreams(String item, WorldPlace place) {
        return switch (place.kind()) {
            case HOME -> List.of("world.place.home");
            case WORK -> List.of("world.place.work");
            case FAMILY_HOME -> List.of("world.place.family");
            case SCHOOL -> List.of("world.place.SCHOOL");
            case CARE -> List.of("world.place.CHILDCARE");
            case SPORT -> List.of("world.place.SPORT");
            case VENUE -> List.of("world.place.MUSIC", "world.place.FAITH");
            case DOCTOR -> List.of("world.place.DOCTOR");
            case DENTIST -> List.of("world.place.DENTIST");
            case SUPERMARKET -> List.of("world.place.SUPERMARKET");
            case CAFE -> List.of("world.place.CAFE");
            case SHOP -> List.of("world.place.SHOP");
            case STATION -> List.of("world.place.STATION");
            case TRAVEL, HOTEL -> throw new ReviewRefusal(item + ": a place of a trip moves with its trip");
        };
    }

    /** The conversations of the pool that the review did not take out; refuses an id that is no conversation. */
    public static List<PoolConversation> kept(ReviewEdits edits, List<PoolConversation> pool) {
        for (String id : edits.removed()) {
            if (id.startsWith(PHOTO)) {
                continue; // a chosen photo: checked against the setup by keptPhotos
            }
            if (!id.startsWith(CHAT) || pool.stream().noneMatch(c -> c.id().equals(id.substring(CHAT.length())))) {
                throw new ReviewRefusal("remove " + id + ": only a conversation of the pool, as chat:<id>, or a chosen photo, as photo:<path>, can be taken out");
            }
        }
        // a chat that is made again is not the one that was picked: the contact's place takes the next that fits
        return pool.stream().filter(c -> !edits.removed().contains(CHAT + c.id())
                && !edits.redraws().containsKey(CHAT + c.id())).toList();
    }

    /** The chosen photos that the review did not take out; refuses an id that is no chosen photo of the setup. */
    public static List<ChosenPhoto> keptPhotos(ReviewEdits edits, List<ChosenPhoto> chosen) {
        for (String id : edits.removed()) {
            if (id.startsWith(PHOTO) && chosen.stream().noneMatch(p -> id.equals(PHOTO + p.path()))) {
                throw new ReviewRefusal("remove " + id + ": the setup has no such chosen photo");
            }
        }
        return chosen.stream().filter(p -> !edits.removed().contains(PHOTO + p.path())).toList();
    }

    /**
     * The chronicle with the pinned events moved to their pinned start, each keeping its length. A trip and its legs move
     * with the trip's own plan, and a placed conversation with its messages, so those are refused; so is a move out of the
     * story. Whether the move breaks the story is for the rules to say.
     */
    public static Chronicle moved(Chronicle c, Pins pins) {
        Map<String, Instant> starts = pins.eventStarts();
        if (starts.isEmpty()) {
            return c;
        }
        for (Map.Entry<String, Instant> pin : starts.entrySet()) {
            Event e = c.event(pin.getKey()).orElseThrow(() -> new ReviewRefusal("event:" + pin.getKey() + ": the story has no such event"));
            if (e.kind() == EventKind.TRIP || e.kind() == EventKind.TRAVEL_LEG || e.layer() == Event.Layer.CONVERSATION) {
                throw new ReviewRefusal("event:" + e.id() + ": a " + e.kind() + " of the " + e.layer() + " layer moves with its "
                        + "trip or its conversation, not on its own");
            }
            Instant end = pin.getValue().plus(Duration.between(e.start(), e.end()));
            if (pin.getValue().isBefore(c.phoneStart()) || end.isAfter(c.now())) {
                throw new ReviewRefusal("event:" + e.id() + ": " + pin.getValue() + " puts it outside the story, from "
                        + c.phoneStart() + " to " + c.now());
            }
        }
        List<Event> out = c.events().stream().map(e -> {
            Instant start = starts.get(e.id());
            return start == null ? e : new Event(e.id(), e.kind(), start, start.plus(Duration.between(e.start(), e.end())),
                    e.zone(), e.placeId(), e.people(), e.layer(), e.traces(), e.details(), e.origin());
        }).sorted(Comparator.comparing(Event::start).thenComparing(Event::id)).toList();
        return new Chronicle(out, c.routine(), c.trips(), c.phoneStart(), c.now(), c.zone());
    }

    /** Refuses a pin or a redraw of a person that the world does not have. */
    public static void check(ReviewEdits edits, Pins pins, World world) {
        java.util.Set<String> wanted = new java.util.TreeSet<>(pins.personIds());
        for (String item : edits.redraws().keySet()) {
            Matcher m = PERSON.matcher(item);
            if (m.matches()) {
                wanted.add(m.group(1));
            }
        }
        for (String id : wanted) {
            if (world.people().stream().noneMatch(w -> w.id().equals(id))) {
                throw new ReviewRefusal("person:" + id + ": the story has no such person");
            }
        }
    }
}
