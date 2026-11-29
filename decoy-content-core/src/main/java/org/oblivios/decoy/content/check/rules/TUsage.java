// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * {@code T-USAGE}: an action of the persona (a call made or answered, a message sent, a photo, a page) whose event is in
 * the days of the usage trail but has no stay in the app that shows it, or a notification whose event does not
 * notify. Only an item that names an event is judged ({@code G-ORIGIN} holds the others); an event longer than
 * {@link UsageSurface#MAX_EVENT} makes no stay. An alarm has no moment of its own, so it is not judged.
 */
public final class TUsage implements OriginRule {
    @Override
    public String id() {
        return "T-USAGE";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        Chronicle c = story.chronicle();
        Set<String> stays = new HashSet<>();
        for (UsageSession s : v.usage().sessions()) {
            stays.add(s.origin().id() + "/" + s.pkg());
        }
        for (Call call : v.people().calls()) {
            if (call.type() == CallType.OUTGOING || call.type() == CallType.INCOMING && call.durationSeconds() > 0) {
                judge("call", call, Trace.CALL, c, stays, out);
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
            if (i.kind() == MediaKind.CAMERA_FILL || i.kind() == MediaKind.CAMERA_CHOSEN) {
                judge("photo", i, Trace.PHOTO, c, stays, out);
            }
        }
        for (Visit visit : v.browser().history()) {
            judge("page visit", visit, Trace.VISIT, c, stays, out);
        }
        for (NotificationRecord n : v.traces().notifications()) {
            Optional<Event> e = c.event(n.origin().id());
            if (n.origin().kind() != Origin.Kind.EVENT || e.isEmpty() || !TracesSurface.notifying(e.get()).contains(n.pkg())) {
                out.add(new Violation(id(), "a notification of " + n.pkg() + " at " + n.at() + " has no event that notifies"));
            }
        }
    }

    private void judge(String what, Object item, Trace trace, Chronicle c, Set<String> stays, List<Violation> out) {
        // shortcut: a message and a photo name no event yet (Task 26 and 17), so only items that do are judged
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
