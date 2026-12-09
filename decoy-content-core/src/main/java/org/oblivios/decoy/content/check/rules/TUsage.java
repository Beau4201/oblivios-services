// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.NotificationRecord;
import org.oblivios.decoy.content.surface.PackageTotal;
import org.oblivios.decoy.content.surface.RestoredInterval;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.surface.SystemApps;
import org.oblivios.decoy.content.surface.TracesSurface;
import org.oblivios.decoy.content.surface.UsageSession;
import org.oblivios.decoy.content.surface.UsageSurface;
import org.oblivios.decoy.content.surface.Visit;

/**
 * {@code T-USAGE}: the usage trail and what the persona did do not agree. An action of the persona in the days of the
 * trail has no stay in the app that shows it, or a stay has no action behind it, or two apps are in front at once, or a
 * notification's event does not notify.
 * <ul>
 * <li>A call made has a stay of the dialer that opens up to {@link UsageSurface#OPENS_LEAD} before it, a call answered one
 * that opens up to {@link UsageSurface#ANSWER_LAG} after it, and no other stay of the dialer exists: the persona cannot have
 * opened the dialer before a call that arrived, or for one that was missed, rejected or blocked.</li>
 * <li>A page visit and a message sent have a stay of the browser or of the messaging app that opens up to
 * {@link UsageSurface#OPENS_LEAD} before them; a message may also lie in a stay of the messaging app that is still in
 * front.</li>
 * <li>No other stay of the messaging app exists, and no other stay of the browser but one of an event that opens it (a
 * search, a download). A stay of the camera is one of an event of which the gallery holds a photo.</li>
 * <li>A photo taken that names an event has a stay in the camera of that event; an event longer than
 * {@link UsageSurface#MAX_EVENT} makes no stay.</li>
 * <li>A stay ends where the next begins, within {@link UsageSurface#OVERLAP}.</li>
 * <li>The restored interval files end before the set-up, and a package in one is last used inside its interval and never
 * after its last use in the trail.</li>
 * </ul>
 * Only a photo that names an event is judged by its event ({@code G-ORIGIN} holds the others). An alarm has no moment of
 * its own, so it is not judged.
 */
public final class TUsage implements OriginRule {
    @Override
    public String id() {
        return "T-USAGE";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        Chronicle c = story.chronicle();
        Availability availability = c.availability();
        List<UsageSession> sessions = v.usage().sessions().stream().sorted(Comparator.comparing(UsageSession::start)).toList();
        Set<String> stays = new HashSet<>();
        NavigableSet<Instant> dialer = new TreeSet<>();
        NavigableSet<Instant> browser = new TreeSet<>();
        NavigableSet<Instant> messaging = new TreeSet<>();
        NavigableMap<Instant, Instant> inFront = new TreeMap<>();
        for (UsageSession s : sessions) {
            stays.add(s.origin().id() + "/" + s.pkg());
            if (s.pkg().equals(SystemApps.DIALER)) {
                dialer.add(s.start());
            } else if (s.pkg().equals(SystemApps.BROWSER)) {
                browser.add(s.start());
            } else if (s.pkg().equals(SystemApps.MESSAGING)) {
                messaging.add(s.start());
                inFront.put(s.start(), s.start().plusSeconds(s.seconds()));
            }
        }
        calls(v, c, availability, dialer, out);
        restored(v, c, out);
        NavigableSet<Instant> visited = new TreeSet<>();
        for (Visit visit : v.browser().history()) {
            visited.add(visit.at());
            if (UsageSurface.leavesStayAt(visit.at(), c, availability) && !opens(browser, visit.at())) {
                out.add(new Violation(id(), "a page visit at " + visit.at() + " has no stay in " + SystemApps.BROWSER + " that opens before it"));
            }
        }
        NavigableSet<Instant> sent = new TreeSet<>();
        for (SmsThread t : v.people().threads()) {
            for (SmsMessage m : t.messages()) {
                if (m.incoming()) {
                    continue;
                }
                sent.add(m.at());
                Map.Entry<Instant, Instant> stay = inFront.floorEntry(m.at());
                if (UsageSurface.leavesStayAt(m.at(), c, availability) && !opens(messaging, m.at())
                        && (stay == null || m.at().isAfter(stay.getValue()))) {
                    out.add(new Violation(id(), "a message sent at " + m.at() + " has no stay in " + SystemApps.MESSAGING + " that opens before it or holds it"));
                }
            }
        }
        Set<String> photographed = new HashSet<>();
        for (MediaItem i : v.media().items()) {
            if (i.kind() == MediaKind.CAMERA_CHOSEN) {
                photographed.add(i.origin().id());
                judge("photo", i, Trace.PHOTO, c, stays, out);
            }
        }
        for (UsageSession s : sessions) {
            if (s.pkg().equals(SystemApps.MESSAGING) && !serves(sent, s.start())) {
                out.add(new Violation(id(), s.pkg() + " opens at " + s.start() + " with no message sent after it"));
            } else if (s.pkg().equals(SystemApps.BROWSER) && !serves(visited, s.start()) && !openedByEvent(s, c)) {
                out.add(new Violation(id(), s.pkg() + " opens at " + s.start() + " with no page, search or download behind it"));
            } else if (s.pkg().equals(SystemApps.CAMERA) && !photographed.contains(s.origin().id())) {
                out.add(new Violation(id(), s.pkg() + " opens at " + s.start() + " for an event with no photo in the gallery"));
            }
        }
        for (int i = 0; i + 1 < sessions.size(); i++) {
            UsageSession s = sessions.get(i);
            UsageSession next = sessions.get(i + 1);
            if (s.start().plusSeconds(s.seconds()).minus(UsageSurface.OVERLAP).isAfter(next.start())) {
                out.add(new Violation(id(), s.pkg() + " is in front from " + s.start() + " for " + s.seconds() + " s, and " + next.pkg()
                        + " opens at " + next.start()));
            }
        }
        for (NotificationRecord n : v.traces().notifications()) {
            Optional<Event> e = c.event(n.origin().id());
            if (n.origin().kind() != Origin.Kind.EVENT || e.isEmpty() || !TracesSurface.notifying(e.get()).contains(n.pkg())) {
                out.add(new Violation(id(), "a notification of " + n.pkg() + " at " + n.at() + " has no event that notifies"));
            }
        }
    }

