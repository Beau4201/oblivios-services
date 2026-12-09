// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;

/**
 * ADR-434: the interval files of the old phone, planned the way the usage stats service of the platform makes them
 * ({@code UserUsageStatsService.loadActiveStats}: files that begin at the first use after the one before expired, at no
 * round time, and last 1, 7, 30 and 365 days).
 */
class UsageRestoreTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final long[] LENGTH_DAYS = {1, 7, 30, 365};
    private static final long[] KEEP_DAYS = {10, 28, 180, 730};
    private static final List<AppSpec> PICKED = List.of(new AppSpec("org.example.chat", "chat.example.org", true),
            new AppSpec("org.example.shop", "shop.example.org", true));

    private record Run(Chronicle chronicle, UsagePlan stays, UsageRestore restore) {}

    private static Run run(long n) {
        return run(n, null);
    }

    /** A story of the seed; {@code installed} null means every package of its sessions. */
    private static Run run(long n, Set<String> installed) {
        Persona p = TestSetup.derive(Seed.of(n, 1), PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZONE,
                Locale.forLanguageTag("nl-NL"))), 2026);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29 - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(months), Draws.of(Seed.of(n, 2))),
                Packs.forDevice("NL", ZONE, Locale.ROOT).pack(), NOW, Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        Chronicle c = told.chronicle();
        UsagePlan stays = UsageSurface.generate(c, PICKED, told.people().calls(), List.of());
        Set<String> held = installed != null ? installed : stays.sessions().stream().map(UsageSession::pkg).collect(Collectors.toSet());
        return new Run(c, stays, UsageSurface.restore(c, stays.sessions(), held, c.now(), Draws.of(Seed.of(n, 6))));
    }

    private static List<RestoredInterval> of(UsageRestore r, int type) {
        return r.intervals().stream().filter(i -> i.type() == type).sorted(Comparator.comparing(RestoredInterval::begin)).toList();
    }

    private static Instant cutoff(Run r) {
        return r.chronicle().now().atZone(ZONE).toLocalDate().atStartOfDay(ZONE).toInstant();
    }

    @Test
    void reachIsThatOfABackup() {
        int[] most = {11, 5, 7, 3};
        for (long n = 1; n <= 4; n++) {
            Run r = run(n);
            assertFalse(r.restore().intervals().isEmpty(), "seed " + n);
            for (int type = 0; type <= 3; type++) {
                assertTrue(of(r.restore(), type).size() <= most[type], "type " + type);
            }
            for (RestoredInterval i : r.restore().intervals()) {
                assertFalse(i.end().isAfter(cutoff(r)), "no interval ends after the day before the set-up: " + i.type() + " " + i.end());
                assertFalse(i.begin().isBefore(cutoff(r).minus(Duration.ofDays(KEEP_DAYS[i.type()]))),
                        "type " + i.type() + " begins " + i.begin() + ", before the platform keeps it");
            }
        }
    }

    @Test
    void everyTypeIsThere() {
        Run r = run(1);
        for (int type = 0; type <= 3; type++) {
            assertFalse(of(r.restore(), type).isEmpty(), "type " + type);
        }
    }

    @Test
    void aFileFollowsTheOneBeforeItAndLastsItsLength() {
        Run r = run(2);
        for (int type = 0; type <= 3; type++) {
            List<RestoredInterval> list = of(r.restore(), type);
            for (int i = 0; i + 1 < list.size(); i++) {
                assertEquals(list.get(i).end(), list.get(i + 1).begin(), "type " + type + " at " + list.get(i).begin());
                assertFalse(list.get(i + 1).begin().isBefore(list.get(i).begin().plus(Duration.ofDays(LENGTH_DAYS[type]))),
                        "type " + type + " at " + list.get(i).begin() + " is shorter than its length");
            }
            list.forEach(i -> assertTrue(i.begin().isBefore(i.end())));
        }
    }

    @Test
    void filesBeginAtNoRoundTime() {
        Run r = run(1);
        long round = of(r.restore(), RestoredInterval.DAILY).stream()
                .filter(i -> i.begin().atZone(ZONE).toLocalTime().toSecondOfDay() == 0).count();
        assertTrue(round <= 1, "a platform file begins at the first use of its day, not at midnight: " + round + " of them do");
    }

    @Test
    void everyOtherTypeBeginsAtADailyRollover() {
        Run r = run(1);
        Set<Instant> daily = new HashSet<>();
        of(r.restore(), RestoredInterval.DAILY).forEach(i -> daily.add(i.begin()));
        for (int type = 1; type <= 3; type++) {
            for (RestoredInterval i : of(r.restore(), type)) {
                // a daily file older than the 10 kept is pruned, so a weekly, monthly or yearly one may begin at a rollover of those
                if (!i.begin().isBefore(cutoff(r).minus(Duration.ofDays(KEEP_DAYS[0])))) {
                    assertTrue(daily.contains(i.begin()), "type " + type + " begins at " + i.begin());
                }
            }
        }
    }

    @Test
    void onlyInstalledPackages() {
        Set<String> all = run(3).stays().sessions().stream().map(UsageSession::pkg).collect(Collectors.toSet());
        assertTrue(all.size() >= 2, "a story with one app cannot tell");
        String left = all.stream().sorted().findFirst().orElseThrow();
        Set<String> held = new HashSet<>(all);
        held.remove(left);
        Run r = run(3, held);
        for (RestoredInterval i : r.restore().intervals()) {
            for (PackageTotal t : i.totals()) {
                assertTrue(held.contains(t.pkg()), t.pkg());
                assertNotEquals(left, t.pkg());
            }
        }
    }

    @Test
    void noPackageWithoutAStory() {
        for (long n = 1; n <= 3; n++) {
            Run r = run(n);
            Set<String> story = r.stays().sessions().stream().map(UsageSession::pkg).collect(Collectors.toSet());
            for (RestoredInterval i : r.restore().intervals()) {
                i.totals().forEach(t -> assertTrue(story.contains(t.pkg()), t.pkg()));
                assertFalse(i.totals().isEmpty(), "an interval with no use has no file");
            }
        }
    }

    @Test
    void lastUsedInsideItsIntervalAndWithinTheTotal() {
        for (long n = 1; n <= 3; n++) {
            for (RestoredInterval i : run(n).restore().intervals()) {
                for (PackageTotal t : i.totals()) {
                    assertFalse(t.lastUsed().isBefore(i.begin()), t.pkg() + " " + t.lastUsed());
                    assertFalse(t.lastUsed().isAfter(i.end()), t.pkg() + " " + t.lastUsed());
                    assertTrue(t.foregroundMillis() > 0 && t.launches() >= 0, t.pkg());
                    assertTrue(t.foregroundMillis() <= Duration.between(i.begin(), i.end()).toMillis(), t.pkg());
                }
            }
        }
    }

    @Test
    void lastUsedNeverAfterTheEndOfTheNewestStay() {
        Run r = run(1);
        for (RestoredInterval i : r.restore().intervals()) {
            for (PackageTotal t : i.totals()) {
                Instant newest = r.stays().sessions().stream().filter(s -> s.pkg().equals(t.pkg()))
                        .map(s -> s.start().plusSeconds(s.seconds())).max(Comparator.naturalOrder()).orElseThrow();
                assertFalse(t.lastUsed().isAfter(newest), t.pkg());
            }
        }
    }

    @Test
    void totalsAgreeAcrossTypes() {
        Run r = run(1);
        for (RestoredInterval week : of(r.restore(), RestoredInterval.WEEKLY)) {
            for (PackageTotal w : week.totals()) {
                long days = of(r.restore(), RestoredInterval.DAILY).stream()
                        .filter(d -> !d.begin().isBefore(week.begin()) && !d.end().isAfter(week.end()))
                        .flatMap(d -> d.totals().stream()).filter(t -> t.pkg().equals(w.pkg())).mapToLong(PackageTotal::foregroundMillis).sum();
                assertTrue(days <= w.foregroundMillis(), w.pkg() + " " + days + " > " + w.foregroundMillis());
            }
        }
    }

    @Test
    void aFileInTheWindowIsThatOfItsSessions() {
        Run r = run(1);
        RestoredInterval daily = of(r.restore(), RestoredInterval.DAILY).get(0);
        for (PackageTotal t : daily.totals()) {
            long seconds = r.stays().sessions().stream().filter(s -> s.pkg().equals(t.pkg()) && !s.start().isBefore(daily.begin())
                    && s.start().isBefore(daily.end())).mapToLong(UsageSession::seconds).sum();
            assertEquals(seconds * 1000, t.foregroundMillis(), t.pkg());
        }
    }

    @Test
    void sameSeedSameRestore() {
        assertEquals(run(5).restore(), run(5).restore());
    }

    @Test
    void anotherSeedAnotherYear() {
        Run a = run(5);
        Run b = run(6);
        assertNotEquals(of(a.restore(), RestoredInterval.YEARLY), of(b.restore(), RestoredInterval.YEARLY));
    }
}
