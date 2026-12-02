// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.check.RuleFixtures;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;

/** Task 22: the apps, the usage trail and the notifications as views of the chronicle. */
class TraceSurfacesTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final String MESSAGING = "com.android.messaging";
    private static final String CALENDAR = "com.android.calendar";
    private static final List<AppSpec> PICKED = List.of(new AppSpec("org.example.chat", "chat.example.org", true),
            new AppSpec("org.example.shop", "shop.example.org", true), new AppSpec("org.example.notes", "notes.example.org", false));
    /** Values as the image holds them: a version for two of the three picked apps, strings for two of the notifying apps. */
    private static final DeviceFacts FACTS = new DeviceFacts("Test Phone", "Test Phone",
            Map.of("org.example.chat", "3.1.4", "org.example.shop", "1.0.2"), List.of("Tone"), "Tone",
            Map.of(MESSAGING, List.of("String A", "String B"), CALENDAR, List.of("String C")), Map.of(), 1080, 2400);

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private static TestSetup.Told told(long n) {
        Persona p = TestSetup.derive(Seed.of(n, 1), PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZONE,
                Locale.forLanguageTag("nl-NL"))), 2026);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29 - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        return TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(months), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
    }

    @Test
    void versionsAreReadFromTheDevice() {
        AppsPlan plan = AppsSurface.generate(told(1).world(), PICKED, FACTS);
        assertEquals(2, plan.apps().size());
        plan.apps().forEach(a -> assertEquals(FACTS.appVersions().get(a.pkg()), a.version(), a.pkg()));
    }

    @Test
    void noVersionNoEntry() {
        AppsPlan plan = AppsSurface.generate(told(1).world(), PICKED, FACTS);
        assertFalse(plan.apps().stream().anyMatch(a -> a.pkg().equals("org.example.notes")), "the image holds no version of it");
    }

    @Test
    void everyActionHasItsAppSession() {
        int actions = 0;
        for (long n = 0; n < 15; n++) {
            Chronicle c = told(n).chronicle();
            Set<String> stays = new HashSet<>();
            UsageSurface.generate(c, PICKED).sessions().forEach(s -> stays.add(s.origin().id() + "/" + s.pkg()));
            for (Event e : c.events()) {
                if (!UsageSurface.leavesStay(e, c)) {
                    continue;
                }
                for (Trace t : e.traces()) {
                    String pkg = SystemApps.opens(t).orElse(null);
                    if (pkg != null) {
                        actions++;
                        assertTrue(stays.contains(e.id() + "/" + pkg), e.kind() + " " + t + " of " + e.id() + " has no stay in " + pkg);
                    }
                }
            }
        }
        assertTrue(actions > 0, "no event of any chronicle opens an app: the test holds nothing");
    }

    @Test
    void everyStayNamesItsEvent() {
        for (long n = 0; n < 15; n++) {
            Chronicle c = told(n).chronicle();
            for (UsageSession s : UsageSurface.generate(c, PICKED).sessions()) {
                assertEquals(Origin.Kind.EVENT, s.origin().kind());
                Event e = c.event(s.origin().id()).orElseThrow(() -> new AssertionError("no event " + s.origin().id()));
                // the app opens a moment before the action is logged: never at the very millisecond of the call or the visit
                assertFalse(s.start().isAfter(e.start()), s.pkg() + " opens after " + e.id());
                assertFalse(s.start().isBefore(e.start().minusSeconds(10)), s.pkg() + " opens long before " + e.id());
                assertTrue(s.start().isBefore(e.start()) || s.start().equals(UsageSurface.windowStart(c)),
                        s.pkg() + " opens at the very instant of " + e.id() + ": " + e.start());
            }
        }
    }

    /** A courier rings at the door while the persona sleeps: nothing the persona does, so no app is opened (T-ASLEEP). */
    @Test
    void noStayInASleep() {
        Event night = RuleFixtures.event("night", EventKind.SLEEP, RuleFixtures.ago(3, 0), RuleFixtures.ago(3, -8));
        Event rung = RuleFixtures.caused("rung", EventKind.DELIVERY, RuleFixtures.ago(3, -4), "Carrier", Origin.world("self"), Trace.CALL);
        Event awake = RuleFixtures.caused("awake", EventKind.DELIVERY, RuleFixtures.ago(2, -4), "Carrier", Origin.world("self"), Trace.CALL);
        List<UsageSession> sessions = UsageSurface.generate(RuleFixtures.chronicle(night, rung, awake), List.of()).sessions();
        assertEquals(List.of("awake"), sessions.stream().map(s -> s.origin().id()).toList());
    }

    @Test
    void usageStaysInTheRetainedWindow() {
        for (long n = 0; n < 15; n++) {
            Chronicle c = told(n).chronicle();
            UsagePlan plan = UsageSurface.generate(c, PICKED);
            for (UsageSession s : plan.sessions()) {
                assertFalse(s.start().isAfter(c.now()));
                assertFalse(s.start().isBefore(c.now().minus(Duration.ofDays(UsageSurface.WINDOW_DAYS))), "older than the window");
                assertFalse(s.start().isBefore(c.phoneStart()));
                assertTrue(s.seconds() >= UsageSurface.MIN_SECONDS && s.seconds() <= UsageSurface.MAX_SECONDS, "" + s.seconds());
            }
            plan.lastUsed().forEach((pkg, last) -> assertFalse(last.isAfter(c.now()), pkg));
        }
    }

    @Test
    void notificationsOnlyWithTheAppsOwnStrings() {
        int seen = 0;
        for (long n = 0; n < 15; n++) {
            Chronicle c = told(n).chronicle();
            for (NotificationRecord r : TracesSurface.generate(c, FACTS, Draws.of(Seed.of(n, 5))).notifications()) {
                seen++;
                assertTrue(FACTS.notificationStrings().get(r.pkg()).contains(r.title()), r.pkg() + ": " + r.title());
                Event e = c.event(r.origin().id()).orElseThrow();
                assertTrue(TracesSurface.notifying(e).contains(r.pkg()));
                assertFalse(r.at().isAfter(c.now()));
                assertFalse(r.at().isBefore(c.now().minus(Duration.ofDays(TracesSurface.KEPT_DAYS))));
            }
        }
        assertTrue(seen > 0, "no event of any chronicle notifies: the test holds nothing");
    }

    @Test
    void noneWithoutStrings() {
        DeviceFacts bare = new DeviceFacts("Test Phone", "Test Phone", Map.of(), List.of("Tone"), "Tone", Map.of(), Map.of(), 1080, 2400);
        for (long n = 0; n < 15; n++) {
            assertEquals(List.of(), TracesSurface.generate(told(n).chronicle(), bare, Draws.of(Seed.of(n, 5))).notifications());
        }
    }

    @Test
    void sameSeedSamePlans() {
        TestSetup.Told a = told(6);
        TestSetup.Told b = told(6);
        assertEquals(UsageSurface.generate(a.chronicle(), PICKED), UsageSurface.generate(b.chronicle(), PICKED));
        assertEquals(AppsSurface.generate(a.world(), PICKED, FACTS), AppsSurface.generate(b.world(), PICKED, FACTS));
        assertEquals(TracesSurface.generate(a.chronicle(), FACTS, Draws.of(Seed.of(6, 5))),
                TracesSurface.generate(b.chronicle(), FACTS, Draws.of(Seed.of(6, 5))));
    }
}
