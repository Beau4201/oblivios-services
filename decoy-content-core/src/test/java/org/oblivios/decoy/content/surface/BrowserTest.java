package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleReader;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.check.RuleFixtures;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.data.SiteData.Site;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.ActivityAnswer;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.Transport;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.persona.TripAnswer;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;

/** Task 19: the browser as a view of the chronicle, the persona's habit and the sites read at their own pages. */
class BrowserTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final SiteData SITES = SiteData.load("NL");

    record Setup(Persona persona, World world, Chronicle chronicle, Bundle words, BrowserPlan plan) {}

    static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private static PersonaProfile profile(UnaryOperator<PersonaProfile.Builder> answers) {
        PersonaInputs in = Profiles.inputs();
        PersonaInputs at = new PersonaInputs(in.givenName(), in.familyName(), "utrecht", in.countryCode(), in.zone(), in.locale());
        return answers.apply(PersonaProfile.builder(at).birthYear(1988).gender(Gender.FEMALE).languages(List.of("nl"))
                .transport(Transport.BIKE).children(List.of()).activities(List.of())).build();
    }

    /** An office worker with a trip in the summer and one in the spring. */
    private static PersonaProfile travelling() {
        return profile(b -> b.trips(List.of(
                new TripAnswer(YearMonth.of(2026, 7), 9, "FR", PersonaProfile.TravelMode.CAR),
                new TripAnswer(YearMonth.of(2026, 4), 5, "DE", PersonaProfile.TravelMode.TRAIN)))
                .activities(List.of(new ActivityAnswer(PersonaProfile.ActivityKind.GYM, DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, null))));
    }

    /** A line of each kind of search, each made of one made-up token. */
    private static Bundle searchWords() {
        String text = "#format 1\n#bundle id=search lang=nl gender=FEMALE age=16-99 requires=-\n"
                + "SEARCH_TRIP zzzsearchtrip {PLACE}\nSEARCH_GIFT zzzsearchgift\n";
        return BundleReader.read(new StringReader(text)).bundles().get(0);
    }

    private static Setup setup(long n, PersonaProfile profile, int months, SiteData sites, Bundle words) {
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < months; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(months - 1L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        BrowserPlan plan = BrowserSurface.generate(told.world(), told.chronicle(), sites, words, Draws.of(Seed.of(n, 5)));
        return new Setup(p, told.world(), told.chronicle(), words, plan);
    }

    private static Setup setup(long n) {
        return setup(n, travelling(), 30, SITES, searchWords());
    }

    /** A shop that mails and has no site is never visited, so nothing on the phone shows why it mails (ADR-400). */
    @Test
    void everyShopThatSendsHasASite() {
        for (var shop : nl().senders(org.oblivios.decoy.content.country.SenderKind.SHOP)) {
            assertTrue(SITES.ofCompany(shop.name()).isPresent(), "no site for " + shop.name());
        }
    }

    private static Event event(Setup s, Origin o) {
        return s.chronicle().event(o.id()).orElseThrow(() -> new AssertionError("origin " + o + " is no event"));
    }

    @Test
    void visitsAreCausedByTheStory() {
        int caused = 0;
        int habit = 0;
        for (long n = 0; n < 8; n++) {
            Setup s = setup(n);
            for (Visit v : s.plan().history()) {
                if (v.origin().kind() == Origin.Kind.WORLD) {
                    assertEquals(s.world().self().id(), v.origin().id(), "a habit visit is the persona's own: " + v);
                    habit++;
                } else {
                    Event e = event(s, v.origin());
                    caused++;
                    if (v.transition() != Visit.Transition.GENERATED) {
                        assertTrue(e.traces().contains(Trace.VISIT), "no trace of a visit at " + e.id() + ": " + v);
                        assertEquals(e.company(), SITES.site(v.domain()).orElseThrow().company(), "another company's site: " + v);
                    }
                }
            }
        }
        assertTrue(caused > 20 && habit > 1000, "caused " + caused + ", habit " + habit);
    }

    /** DECOY-R4: the persona's own birthday is an event of the chronicle, but nobody searches a gift for it. */
    @Test
    void noGiftIsSearchedForThePersonsOwnBirthday() {
        int own = 0;
        int gifts = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            String self = s.world().self().id();
            for (Event e : s.chronicle().events()) {
                if (e.kind() == EventKind.BIRTHDAY && e.people().contains(self)) {
                    own++;
                }
            }
            for (Visit v : s.plan().history()) {
                if (v.toString().contains("zzzsearchgift")) {
                    gifts++;
                    assertFalse(event(s, v.origin()).people().contains(self), "a gift is searched for the persona's own birthday: " + v);
                }
            }
        }
        assertTrue(own > 10 && gifts > 5, "own birthdays " + own + ", gift searches " + gifts);
    }

    /** A page is left when the next one opens (hostile reading, 2026-12-02: a visit that outlasted the next visit). */
    @Test
    void noVisitOutlastsTheNextOne() {
        int pairs = 0;
        for (long n = 0; n < 8; n++) {
            List<Visit> history = setup(n).plan().history();
            for (int i = 1; i < history.size(); i++) {
                Visit before = history.get(i - 1);
                Visit next = history.get(i);
                pairs++;
                assertFalse(before.at().plusSeconds(before.seconds()).isAfter(next.at()),
                        "the visit of " + before.at() + " (" + before.seconds() + " s) runs into the one of " + next.at());
            }
        }
        assertTrue(pairs > 1000, "too few visits to judge: " + pairs);
    }

    @Test
    void searchesPrecedeTheirEvents() {
        Site engine = SITES.ofKind(SiteData.Kind.SEARCH).get(0);
        int found = 0;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            for (Visit v : s.plan().history()) {
                if (v.transition() != Visit.Transition.GENERATED) {
                    continue;
                }
                Event e = event(s, v.origin());
                assertTrue(v.at().isBefore(e.start()), "a search after its event: " + v + " " + e.kind());
                assertTrue(e.kind() == EventKind.TRIP || e.kind() == EventKind.BIRTHDAY, e.kind().name());
                assertEquals(engine.domain(), v.domain());
                assertTrue(v.url().startsWith("https://" + engine.host() + "/"), v.url());
                assertTrue(v.url().contains("zzzsearch"), "the words are the bundle's: " + v.url());
                found++;
            }
        }
        assertTrue(found > 5, "searches " + found);
    }

    @Test
    void addressesHaveFormsTheSiteHas() {
        for (long n = 0; n < 8; n++) {
            Setup s = setup(n);
            List<String> found = RuleFixtures.planted(RuleFixtures.with(RuleFixtures.bare(), s.plan())).only("B-ADDRESS").stream()
                    .map(org.oblivios.decoy.content.check.Violation::detail).toList();
            assertEquals(List.of(), found);
            for (Visit v : s.plan().history()) {
                assertFalse(v.title().isBlank(), "a page has a title: " + v);
            }
        }
    }

    @Test
    void sessionsAreBurstsSecondsApart() {
        int visits = 0;
        int close = 0;
        for (long n = 0; n < 8; n++) {
            List<Visit> history = setup(n).plan().history();
            for (int i = 1; i < history.size(); i++) {
                visits++;
                close += Duration.between(history.get(i - 1).at(), history.get(i).at()).compareTo(Duration.ofMinutes(10)) <= 0 ? 1 : 0;
            }
        }
        assertTrue((double) close / visits > 0.4, "visits within ten minutes of the one before: " + close + " of " + visits);
        assertTrue(visits > 4000, "visits " + visits);
    }

    @Test
    void historyIsSkewedAndStaysInTheRetention() {
        for (long n = 0; n < 8; n++) {
            Setup s = setup(n);
            Map<String, Integer> counts = new HashMap<>();
            for (Visit v : s.plan().history()) {
                counts.merge(v.domain(), 1, Integer::sum);
                assertFalse(v.at().isAfter(s.chronicle().now()), "in the future: " + v);
                assertFalse(v.at().isBefore(s.chronicle().now().minus(Duration.ofDays(BrowserSurface.RETENTION_DAYS))), "too old: " + v);
                assertFalse(v.at().isBefore(s.chronicle().phoneStart()), "before the phone: " + v);
            }
            List<Integer> sorted = new ArrayList<>(counts.values());
            sorted.sort(java.util.Comparator.reverseOrder());
            int top3 = sorted.stream().limit(3).mapToInt(Integer::intValue).sum();
            assertTrue(top3 >= 0.5 * s.plan().history().size(), "top three " + top3 + " of " + s.plan().history().size());
        }
    }

    @Test
    void cookiesAreValidWithTheSitesLifetimes() {
        int cookies = 0;
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            Set<String> visited = new HashSet<>();
            s.plan().history().forEach(v -> visited.add(v.domain()));
            for (Cookie c : s.plan().cookies()) {
                Site site = SITES.site(c.domain()).orElseThrow();
                assertTrue(visited.contains(c.domain()), "a cookie of a site never visited: " + c);
                assertTrue(c.expires().isAfter(s.chronicle().now()), "expired: " + c);
                assertFalse(c.created().isAfter(s.chronicle().now()), "set in the future: " + c);
                long days = site.cookies().stream().filter(k -> k.name().equals(c.name())).findFirst().orElseThrow().days();
                assertEquals(Duration.ofDays(days), Duration.between(c.created(), c.expires()), c.toString());
                cookies++;
            }
        }
        assertTrue(cookies > 0, "no persona has a cookie");
    }

    @Test
    void noSessionCookie() {
        for (SiteData.Site site : SITES.all()) {
            site.cookies().forEach(k -> assertTrue(k.days() >= 1, site.domain() + " " + k));
        }
        for (long n = 0; n < 8; n++) {
            for (Cookie c : setup(n).plan().cookies()) {
                assertTrue(Duration.between(c.created(), c.expires()).compareTo(Duration.ofDays(1)) >= 0, c.toString());
            }
        }
    }

    @Test
    void aSiteWithoutAPublishedListHasNoCookies() {
        for (long n = 0; n < 15; n++) {
            for (Cookie c : setup(n).plan().cookies()) {
                assertFalse(SITES.site(c.domain()).orElseThrow().cookies().isEmpty(), c.toString());
            }
        }
    }

    @Test
    void bookmarksAreHomePagesOfSites() {
        int saved = 0;
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            for (Bookmark b : s.plan().bookmarks()) {
                assertTrue(SITES.all().stream().anyMatch(x -> b.url().equals(x.url(x.home(), "")) && b.title().equals(x.home().title())), b.toString());
                assertEquals(Origin.world(s.world().self().id()), b.origin());
                saved++;
            }
        }
        assertTrue(saved > 0, "no persona saved a page");
    }

    @Test
    void openTabsAreRecentAddresses() {
        for (long n = 0; n < 8; n++) {
            Setup s = setup(n);
            Set<String> recent = new HashSet<>();
            s.plan().history().stream().filter(v -> !v.at().isBefore(s.chronicle().now().minus(Duration.ofDays(2)))).forEach(v -> recent.add(v.url()));
            assertTrue(s.plan().openTabs().size() <= 3);
            assertEquals(s.plan().openTabs().size(), new HashSet<>(s.plan().openTabs()).size(), "a tab twice");
            s.plan().openTabs().forEach(t -> assertTrue(recent.contains(t), "a tab not visited in two days: " + t));
        }
    }

    @Test
    void aCompanyWithoutASiteLeavesNoVisit() {
        String only = """
                # source: test
                # licence: test
                # version: test
                site.nu.nl.kind=NEWS
                site.nu.nl.forms=/
                site.nu.nl.title=home
                """;
        SiteData one = SiteData.parse("test", only);
        for (long n = 0; n < 4; n++) {
            Setup s = setup(n, travelling(), 30, one, searchWords());
            s.plan().history().forEach(v -> assertEquals("nu.nl", v.domain(), v.toString()));
            assertTrue(s.plan().history().stream().noneMatch(v -> v.transition() == Visit.Transition.GENERATED), "no search engine, no search");
        }
    }

    @Test
    void aBundleWithoutSearchLinesLeavesNoSearch() {
        String text = "#format 1\n#bundle id=none lang=nl gender=FEMALE age=16-99 requires=-\nCALENDAR_BIRTHDAY zzznone {PERSON}\n";
        Bundle none = BundleReader.read(new StringReader(text)).bundles().get(0);
        for (long n = 0; n < 4; n++) {
            Setup s = setup(n, travelling(), 30, SITES, none);
            assertTrue(s.plan().history().stream().noneMatch(v -> v.transition() == Visit.Transition.GENERATED));
        }
    }

    @Test
    void sitesFollowThePersona() {
        Map<Set<String>, Integer> sets = new HashMap<>();
        int personas = 300;
        for (long n = 0; n < personas; n++) {
            Set<String> domains = new TreeSet<>();
            setup(n, profile(b -> b), 12, SITES, searchWords()).plan().history().forEach(v -> domains.add(v.domain()));
            sets.merge(domains, 1, Integer::sum);
        }
        int most = sets.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        assertTrue(most <= personas / 2, "one set of sites in " + most + " of " + personas + " personas");
        assertTrue(sets.size() > 20, "sets " + sets.size());
    }

    @Test
    void aSiteFileThatBreaksTheFormIsRefused() {
        String head = "# source: test\n# licence: test\n# version: test\n";
        assertThrows(IllegalStateException.class, () -> SiteData.parse("t", head + "site.a.nl.kind=NEWS\nsite.a.nl.forms=/\n"));
        assertThrows(IllegalStateException.class, () -> SiteData.parse("t", head + "site.a.nl.kind=NEWS\nsite.a.nl.forms=nopath\nsite.a.nl.title=x\n"));
        assertThrows(IllegalStateException.class, () -> SiteData.parse("t",
                head + "site.a.nl.kind=NEWS\nsite.a.nl.forms=/\nsite.a.nl.title=x\nsite.a.nl.cookies=id:0\n"));
        assertThrows(IllegalStateException.class, () -> SiteData.parse("t", head + "site.a.nl.kind=NEWS\nsite.a.nl.forms=/{id}\nsite.a.nl.title=x\n"));
    }

    @Test
    void everyInterestOfASiteIsAnInterestOfThePack() {
        Set<String> names = DataSet.of("NL").interests().names();
        int named = 0;
        for (Site s : SITES.all()) {
            for (String i : s.interests()) {
                assertTrue(names.contains(i), s.domain() + " names the interest '" + i + "', which the pack does not hold");
                named++;
            }
        }
        assertTrue(named > 30, "interests with a site: " + named);
    }

    @Test
    void theInterestsOfASiteAreRead() {
        String head = "# source: test\n# licence: test\n# version: test\n";
        String site = "site.a.nl.kind=FEDERATION\nsite.a.nl.forms=/\nsite.a.nl.title=x\n";
        SiteData one = SiteData.parse("t", head + site + "site.a.nl.interests=Tennis|Golf\n");
        assertEquals(Set.of("Tennis", "Golf"), one.site("a.nl").orElseThrow().interests());
        assertEquals(List.of("a.nl"), one.ofInterest("golf").stream().map(Site::domain).toList());
        assertEquals(List.of(), one.ofInterest("Hockey"));
        assertThrows(IllegalStateException.class, () -> SiteData.parse("t", head + site + "site.a.nl.interests=Tennis||Golf\n"));
    }

    @Test
    void aSiteOfAnInterestIsAHabitSiteOnlyOfWhoHasTheInterest() {
        Site tennis = SITES.site("knltb.nl").orElseThrow();
        assertTrue(tennis.interests().contains("Tennis"));
        int with = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, profile(b -> b.interests(Set.of("Tennis"))), 12, SITES, searchWords());
            with += s.plan().history().stream().anyMatch(v -> v.domain().equals(tennis.domain())) ? 1 : 0;
            Setup none = setup(n, profile(b -> b.interests(Set.of("cooking"))), 12, SITES, searchWords());
            assertTrue(none.plan().history().stream().noneMatch(v -> v.domain().equals(tennis.domain())), "seed " + n);
        }
        assertTrue(with > 0, "no persona with the interest visits its federation's site");
        assertTrue(with < 40, "every persona with the interest visits it: " + with);
    }

    @Test
    void sameSeedSamePlan() {
        assertEquals(setup(6).plan(), setup(6).plan());
    }
}
