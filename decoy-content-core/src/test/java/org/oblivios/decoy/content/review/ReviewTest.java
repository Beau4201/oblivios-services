// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.surface.ChosenPhoto;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.world.WorldPerson;

/** The owner's review of the story: pins, redraws, removals and refusals (plan Task 28). */
class ReviewTest {
    private static ContentPlan plan(long n, ReviewEdits edits) {
        return PlanHarness.plan(PersonaProfile.open(PlanHarness.inputs("nl", "NL")), Seed.of(n, 13 * n + 1), edits);
    }

    private static ReviewEdits pins(Map<String, String> pins) {
        return new ReviewEdits(pins, Map.of(), Set.of());
    }

    private static ReviewEdits redraws(Map<String, Integer> redraws) {
        return new ReviewEdits(Map.of(), redraws, Set.of());
    }

    /** A person saved by a label that holds the given name, in the first seed that has one. */
    private record Found(long seed, ContentPlan plan, WorldPerson person) {}

    private static Found saved() {
        for (long n = 1; n < 40; n++) {
            ContentPlan p = plan(n, ReviewEdits.none());
            for (WorldPerson w : p.world().people()) {
                if (w.phone() != null && !w.label().isBlank()
                        && w.label().toLowerCase(Locale.ROOT).contains(w.given().toLowerCase(Locale.ROOT))) {
                    return new Found(n, p, w);
                }
            }
        }
        throw new AssertionError("no seed has a person saved by the given name");
    }

    private static Optional<Contact> contact(ContentPlan p, String personId) {
        return p.people().contacts().stream().filter(c -> c.origin().id().equals(personId)).findFirst();
    }

    @Test
    void aPinnedValueNeverChanges() {
        Found f = saved();
        String id = f.person().id();
        java.time.LocalDate drawn = f.person().birthDate();
        // the person is drawn again as a whole, and the pin still holds: the pin comes after every draw
        Map<String, Integer> again = Map.of("person:" + id, 1);
        ContentPlan p = null;
        java.time.LocalDate pinned = null;
        for (int days : new int[] {1, -1, 2, -2}) {
            try {
                pinned = drawn.plusDays(days);
                p = plan(f.seed(), new ReviewEdits(Map.of("person:" + id + ".birthDate", pinned.toString()), again, Set.of()));
                break;
            } catch (ReviewRefusal e) {
                p = null; // a day that breaks a rule of the story is refused; the next one is tried
            }
        }
        assertNotNull(p, "no day beside the drawn one is accepted");
        assertEquals(pinned, p.world().person(id).orElseThrow().birthDate());
        assertNotEquals(drawn, pinned);
    }

    @Test
    void aLabelThatBreaksTheHabitIsRefusedWithItsRule() {
        Found f = saved();
        ReviewRefusal refusal = assertThrows(ReviewRefusal.class,
                () -> plan(f.seed(), pins(Map.of("person:" + f.person().id() + ".label", "Zed Pinned"))));
        assertEquals("N-LABEL", refusal.violation().ruleId(), refusal.getMessage());
    }

    @Test
    void makeAgainChangesOneItemAndItsDependents() {
        Found f = saved();
        String id = f.person().id();
        ContentPlan p = plan(f.seed(), redraws(Map.of("person:" + id + ".given", 1)));
        WorldPerson now = p.world().person(id).orElseThrow();
        assertNotEquals(f.person().given(), now.given());
        assertNotEquals(f.person().label(), now.label(), "the label follows the given name");
        for (WorldPerson before : f.plan().world().people()) {
            if (!before.id().equals(id)) {
                assertEquals(before.given(), p.world().person(before.id()).orElseThrow().given(), before.id());
            }
        }
    }

