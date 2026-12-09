package org.oblivios.decoy.content.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.surface.BrowserPlan;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.PackageTotal;
import org.oblivios.decoy.content.surface.RestoredInterval;
import org.oblivios.decoy.content.surface.SystemApps;
import org.oblivios.decoy.content.surface.UsagePlan;
import org.oblivios.decoy.content.surface.UsageRestore;
import org.oblivios.decoy.content.surface.UsageSession;
import org.oblivios.decoy.content.surface.UsageSurface;
import org.oblivios.decoy.content.surface.Visit;

/** {@code T-USAGE} over a chronicle with no event: the calls, the visits and the stays are the only things it holds. */
class UsageRuleTest {
    private static final Instant AT = RuleFixtures.ago(3, 0);

    private static Call call(CallType type, int seconds) {
        return RuleFixtures.call(RuleFixtures.number(1), AT, seconds, type);
    }

    private static Visit visit() {
        return RuleFixtures.visit("nu.nl", "https://www.nu.nl/", AT);
    }

    private static UsageSession stay(String pkg, Instant start, int seconds) {
        return new UsageSession(start, seconds, pkg, Origin.world("self"));
    }

    /** What {@code T-USAGE} reports on a phone with these calls, these visits and these stays. */
    private static List<String> reported(List<Call> calls, List<Visit> visits, UsageSession... stays) {
        var plan = RuleFixtures.with(RuleFixtures.bare(), RuleFixtures.chronicle(), RuleFixtures.people(List.of(), calls, List.of()),
                new BrowserPlan(visits, List.of(), List.of(), List.of()), new UsagePlan(List.of(stays), Map.of()));
        return RuleFixtures.planted(plan).only("T-USAGE").stream().map(Violation::detail).toList();
    }

    /** What {@code T-USAGE} reports on a trail with no stay that holds this restore; the package was last used at {@code last}. */
    private static List<String> reportedRestore(RestoredInterval interval, Instant last) {
        var plan = RuleFixtures.with(RuleFixtures.bare(), RuleFixtures.chronicle(), new UsagePlan(List.of(stay("org.example.chat", last, 10)),
                Map.of("org.example.chat", last), new UsageRestore(List.of(interval))));
        return RuleFixtures.planted(plan).only("T-USAGE").stream().map(Violation::detail).toList();
    }

    private static RestoredInterval daily(Instant begin, Instant end, Instant lastUsed) {
        return new RestoredInterval(RestoredInterval.DAILY, begin, end, List.of(new PackageTotal("org.example.chat", 60_000, lastUsed, 1)));
    }

    @Test
    void aRestoreInsideItsBoundsPasses() {
        assertEquals(List.of(), reportedRestore(daily(AT.minusSeconds(7_200), AT.minusSeconds(3_600), AT.minusSeconds(4_000)), AT));
    }

    @Test
    void aRestoredIntervalAfterTheSetUpIsReported() {
        List<String> found = reportedRestore(daily(AT, RuleFixtures.chronicle().now().plusSeconds(60), AT), AT);
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("after the set-up"), found.get(0));
    }

    @Test
    void aRestoredLastUseOutsideItsIntervalIsReported() {
        List<String> found = reportedRestore(daily(AT.minusSeconds(7_200), AT.minusSeconds(3_600), AT.minusSeconds(3_000)), AT);
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("outside its restored interval"), found.get(0));
    }

    @Test
    void aRestoredLastUseAfterTheTrailsOwnIsReported() {
        List<String> found = reportedRestore(daily(AT.minusSeconds(7_200), AT.minusSeconds(3_600), AT.minusSeconds(4_000)), AT.minusSeconds(5_000));
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("after its last use in the trail"), found.get(0));
    }

    @Test
    void aCallMadeWithItsStayPasses() {
        assertEquals(List.of(), reported(List.of(call(CallType.OUTGOING, 60)), List.of(), stay(SystemApps.DIALER, AT.minusSeconds(5), 65)));
    }

    @Test
    void aCallMadeWithNoStayIsReported() {
        List<String> found = reported(List.of(call(CallType.OUTGOING, 60)), List.of());
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("has no stay of the dialer"), found.get(0));
    }

    /** Hostile reading 2026-12-03: the dialer opened 4 to 6 seconds before incoming calls. */
    @Test
    void aDialerThatOpensBeforeACallThatArrivedIsReported() {
        List<String> found = reported(List.of(call(CallType.INCOMING, 90)), List.of(), stay(SystemApps.DIALER, AT.minusSeconds(5), 95));
        assertEquals(2, found.size(), "" + found);
        assertTrue(found.stream().anyMatch(m -> m.contains("answered")), "" + found);
        assertTrue(found.stream().anyMatch(m -> m.contains("with no call made after it or answered before it")), "" + found);
    }

    @Test
    void aCallAnsweredWithItsStayPasses() {
        assertEquals(List.of(), reported(List.of(call(CallType.INCOMING, 90)), List.of(), stay(SystemApps.DIALER, AT.plusMillis(900), 90)));
    }

    /** Hostile reading 2026-12-03: the dialer opened before missed and blocked calls. */
    @Test
    void aStayOfTheDialerForACallNobodyTookIsReported() {
        for (CallType type : List.of(CallType.MISSED, CallType.REJECTED, CallType.BLOCKED)) {
            List<String> found = reported(List.of(call(type, 0)), List.of(), stay(SystemApps.DIALER, AT.minusSeconds(5), 10));
            assertEquals(1, found.size(), type + " " + found);
        }
        assertEquals(List.of(), reported(List.of(call(CallType.MISSED, 0)), List.of()));
    }

    /** Hostile reading 2026-12-03: browser visits with no browser session. */
    @Test
    void aVisitNeedsTheBrowserOpenBeforeIt() {
        assertEquals(List.of(), reported(List.of(), List.of(visit()), stay(SystemApps.BROWSER, AT.minusSeconds(4), 14)));
        List<String> found = reported(List.of(), List.of(visit()));
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("a page visit"), found.get(0));
        // a stay that opens after the visit, or 30 seconds before it, is not the visit's
        // the visit is reported, and so is the stay that has nothing behind it
        assertEquals(2, reported(List.of(), List.of(visit()), stay(SystemApps.BROWSER, AT.plusSeconds(2), 14)).size());
        assertEquals(2, reported(List.of(), List.of(visit()), stay(SystemApps.BROWSER, AT.minusSeconds(30), 14)).size());
    }

    /** Hostile reading 2026-12-03: camera and calendar both in front for 900 seconds. */
    @Test
    void twoAppsInFrontAtOnceAreReported() {
        // two apps that need no action behind them in this rule (a camera needs a photo of its event)
        List<String> found = reported(List.of(), List.of(), stay("org.example.chat", AT, 900), stay(SystemApps.CALENDAR, AT.plusSeconds(3), 900));
        assertEquals(1, found.size(), "" + found);
        assertTrue(found.get(0).contains("in front"), found.get(0));
        // one second of overlap is the cut in whole seconds
        assertEquals(List.of(), reported(List.of(), List.of(), stay("org.example.chat", AT, 11), stay(SystemApps.CALENDAR, AT.plusSeconds(10), 10)));
    }

    @Test
    void theRuleKeepsTheDistanceTheGeneratorKeeps() {
        assertTrue(UsageSurface.OPENS_LEAD.toSeconds() >= 9, "the generator opens an app up to 9 seconds before the action");
        assertTrue(UsageSurface.ANSWER_LAG.toMillis() >= 2_000, "and the dialer up to 2 seconds after an answered call");
    }
}