    /**
     * The restored interval files hold no time after the set-up, and a package in them was last used inside its interval and
     * not after the trail's own last use of it (a package the trail does not know has no business in them).
     */
    private void restored(PhoneViews v, Chronicle c, List<Violation> out) {
        // the end of the newest stay of each package: what the platform records as the last time it was used
        Map<String, Instant> lastEnd = new java.util.HashMap<>();
        for (UsageSession s : v.usage().sessions()) {
            lastEnd.merge(s.pkg(), s.start().plusSeconds(s.seconds()), (a, b) -> a.isAfter(b) ? a : b);
        }
        for (RestoredInterval i : v.usage().restore().intervals()) {
            if (i.end().isAfter(c.now())) {
                out.add(new Violation(id(), "a restored interval of type " + i.type() + " ends at " + i.end() + ", after the set-up"));
            }
            for (PackageTotal t : i.totals()) {
                Instant last = v.usage().lastUsed().get(t.pkg());
                Instant newestEnd = lastEnd.get(t.pkg());
                if (t.lastUsed().isBefore(i.begin()) || t.lastUsed().isAfter(i.end())) {
                    out.add(new Violation(id(), t.pkg() + " is last used at " + t.lastUsed() + ", outside its restored interval from " + i.begin()));
                } else if (last == null || newestEnd == null || t.lastUsed().isAfter(newestEnd)) {
                    out.add(new Violation(id(), t.pkg() + " is last used at " + t.lastUsed() + " in a restored interval, after its last use in the trail"));
                }
            }
        }
    }

    /** Whether a stay opens at an action at {@code at} or up to the lead before it. */
    private static boolean opens(NavigableSet<Instant> stays, Instant at) {
        return !stays.subSet(at.minus(UsageSurface.OPENS_LEAD), true, at, true).isEmpty();
    }

    /** Whether an action lies at the opening of a stay or up to the lead after it. */
    private static boolean serves(NavigableSet<Instant> actions, Instant opens) {
        return !actions.subSet(opens, true, opens.plus(UsageSurface.OPENS_LEAD), true).isEmpty();
    }

    /** A stay of an event that opens the app by a trace of its own, as a search or a download does. */
    private static boolean openedByEvent(UsageSession s, Chronicle c) {
        return s.origin().kind() == Origin.Kind.EVENT
                && c.event(s.origin().id()).map(e -> UsageSurface.opened(e, List.of()).contains(s.pkg())).orElse(false);
    }

    /** The calls the persona made or answered and the stays of the dialer, each with its other. */
    private void calls(PhoneViews v, Chronicle c, Availability availability, NavigableSet<Instant> dialer, List<Violation> out) {
        NavigableSet<Instant> made = new TreeSet<>();
        NavigableSet<Instant> answered = new TreeSet<>();
        for (Call call : v.people().calls()) {
            if (!UsageSurface.leavesStayOf(call, c, availability)) {
                continue;
            }
            if (call.type() == CallType.OUTGOING) {
                made.add(call.at());
                if (dialer.subSet(call.at().minus(UsageSurface.OPENS_LEAD), true, call.at(), true).isEmpty()) {
                    out.add(new Violation(id(), "a call made at " + call.at() + " has no stay of the dialer that opens before it"));
                }
            } else if (call.type() == CallType.INCOMING && call.durationSeconds() > 0) {
                answered.add(call.at());
                if (dialer.subSet(call.at(), true, call.at().plus(UsageSurface.ANSWER_LAG), true).isEmpty()) {
                    out.add(new Violation(id(), "a call answered at " + call.at() + " has no stay of the dialer that opens after it"));
                }
            }
        }
        for (Instant opens : dialer) {
            if (made.subSet(opens, true, opens.plus(UsageSurface.OPENS_LEAD), true).isEmpty()
                    && answered.subSet(opens.minus(UsageSurface.ANSWER_LAG), true, opens, true).isEmpty()) {
                out.add(new Violation(id(), "the dialer opens at " + opens + " with no call made after it or answered before it"));
            }
        }
    }

    private void judge(String what, Object item, Trace trace, Chronicle c, Set<String> stays, List<Violation> out) {
        // an item whose origin is no event of the chronicle (a world entry, an answer) has no stay to judge
        if (!(item instanceof Sourced s)) {
            return;
        }
        Origin o = s.origin();
        Optional<Event> e = o != null && o.kind() == Origin.Kind.EVENT ? c.event(o.id()) : Optional.empty();
        Optional<String> pkg = SystemApps.opens(trace);
        if (e.isEmpty() || pkg.isEmpty() || !UsageSurface.leavesStay(e.get(), c)) {
            return;
        }
        if (!stays.contains(o.id() + "/" + pkg.get())) {
            out.add(new Violation(id(), "a " + what + " of event " + o.id() + " has no stay in " + pkg.get()));
        }
    }
}