    /** Another given name that the data of the country gives to people of this person's sex and birth year. */
    private static String another(WorldPerson w) {
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 200; i++) {
            String name = DataSet.of("NL").names(w.background()).given(w.gender(), w.birthDate().getYear(), r);
            if (!name.equalsIgnoreCase(w.given()) && !name.toLowerCase(Locale.ROOT).contains(w.given().toLowerCase(Locale.ROOT))) {
                return name;
            }
        }
        throw new AssertionError("no other name for " + w.id());
    }

    @Test
    void aChangeReachesEveryView() {
        Found f = saved();
        String id = f.person().id();
        String name = another(f.person());
        ContentPlan p = plan(f.seed(), pins(Map.of("person:" + id + ".given", name)));
        assertEquals(name, p.world().person(id).orElseThrow().given());
        assertTrue(contact(p, id).orElseThrow().label().contains(name), contact(p, id).orElseThrow().label());
        assertTrue(p.calendar().toString().contains(name) == f.plan().calendar().toString().contains(f.person().given()),
                "the calendar names the person exactly where it named them before");
    }

    @Test
    void aPinThatBreaksARuleIsRefusedWithTheRule() {
        Found f = saved();
        ReviewRefusal refusal = assertThrows(ReviewRefusal.class,
                () -> plan(f.seed(), pins(Map.of("person:" + f.person().id() + ".given", "Zephyrine"))));
        assertEquals("N-COHORT", refusal.violation().ruleId(), refusal.getMessage());
        assertTrue(refusal.violation().detail().contains("Zephyrine"), refusal.violation().detail());
    }

    @Test
    void aMalformedPinIsRefused() {
        Found f = saved();
        String id = f.person().id();
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("person:" + id + ".birthDate", "last week"))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("person:" + id + ".birthDate", "2999-01-01"))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("person:zz9.label", "Nobody"))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("planet:" + id, "Mars"))));
    }

    @Test
    void aRedrawOfAnItemThatDoesNotExistIsRefused() {
        Found f = saved();
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), redraws(Map.of("person:zz9", 1))));
    }

    @Test
    void chatsAreRemoved() {
        Found f = saved();
        List<String> ids = new ArrayList<>(f.plan().conversations().stream().map(c -> c.poolId()).toList());
        assertTrue(!ids.isEmpty(), "the seed places a conversation");
        String gone = ids.get(0);
        ContentPlan p = plan(f.seed(), new ReviewEdits(Map.of(), Map.of(), Set.of("chat:" + gone)));
        assertTrue(p.conversations().stream().noneMatch(c -> c.poolId().equals(gone)));
        assertThrows(ReviewRefusal.class,
                () -> plan(f.seed(), new ReviewEdits(Map.of(), Map.of(), Set.of("chat:no-such-chat"))));
    }

    @Test
    void aPlaceIsDrawnAgainAndNobodyElseMoves() {
        Found f = saved();
        ContentPlan p = plan(f.seed(), redraws(Map.of("place:home", 1)));
        var before = f.plan().world().place("home").orElseThrow();
        var after = p.world().place("home").orElseThrow();
        assertTrue(before.lat() != after.lat() || before.lon() != after.lon(), "the home point moved");
        assertEquals(f.plan().world().place("work").map(w -> w.lat()), p.world().place("work").map(w -> w.lat()));
        assertEquals(f.plan().world().people().stream().map(WorldPerson::given).toList(),
                p.world().people().stream().map(WorldPerson::given).toList());
    }

    @Test
    void aKindOfPlaceIsDrawnAgainWithItsKind() {
        for (long n = 1; n < 40; n++) {
            ContentPlan base = plan(n, ReviewEdits.none());
            var cafe = base.world().places().stream().filter(x -> x.kind() == org.oblivios.decoy.content.story.PlaceKind.CAFE)
                    .findFirst();
            if (cafe.isEmpty()) {
                continue;
            }
            ContentPlan p = plan(n, redraws(Map.of("place:" + cafe.get().id(), 1)));
            List<String> was = names(base, org.oblivios.decoy.content.story.PlaceKind.CAFE);
            List<String> now = names(p, org.oblivios.decoy.content.story.PlaceKind.CAFE);
            if (!was.equals(now)) {
                assertEquals(names(base, org.oblivios.decoy.content.story.PlaceKind.SUPERMARKET),
                        names(p, org.oblivios.decoy.content.story.PlaceKind.SUPERMARKET), "another kind stays");
                return;
            }
        }
        throw new AssertionError("no seed drew other cafes");
    }

    private static List<String> names(ContentPlan p, org.oblivios.decoy.content.story.PlaceKind kind) {
        return p.world().places().stream().filter(x -> x.kind() == kind).map(x -> x.id()).toList();
    }

    @Test
    void aChatIsDrawnAgain() {
        for (long n = 1; n < 40; n++) {
            ContentPlan base = plan(n, ReviewEdits.none());
            var one = base.conversations().stream().filter(c -> c.contactIds().size() == 1).findFirst();
            if (one.isEmpty()) {
                continue;
            }
            String contact = one.get().contactIds().get(0);
            ContentPlan p = plan(n, redraws(Map.of("chat:" + one.get().poolId(), 1)));
            List<String> was = base.conversations().stream().filter(c -> c.contactIds().equals(List.of(contact)))
                    .map(c -> c.poolId()).toList();
            List<String> now = p.conversations().stream().filter(c -> c.contactIds().equals(List.of(contact)))
                    .map(c -> c.poolId()).toList();
            assertNotEquals(was, now, "the contact got other conversations");
            return;
        }
        throw new AssertionError("no seed places a one-to-one conversation");
    }

    @Test
    void theHomeNetworkCanBePinned() {
        Found f = saved();
        ContentPlan p = plan(f.seed(), pins(Map.of("choice:homeSsid", "Pinned Net")));
        assertEquals("Pinned Net", p.world().choices().homeSsid());
    }

    @Test
    void aRedrawOfAnUnknownPlaceOrOfATripPlaceIsRefused() {
        Found f = saved();
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), redraws(Map.of("place:no-such-place", 1))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), redraws(Map.of("chat:no-such-chat", 1))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), redraws(Map.of("choice:bank", 1))));
    }

    private static boolean busy(Event e) {
        return !e.kind().marksDays() && e.end().isAfter(e.start()) && e.kind() != EventKind.TRAVEL_LEG
                && e.layer() != Event.Layer.CONVERSATION;
    }

    private static String where(Event e) {
        return e.placeId().isEmpty() ? "home" : e.placeId();
    }

    @Test
    void aBreakingPinIsRefusedWithTheTwoFacts() {
        for (long n = 1; n < 40; n++) {
            ContentPlan base = plan(n, ReviewEdits.none());
            var shift = base.chronicle().events().stream().filter(e -> e.kind() == EventKind.WORK && busy(e)).findFirst();
            if (shift.isEmpty()) {
                continue;
            }
            Event work = shift.get();
            var other = base.chronicle().events().stream().filter(e -> busy(e) && e.kind() != EventKind.TRIP && e != work
                    && !where(e).equals(where(work)) && e.layer() != Event.Layer.ROUTINE
                    && !e.start().isBefore(base.chronicle().phoneStart())).findFirst();
            if (other.isEmpty()) {
                continue;
            }
            Event moved = other.get();
            Instant start = work.start().plus(Duration.ofMinutes(30));
            long seed = n;
            ReviewRefusal refusal = assertThrows(ReviewRefusal.class,
                    () -> plan(seed, pins(Map.of("event:" + moved.id() + ".start", start.toString()))));
            assertEquals("T-OVERLAP", refusal.violation().ruleId(), refusal.getMessage());
            assertEquals(2, refusal.violation().facts().size(), "the two events clash");
            return;
        }
        throw new AssertionError("no seed has a work event and another event elsewhere");
    }

    @Test
    void aPinnedEventMovesWhereNothingBreaks() {
        for (long n = 1; n < 40; n++) {
            ContentPlan base = plan(n, ReviewEdits.none());
            for (Event e : base.chronicle().events()) {
                if (e.layer() != Event.Layer.SMALL || e.kind().marksDays() || e.kind() == EventKind.TRIP) {
                    continue;
                }
                for (long hours : new long[] {1, -1, 2, -2, 24, -24}) {
                    Instant start = e.start().plus(Duration.ofHours(hours));
                    try {
                        ContentPlan p = plan(n, pins(Map.of("event:" + e.id() + ".start", start.toString())));
                        assertEquals(start, p.chronicle().event(e.id()).orElseThrow().start());
                        assertEquals(Duration.between(e.start(), e.end()),
                                Duration.between(start, p.chronicle().event(e.id()).orElseThrow().end()), "its length stays");
                        return;
                    } catch (ReviewRefusal refused) {
                        // a time that breaks a rule is refused; the next is tried
                    }
                }
            }
        }
        throw new AssertionError("no event of any seed moved");
    }

    @Test
    void aPinOfATripOrAnUnknownEventOrATimeOutsideTheStoryIsRefused() {
        Found f = saved();
        Event small = f.plan().chronicle().events().stream().filter(e -> e.layer() == Event.Layer.SMALL && !e.kind().marksDays())
                .findFirst().orElseThrow();
        Instant before = f.plan().chronicle().phoneStart().minus(Duration.ofDays(30));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("event:" + small.id() + ".start", before.toString()))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("event:no-such-event.start", before.toString()))));
        assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("event:" + small.id() + ".start", "tomorrow"))));
        f.plan().chronicle().events().stream().filter(e -> e.kind() == EventKind.TRIP).findFirst().ifPresent(trip ->
                assertThrows(ReviewRefusal.class, () -> plan(f.seed(), pins(Map.of("event:" + trip.id() + ".start",
                        trip.start().plus(Duration.ofDays(1)).toString())))));
    }

    /** Six photos of the owner, taken across a year; no exposure, so no sun fits the placement. */
    private static List<ChosenPhoto> photos() {
        List<ChosenPhoto> out = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            out.add(new ChosenPhoto("/sdcard/DCIM/Camera/own_" + i + ".jpg",
                    Instant.parse("2025-03-01T10:00:00Z").plus(Duration.ofDays(53L * i)), Set.of()));
        }
        return out;
    }

    private static ContentPlan withPhotos(long n, ReviewEdits edits) {
        return PlanHarness.plan(PersonaProfile.open(PlanHarness.inputs("nl", "NL")), Seed.of(n, 13 * n + 1), edits, photos());
    }

    private static List<MediaItem> chosen(ContentPlan p) {
        return p.media().items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).toList();
    }

    private static ReviewEdits removed(String... ids) {
        return new ReviewEdits(Map.of(), Map.of(), Set.of(ids));
    }

    @Test
    void chosenPhotoMovesToAPinnedEvent() {
        ContentPlan base = withPhotos(3, ReviewEdits.none());
        MediaItem moved = chosen(base).get(0);
        for (Event e : base.chronicle().events()) {
            boolean friendly = e.kind() == EventKind.ACTIVITY || e.kind() == EventKind.MEETUP || e.kind() == EventKind.SHOP_VISIT;
            if (!friendly || e.layer() == Event.Layer.CONVERSATION || e.id().equals(moved.origin().id())
                    || !e.end().isAfter(base.chronicle().phoneStart()) || !e.start().isBefore(base.chronicle().now())) {
                continue;
            }
            try {
                ContentPlan p = withPhotos(3, pins(Map.of("photo:" + moved.sourceId() + ".event", e.id())));
                MediaItem now = chosen(p).stream().filter(i -> i.sourceId().equals(moved.sourceId())).findFirst().orElseThrow();
                assertEquals(e.id(), now.origin().id());
                assertTrue(!now.taken().isBefore(e.start()) && now.taken().isBefore(e.end()), now.taken() + " lies in " + e.id());
                assertEquals(chosen(base).size(), chosen(p).size(), "no photo was lost or added");
                return;
            } catch (ReviewRefusal refused) {
                // an event that breaks a rule or cannot host the photo is refused; the next is tried
            }
        }
        throw new AssertionError("no event of the seed took the photo");
    }

    @Test
    void chosenPhotoCanBeRemoved() {
        ContentPlan base = withPhotos(3, ReviewEdits.none());
        String gone = chosen(base).get(0).sourceId();
        ContentPlan p = withPhotos(3, removed("photo:" + gone));
        assertTrue(chosen(p).stream().noneMatch(i -> i.sourceId().equals(gone)));
        assertEquals(chosen(base).size() - 1, chosen(p).size());
    }

    @Test
    void aPhotoThatIsNoChosenPhotoOrAnEventThatIsNoEventIsRefused() {
        ContentPlan base = withPhotos(3, ReviewEdits.none());
        String path = chosen(base).get(0).sourceId();
        String event = base.chronicle().events().get(0).id();
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, removed("photo:/sdcard/DCIM/Camera/none.jpg")));
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, pins(Map.of("photo:/sdcard/DCIM/Camera/none.jpg.event", event))));
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, pins(Map.of("photo:" + path + ".event", "no-such-event"))));
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, pins(Map.of("photo:" + path + ".event", " "))));
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, redraws(Map.of("photo:" + path, 1))));
    }

    @Test
    void aPhotoPinnedToASleepIsRefused() {
        ContentPlan base = withPhotos(3, ReviewEdits.none());
        String path = chosen(base).get(0).sourceId();
        Event sleep = base.chronicle().events().stream().filter(e -> e.kind() == EventKind.SLEEP
                && e.end().isAfter(base.chronicle().phoneStart()) && e.start().isBefore(base.chronicle().now())).findFirst().orElseThrow();
        assertThrows(ReviewRefusal.class, () -> withPhotos(3, pins(Map.of("photo:" + path + ".event", sleep.id()))));
    }

    @Test
    void sameEditsSamePlan() {
        Found f = saved();
        ReviewEdits edits = new ReviewEdits(Map.of("person:" + f.person().id() + ".given", another(f.person())),
                Map.of("person:" + f.person().id() + ".addressedAs", 2), Set.of());
        assertEquals(plan(f.seed(), edits), plan(f.seed(), edits));
    }
}
