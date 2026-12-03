// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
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
 * <li>A page visit has a stay of the browser that opens up to {@link UsageSurface#OPENS_LEAD} before it.</li>
 * <li>A message sent and a photo taken that name an event have a stay in the app of that event; an event longer than
 * {@link UsageSurface#MAX_EVENT} makes no stay.</li>
 * <li>A stay ends where the next begins, within {@link UsageSurface#OVERLAP}.</li>
 * </ul>
 * Only a message or a photo that names an event is judged by its event ({@code G-ORIGIN} holds the others). An alarm has
 * no moment of its own, so it is not judged.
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
        for (UsageSession s : sessions) {
            stays.add(s.origin().id() + "/" + s.pkg());
            if (s.pkg().equals(SystemApps.DIALER)) {
                dialer.add(s.start());
            } else if (s.pkg().equals(SystemApps.BROWSER)) {
                browser.add(s.start());
            }
        }
        calls(v, c, availability, dialer, out);
        for (Visit visit : v.browser().history()) {
            if (UsageSurface.leavesStayAt(visit.at(), c, availability)
                    && browser.subSet(visit.at().minus(UsageSurface.OPENS_LEAD), true, visit.at(), true).isEmpty()) {
                out.add(new Violation(id(), "a page visit at " + visit.at() + " has no stay in " + SystemApps.BROWSER + " that opens before it"));
            }
        }
        for (SmsThread t : v.people().threads()) {
            for (SmsMessage m : t.messages()) {
                if (!m.incoming()) {
                    judge("message", m, Trace.MESSAGE, c, stays, out);
                }
            }
        }
        for (MediaItem i : v.media().items()) {
            if (i.kind() == MediaKind.CAMERA_CHOSEN) {
                judge("photo", i, Trace.PHOTO, c, stays, out);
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

    /** The calls the persona made or answered and the stays of the dialer, each with its other. */
    private void calls(PhoneViews v, Chronicle c, Availability availability, NavigableSet<Instant> dialer, List<Violation> out) {
        NavigableSet<Instant> made = new TreeSet<>();
        NavigableSet<Instant> answered = new TreeSet<>();
        for (Call call : v.people().calls()) {
            if (!UsageSurface.leavesStayAt(call.at(), c, availability)) {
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
