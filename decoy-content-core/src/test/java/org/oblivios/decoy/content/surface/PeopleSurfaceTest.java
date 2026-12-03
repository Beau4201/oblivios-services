// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.country.PhoneNumber;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.Labels;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;

class PeopleSurfaceTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");

    private static boolean subscriberMobile(String e164) {
        return org.oblivios.decoy.content.data.PhoneNumbers.of("NL").valid(new org.oblivios.decoy.content.country.PhoneNumber(e164,
                org.oblivios.decoy.content.country.PhoneNumber.NumberType.MOBILE));
    }

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZoneId.of("Europe/Amsterdam"), Locale.ROOT).pack();
    }

    private record Setup(Persona persona, People people, World world, Chronicle chronicle) {}

    private static final PhoneNumbers PHONES = PhoneNumbers.of("NL");
    /** Enough seeds for every habit with a share of 15 percent or more to be drawn. */
    private static final int HABIT_SEEDS = 40;

    /** A world and chronicle that only a country with number data gets as far as the view. */
    private static void generateFor(Persona p, CountryPack c) {
        PeopleSurface.generate(null, null, c, org.oblivios.decoy.content.TestSetup.device(),
                org.oblivios.decoy.content.Draws.of(org.oblivios.decoy.content.Seed.of(1, 4)));
    }

    private static Setup setup(long n) {
        Persona p = org.oblivios.decoy.content.TestSetup.derive(Seed.of(n, 1),
                PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZoneId.of("Europe/Amsterdam"), Locale.forLanguageTag("nl-NL"))), 2026);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(17 - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        org.oblivios.decoy.content.TestSetup.Told told = org.oblivios.decoy.content.TestSetup.tell(p,
                VolumeModel.fromCounts(new VolumeCounts(months), org.oblivios.decoy.content.Draws.of(Seed.of(n, 2))), nl(), NOW, org.oblivios.decoy.content.Draws.of(Seed.of(n, 3)),
                org.oblivios.decoy.content.Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.people(), told.world(), told.chronicle());
    }

    private static List<ContactNumber> numbers(People p) {
        return p.contacts().stream().flatMap(c -> c.numbers().stream()).toList();
    }

    /** The people of the world that the contacts are views of, each once. */
    private static List<WorldPerson> persons(Setup s) {
        return s.people().contacts().stream().flatMap(c -> s.world().person(c.origin().id()).stream()).distinct().toList();
    }

    private static boolean duplicate(Contact c) {
        return c.id().endsWith("#2");
    }

    @Test
    void numbersAreInVerifiedRange() {
        for (long n = 0; n < 15; n++) {
            People p = setup(n).people();
            for (ContactNumber num : numbers(p)) {
                assertTrue(PHONES.valid(new PhoneNumber(num.e164(), num.type())), "not a number of the country: " + num);
            }
            // the log holds the landlines of practices and shops too, and nothing for a hidden number
            p.calls().forEach(c -> assertTrue(c.number().isEmpty() || ofTheCountry(c.number()), c.number()));
            p.voicemails().forEach(v -> assertTrue(ofTheCountry(v.fromNumber()), v.fromNumber()));
        }
    }

    private static boolean ofTheCountry(String e164) {
        return subscriberMobile(e164) || org.oblivios.decoy.content.data.PhoneNumbers.of("NL").valid(
                new org.oblivios.decoy.content.country.PhoneNumber(e164,
                        org.oblivios.decoy.content.country.PhoneNumber.NumberType.FIXED));
    }

    @Test
    void contactCountBetween60And400() {
        for (long n = 0; n < 40; n++) {
            int count = setup(n).people().contacts().size();
            assertTrue(count >= 60 && count <= 400, "contacts " + count);
        }
    }

    @Test
    void starredAreAtMost8() {
        for (long n = 0; n < 40; n++) {
            long starred = setup(n).people().contacts().stream().filter(Contact::starred).count();
            assertTrue(starred <= 8, "starred " + starred);
        }
    }

    // --- contacts as a view of the world ---

    @Test
    void contactsAreViewsOfThePeopleWithAPhone() {
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            Map<String, Contact> byPerson = new java.util.HashMap<>();
            for (Contact c : s.people().contacts()) {
                if (!duplicate(c) && s.world().person(c.origin().id()).isPresent()) {
                    assertNull(byPerson.put(c.origin().id(), c), "two contacts of " + c.origin().id());
                    assertEquals(c.origin().id(), c.id());
                }
            }
            for (WorldPerson w : s.world().people()) {
                Contact c = byPerson.remove(w.id());
                if (w.label().isEmpty()) {
                    assertNull(c, "a contact of a person who is not saved: " + w);
                    continue;
                }
                assertEquals(w.phone() == null ? List.of() : List.of(w.phone().e164()),
                        c.numbers().stream().map(ContactNumber::e164).toList(), w.id());
            }
            assertTrue(byPerson.isEmpty(), "contacts of nobody: " + byPerson.keySet());
        }
    }

    @Test
    void labelsAreTheWorldsLabels() {
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            for (Contact c : s.people().contacts()) {
                s.world().person(c.origin().id()).ifPresent(w -> assertEquals(w.label(), c.label()));
            }
        }
    }

    @Test
    void servicesAreSavedByRoleWithALandline() {
        int calledPractices = 0;
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            for (WorldPlace place : s.world().places()) {
                if (place.kind() != PlaceKind.DOCTOR && place.kind() != PlaceKind.DENTIST) {
                    continue;
                }
                List<Contact> saved = s.people().contacts().stream().filter(c -> c.origin().id().equals(place.id())).toList();
                assertEquals(1, saved.size(), "contacts of " + place);
                Contact c = saved.get(0);
                assertEquals(Labels.roleLabel(place.kind(), LanguagePack.of(s.persona().language())).orElseThrow(), c.label());
                assertEquals(place.name(), c.company());
                assertEquals(1, c.numbers().size());
                assertEquals(PhoneNumber.NumberType.FIXED, c.numbers().get(0).type());
                assertTrue(PHONES.valid(new PhoneNumber(c.numbers().get(0).e164(), PhoneNumber.NumberType.FIXED)), c.toString());
                for (Call call : s.people().calls()) {
                    Event e = s.chronicle().event(call.origin().id()).orElseThrow();
                    if (e.placeId().equals(place.id()) && e.people().isEmpty() && e.kind() != EventKind.DELIVERY
                            && !call.number().isEmpty()) {
                        assertEquals(c.numbers().get(0).e164(), call.number(), "a call with " + place.name());
                        calledPractices++;
                    }
                }
            }
        }
        assertTrue(calledPractices > 0, "no practice was ever called");
    }

    @Test
    void someContactsHaveNoNumber() {
        int without = 0;
        int all = 0;
        for (long n = 0; n < HABIT_SEEDS; n++) {
            Setup s = setup(n);
            for (Contact c : s.people().contacts()) {
                all++;
                if (c.numbers().isEmpty()) {
                    without++;
                    assertEquals(Relation.ACQUAINTANCE, s.world().person(c.origin().id()).orElseThrow().relation(), c.toString());
                }
            }
        }
        assertTrue(without > 0 && without < all / 10, without + " of " + all + " without a number");
    }

    @Test
    void storedFormFollowsTheSavingHabit() {
        Set<Boolean> seen = new HashSet<>();
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            boolean international = s.world().habits().savesInternational();
            seen.add(international);
            for (Contact c : s.people().contacts()) {
                for (ContactNumber num : c.numbers()) {
                    assertEquals(PHONES.stored(new PhoneNumber(num.e164(), num.type()), international != duplicate(c)),
                            num.stored(), c.toString());
                }
            }
        }
        assertEquals(Set.of(true, false), seen, "both habits are needed");
    }

    @Test
    void aDuplicateOnlyWhereTheHabitSaysSo() {
        Set<Boolean> seen = new HashSet<>();
        for (long n = 0; n < HABIT_SEEDS; n++) {
            Setup s = setup(n);
            List<Contact> doubles = s.people().contacts().stream().filter(PeopleSurfaceTest::duplicate).toList();
            seen.add(s.world().habits().duplicateContact());
            assertEquals(s.world().habits().duplicateContact() ? 1 : 0, doubles.size(), "seed " + n);
            List<String> e164 = numbers(s.people()).stream().map(ContactNumber::e164).toList();
            assertEquals(e164.size() - doubles.size(), new HashSet<>(e164).size(), "numbers saved twice");
            for (Contact twice : doubles) {
                Contact first = s.people().contacts().stream().filter(c -> c.id().equals(twice.origin().id())).findFirst()
                        .orElseThrow();
                assertEquals(first.label(), twice.label());
                assertEquals(first.numbers().get(0).e164(), twice.numbers().get(0).e164());
                assertNotEquals(first.numbers().get(0).stored(), twice.numbers().get(0).stored());
                assertNull(twice.birthday(), "a second birthday would be a second calendar entry");
            }
        }
        assertEquals(Set.of(true, false), seen);
    }

    @Test
    void aContactRingtoneIsOneOfTheDeviceAndOnlyByTheHabit() {
        List<String> tones = org.oblivios.decoy.content.TestSetup.device().ringtones();
        String usual = org.oblivios.decoy.content.TestSetup.device().defaultRingtone();
        Set<Boolean> seen = new HashSet<>();
        for (long n = 0; n < HABIT_SEEDS; n++) {
            Setup s = setup(n);
            List<String> set = s.people().contacts().stream().map(Contact::ringtone).filter(java.util.Objects::nonNull).toList();
            seen.add(s.world().habits().contactRingtone());
            assertEquals(s.world().habits().contactRingtone() ? 1 : 0, set.size(), "seed " + n);
            set.forEach(tone -> assertTrue(tones.contains(tone) && !tone.equals(usual), tone));
        }
        assertEquals(Set.of(true, false), seen);
    }

    @Test
    void noOwnNumberIsInvented() {
        for (java.lang.reflect.RecordComponent part : People.class.getRecordComponents()) {
            assertFalse(part.getName().equals("ownNumber"), "the phone's own number is the SIM's, not the generator's");
        }
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            Set<String> ofPeople = new HashSet<>();
            s.world().people().stream().filter(w -> w.phone() != null).forEach(w -> ofPeople.add(w.phone().e164()));
            for (ContactNumber num : numbers(s.people())) {
                assertTrue(num.type() == PhoneNumber.NumberType.FIXED || ofPeople.contains(num.e164()), "a number of nobody: " + num);
            }
        }
    }

    @Test
    void noInventedEmailAddress() {
        for (long n = 0; n < 15; n++) {
            setup(n).people().contacts().forEach(c -> assertEquals(List.of(), c.emails(), c.toString()));
        }
    }

    @Test
    void closePeopleHaveTheirBirthday() {
        int[] close = new int[2];
        int[] far = new int[2];
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            for (Contact c : s.people().contacts()) {
                s.world().person(c.origin().id()).filter(w -> !duplicate(c)).ifPresent(w -> {
                    int[] side = w.closeness() < 10 ? close : far;
                    side[0]++;
                    if (c.birthday() != null) {
                        side[1]++;
                        assertEquals(w.birthDate(), c.birthday());
                    }
                });
            }
        }
        double near = close[1] / (double) close[0];
        double other = far[1] / (double) far[0];
        assertTrue(near > 0.7 && other < 0.3, "close " + near + ", others " + other);
    }

    @Test
    void birthdaysSpreadOverEveryDay() {
        int all = 0;
        int late = 0;
        for (long n = 0; all < 20_000; n++) {
            for (Contact c : setup(n).people().contacts()) {
                if (c.birthday() != null) {
                    all++;
                    if (c.birthday().getDayOfMonth() >= 29) {
                        late++;
                    }
                }
            }
            assertTrue(n < 2_000, "too few birthdays: " + all);
        }
        // days 29 to 31 of the calendar: 11.25 Februaries and long months, 11 and 7 of 365.25 days
        assertEquals(29.25 / 365.25, late / (double) all, 0.01, late + " of " + all);
    }

    @Test
    void creationTimesSpreadOverThePhoneLife() {
        int restored = 0;
        int changed = 0;
        int all = 0;
        int[] quarters = new int[4];
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            Instant start = s.chronicle().phoneStart();
            long life = java.time.Duration.between(start, s.chronicle().now()).toMillis();
            for (Contact c : s.people().contacts()) {
                all++;
                assertFalse(c.created().isBefore(start), "created before the phone: " + c);
                assertFalse(c.changed().isBefore(c.created()), "changed before it was made: " + c);
                assertFalse(c.changed().isAfter(s.chronicle().now()), "changed after now: " + c);
                if (c.changed().isAfter(c.created())) {
                    changed++;
                }
                long after = java.time.Duration.between(start, c.created()).toMillis();
                if (after <= PeopleSurface.RESTORE.toMillis()) {
                    restored++;
                } else {
                    quarters[(int) Math.min(3, after * 4 / life)]++;
                }
            }
        }
        assertTrue(restored > all / 2 && restored < all * 9 / 10, restored + " of " + all + " restored");
        assertTrue(changed > 0 && changed < all / 2, changed + " of " + all + " changed");
        for (int q : quarters) {
            assertTrue(q > 0, "a quarter of the phone's life without a new contact: " + java.util.Arrays.toString(quarters));
        }
    }

    /** A saved number is no bare number in the log: no call or voicemail of it is older than its contact (hostile reading, 2026-12-02). */
    @Test
    void noCallOrVoicemailPredatesItsContact() {
        int checked = 0;
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            java.util.Map<String, Instant> first = new java.util.HashMap<>();
            s.people().calls().forEach(c -> first.merge(c.number(), c.at(), (a, b) -> a.isBefore(b) ? a : b));
            s.people().voicemails().forEach(v -> first.merge(v.fromNumber(), v.at(), (a, b) -> a.isBefore(b) ? a : b));
            for (Contact c : s.people().contacts()) {
                for (ContactNumber number : c.numbers()) {
                    Instant seen = first.get(number.e164());
                    if (seen != null) {
                        checked++;
                        assertFalse(c.created().isAfter(seen), "contact " + c.label() + " made " + c.created() + ", first seen " + seen);
                    }
                }
            }
        }
        assertTrue(checked > 100, "too few saved numbers with a trace: " + checked);
    }

    /** Nobody saves or edits a contact in the middle of the night, and the restore of a new phone is in the daytime. */
    @Test
    void noContactIsMadeOrChangedInASleep() {
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            // the sleep T-ASLEEP judges by: one sleep that holds the moment further than the edge from both its ends
            java.time.Duration edge = org.oblivios.decoy.content.chronicle.Availability.SLEEP_EDGE;
            List<org.oblivios.decoy.content.chronicle.Event> sleeps = s.chronicle().events().stream()
                    .filter(e -> e.kind() == org.oblivios.decoy.content.chronicle.EventKind.SLEEP).toList();
            for (Contact c : s.people().contacts()) {
                for (Instant at : List.of(c.created(), c.changed())) {
                    assertFalse(sleeps.stream().anyMatch(e -> at.isAfter(e.start().plus(edge)) && at.isBefore(e.end().minus(edge))),
                            "contact " + c.label() + " made " + c.created() + " changed " + c.changed() + " in a sleep: " + at
                                    + ", phone from " + s.chronicle().phoneStart() + " to " + s.chronicle().now() + ", sleeps near it: "
                                    + sleeps.stream().filter(e -> e.end().isAfter(at.minus(java.time.Duration.ofHours(30)))
                                            && e.start().isBefore(at.plus(java.time.Duration.ofHours(30))))
                                    .map(e -> e.start() + ".." + e.end()).toList());
                }
            }
        }
    }

    @Test
    void noEventAfterNowOrBeforeThePhoneStart() {
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            People p = s.people();
            List<Instant> all = new ArrayList<>();
            p.calls().forEach(c -> all.add(c.at()));
            p.voicemails().forEach(v -> all.add(v.at()));
            p.threads().forEach(t -> t.messages().forEach(m -> all.add(m.at())));
            for (Instant at : all) {
                assertFalse(at.isAfter(s.chronicle().now()), "event after now: " + at);
                assertFalse(at.isBefore(s.chronicle().phoneStart()), "event before the phone start: " + at);
            }
        }
    }

    @Test
    void sameSeedSamePeople() {
        assertEquals(setup(5).people(), setup(5).people());
    }

    // --- the circle: relation, age and gender of every contact ---

    private static final int YEAR = 2026;

    private static Setup setup(long n, java.util.function.UnaryOperator<PersonaProfile.Builder> f) {
        PersonaInputs in = new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZoneId.of("Europe/Amsterdam"), Locale.forLanguageTag("nl-NL"));
        Persona p = org.oblivios.decoy.content.TestSetup.derive(Seed.of(n, 1), f.apply(PersonaProfile.builder(in)).build(), YEAR);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(11 - i), 60, 10, 8, 1_000_000L));
        }
        org.oblivios.decoy.content.TestSetup.Told told = org.oblivios.decoy.content.TestSetup.tell(p,
                VolumeModel.fromCounts(new VolumeCounts(months), org.oblivios.decoy.content.Draws.of(Seed.of(n, 2))), nl(), NOW, org.oblivios.decoy.content.Draws.of(Seed.of(n, 3)),
                org.oblivios.decoy.content.Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.people(), told.world(), told.chronicle());
    }

    private static List<WorldPerson> of(Setup s, Relation r) {
        return persons(s).stream().filter(w -> w.relation() == r).toList();
    }

    private static int ageOf(WorldPerson w) {
        return YEAR - w.birthDate().getYear();
    }

    @Test
    void parentsAre25To35YearsOlder() {
        boolean seen = false;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, b -> b.birthYear(YEAR - 30).parents(org.oblivios.decoy.content.TestSetup.parents(true)));
            for (WorldPerson c : of(s, Relation.PARENT)) {
                int gap = ageOf(c) - (YEAR - s.persona().birthYear());
                assertTrue(gap >= 25 && gap <= 35, "parent " + gap + " years older");
                seen = true;
            }
        }
        assertTrue(seen, "no parent drawn");
    }

    @Test
    void noParentsWhenParentsAreNotAlive() {
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n, b -> b.parents(org.oblivios.decoy.content.TestSetup.parents(false)).housing(PersonaProfile.Housing.RENT));
            assertTrue(of(s, Relation.PARENT).isEmpty());
            assertTrue(of(s, Relation.STEP_PARENT).isEmpty());
        }
    }

    @Test
    void partnerOnlyWithAPartnerOrMarriage() {
        for (long n = 0; n < 20; n++) {
            assertEquals(1, of(setup(n, b -> b.relationship(PersonaProfile.Relationship.MARRIED).household(2)), Relation.PARTNER).size());
            assertEquals(1, of(setup(n, b -> b.relationship(PersonaProfile.Relationship.PARTNER)), Relation.PARTNER).size());
            assertTrue(of(setup(n, b -> b.relationship(PersonaProfile.Relationship.SINGLE)), Relation.PARTNER).isEmpty());
            assertTrue(of(setup(n, b -> b.relationship(PersonaProfile.Relationship.DIVORCED)), Relation.PARTNER).isEmpty());
        }
    }

    @Test
    void colleaguesOnlyWithAJob() {
        boolean seen = false;
        for (long n = 0; n < 20; n++) {
            for (PersonaProfile.JobKind job : PersonaProfile.JobKind.values()) {
                Setup s = setup(n, b -> b.birthYear(YEAR - 40).job(job).children(List.of()));
                List<WorldPerson> colleagues = of(s, Relation.COLLEAGUE);
                boolean working = job == PersonaProfile.JobKind.OFFICE || job == PersonaProfile.JobKind.SHIFT
                        || job == PersonaProfile.JobKind.SELF_EMPLOYED;
                if (!working) {
                    assertTrue(colleagues.isEmpty(), job + " has colleagues");
                }
                for (WorldPerson c : colleagues) {
                    assertTrue(ageOf(c) >= 20 && ageOf(c) <= 65, "colleague of " + ageOf(c));
                    seen = true;
                }
            }
        }
        assertTrue(seen);
    }

    @Test
    void friendsComeFromTheChosenGroups() {
        Set<PersonaProfile.FriendGroup> chosen = Set.of(PersonaProfile.FriendGroup.SPORT, PersonaProfile.FriendGroup.MUSIC);
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n, b -> b.friendGroups(chosen));
            for (Relation r : List.of(Relation.FRIEND, Relation.BEST_FRIEND, Relation.OLD_FRIEND)) {
                for (WorldPerson c : of(s, r)) {
                    assertTrue(chosen.contains(c.group()), r + " from " + c.group());
                }
            }
            assertTrue(of(s, Relation.BEST_FRIEND).size() <= 1);
            persons(s).stream().filter(c -> c.relation() != Relation.FRIEND && c.relation() != Relation.BEST_FRIEND
                    && c.relation() != Relation.OLD_FRIEND).forEach(c -> assertNull(c.group(), c.relation().name()));
        }
    }

    @Test
    void schoolFriendsAreWithinTwoYears() {
        boolean seen = false;
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n, b -> b.friendGroups(Set.of(PersonaProfile.FriendGroup.SCHOOL, PersonaProfile.FriendGroup.WORK)));
            for (WorldPerson c : persons(s)) {
                if (c.group() == PersonaProfile.FriendGroup.SCHOOL) {
                    assertTrue(Math.abs(ageOf(c) - (YEAR - s.persona().birthYear())) <= 2, "school friend " + ageOf(c) + " for " + (YEAR - s.persona().birthYear()));
                    seen = true;
                } else if (c.group() == PersonaProfile.FriendGroup.WORK) {
                    assertTrue(Math.abs(ageOf(c) - (YEAR - s.persona().birthYear())) <= 8);
                }
            }
        }
        assertTrue(seen);
    }

    @Test
    void circleSizeOrdersFriendCounts() {
        double[] mean = new double[3];
        for (PersonaProfile.CircleSize size : PersonaProfile.CircleSize.values()) {
            int total = 0;
            for (long n = 0; n < 50; n++) {
                Setup s = setup(n, b -> b.circle(size));
                total += of(s, Relation.FRIEND).size() + of(s, Relation.BEST_FRIEND).size() + of(s, Relation.OLD_FRIEND).size();
            }
            mean[size.ordinal()] = total / 50.0;
        }
        assertTrue(mean[0] < mean[1] && mean[1] < mean[2], java.util.Arrays.toString(mean));
    }

    @Test
    void noContactHasAGroupUntilASourceNamesThem() {
        for (long n = 0; n < 10; n++) {
            for (Contact c : setup(n).people().contacts()) {
                assertNull(c.group(), c.label());
            }
        }
    }

    @Test
    void exOnlyFromTwenty() {
        for (long n = 0; n < 30; n++) {
            assertTrue(of(setup(n, b -> b.birthYear(YEAR - 18).relationship(PersonaProfile.Relationship.SINGLE)), Relation.EX_PARTNER).isEmpty());
            assertEquals(1, of(setup(n, b -> b.birthYear(YEAR - 40).relationship(PersonaProfile.Relationship.DIVORCED)), Relation.EX_PARTNER).size());
        }
    }

    @Test
    void dateOnlyWhenSingleOrDivorced() {
        boolean seen = false;
        for (long n = 0; n < 30; n++) {
            assertTrue(of(setup(n, b -> b.relationship(PersonaProfile.Relationship.MARRIED).household(2)), Relation.DATE).isEmpty());
            assertTrue(of(setup(n, b -> b.birthYear(YEAR - 55).relationship(PersonaProfile.Relationship.SINGLE)), Relation.DATE).isEmpty());
            seen |= !of(setup(n, b -> b.birthYear(YEAR - 30).relationship(PersonaProfile.Relationship.SINGLE)), Relation.DATE).isEmpty();
        }
        assertTrue(seen, "a single persona of 30 never has a date");
    }

    @Test
    void inLawsOnlyWithAPartner() {
        boolean seen = false;
        for (long n = 0; n < 20; n++) {
            assertTrue(of(setup(n, b -> b.relationship(PersonaProfile.Relationship.SINGLE)), Relation.IN_LAW).isEmpty());
            seen |= !of(setup(n, b -> b.relationship(PersonaProfile.Relationship.MARRIED).household(2)), Relation.IN_LAW).isEmpty();
        }
        assertTrue(seen);
    }

    @Test
    void housematesOnlyInAHouseShare() {
        for (long n = 0; n < 20; n++) {
            assertTrue(of(setup(n, b -> b.housing(PersonaProfile.Housing.OWN)), Relation.HOUSEMATE).isEmpty());
            assertFalse(of(setup(n, b -> b.housing(PersonaProfile.Housing.HOUSE_SHARE).household(4)), Relation.HOUSEMATE).isEmpty());
        }
    }

    @Test
    void aCountryWithoutNumberDataMakesNoContact() {
        Setup s = setup(1, b -> b);
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> generateFor(s.persona(), org.oblivios.decoy.content.country.Packs.neutral()));
        assertTrue(e.getMessage().contains("no number data for country XX"), e.getMessage());
    }

    @Test
    void teachersAndClassmatesOnlyForPupilsAndStudents() {
        for (long n = 0; n < 20; n++) {
            Setup office = setup(n, b -> b.birthYear(YEAR - 40).job(PersonaProfile.JobKind.OFFICE));
            assertTrue(of(office, Relation.TEACHER).isEmpty() && of(office, Relation.CLASSMATE).isEmpty());
            Setup student = setup(n, b -> b.birthYear(YEAR - 20).job(PersonaProfile.JobKind.STUDENT));
            assertFalse(of(student, Relation.CLASSMATE).isEmpty());
            for (WorldPerson c : of(student, Relation.CLASSMATE)) {
                assertTrue(Math.abs(ageOf(c) - 20) <= 2);
            }
        }
    }

    @Test
    void landlordOnlyWhenRenting() {
        for (long n = 0; n < 20; n++) {
            assertTrue(of(setup(n, b -> b.housing(PersonaProfile.Housing.OWN)), Relation.LANDLORD).isEmpty());
            assertTrue(of(setup(n, b -> b.housing(PersonaProfile.Housing.RENT)), Relation.TENANT).isEmpty());
            assertEquals(1, of(setup(n, b -> b.housing(PersonaProfile.Housing.RENT)), Relation.LANDLORD).size());
        }
    }

    @Test
    void childminderOnlyWithAChildUnderTwelve() {
        boolean seen = false;
        for (long n = 0; n < 30; n++) {
            Setup teen = setup(n, b -> b.birthYear(YEAR - 45).children(org.oblivios.decoy.content.TestSetup.aged(14, 17)));
            assertTrue(of(teen, Relation.CHILDMINDER).isEmpty());
            assertTrue(of(teen, Relation.PARENT_OF_FRIEND).isEmpty());
            seen |= !of(setup(n, b -> b.birthYear(YEAR - 35).children(org.oblivios.decoy.content.TestSetup.aged(5))), Relation.CHILDMINDER).isEmpty();
        }
        assertTrue(seen);
    }

    @Test
    void childrenWithAPhoneAreTenOrOlder() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n, b -> b.birthYear(YEAR - 45).children(org.oblivios.decoy.content.TestSetup.aged(3, 11, 16)));
            List<WorldPerson> children = of(s, Relation.CHILD);
            assertEquals(2, children.size());
            for (WorldPerson c : children) {
                assertTrue(ageOf(c) >= 10);
            }
        }
    }

    /** A grandparent is as much older than either parent as a parent is older than the persona, at least 25 years. */
    @Test
    void grandparentsAreAGenerationAboveEveryParent() {
        boolean seen = false;
        for (long n = 0; n < 60; n++) {
            Setup s = setup(n, b -> b.birthYear(YEAR - 20).parents(org.oblivios.decoy.content.TestSetup.parents(true)));
            for (WorldPerson grand : of(s, Relation.GRANDPARENT)) {
                for (WorldPerson parent : of(s, Relation.PARENT)) {
                    assertTrue(ageOf(grand) - ageOf(parent) >= 25, "grandparent " + ageOf(grand) + ", parent " + ageOf(parent));
                    seen = true;
                }
            }
        }
        assertTrue(seen);
    }

    @Test
    void grandparentsAreAtMost95() {
        boolean seen = false;
        for (long n = 0; n < 60; n++) {
            Setup s = setup(n, b -> b.birthYear(YEAR - 30).parents(org.oblivios.decoy.content.TestSetup.parents(true)));
            for (WorldPerson c : of(s, Relation.GRANDPARENT)) {
                assertTrue(ageOf(c) <= 95, "grandparent of " + ageOf(c));
                seen = true;
            }
            assertTrue(of(setup(n, b -> b.birthYear(YEAR - 40)), Relation.GRANDPARENT).isEmpty());
        }
        assertTrue(seen);
    }
}
