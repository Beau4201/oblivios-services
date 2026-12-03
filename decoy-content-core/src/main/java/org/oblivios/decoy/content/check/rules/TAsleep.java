// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.surface.SystemApps;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.BluetoothPair;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.WifiNetwork;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.VaultEntry;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.surface.UsageSession;
import org.oblivios.decoy.content.surface.Visit;

/**
 * {@code T-ASLEEP}: something the persona did, a call made or answered, a message sent, a photo, a screenshot, a
 * download or a saved image, a page, an app, a contact made or changed, a note written or edited, a login saved, a network
 * saved or an accessory paired, more than {@link Availability#SLEEP_EDGE} from both ends of a sleep (the edge the
 * conversation placer keeps too).
 */
public final class TAsleep implements OriginRule {

    @Override
    public String id() {
        return "T-ASLEEP";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        List<Event> sleeps = story.chronicle().events().stream().filter(e -> e.kind() == EventKind.SLEEP).toList();
        for (Call c : v.people().calls()) {
            if (c.type() == CallType.OUTGOING
                    || c.type() == CallType.INCOMING && c.durationSeconds() > 0 && !ringsAtNight(c.origin(), story)) {
                judge("call", c.at(), sleeps, out);
            }
        }
        for (SmsThread t : v.people().threads()) {
            for (SmsMessage m : t.messages()) {
                if (!m.incoming()) {
                    judge("message", m.at(), sleeps, out);
                }
            }
        }
        for (MediaItem i : v.media().items()) {
            if (i.kind() != MediaKind.DOCUMENT && i.kind() != MediaKind.COPY) {
                judge(i.kind() == MediaKind.CAMERA_CHOSEN ? "photo" : "file", i.taken(), sleeps, out);
            }
        }
        for (Note n : v.calendar().notes()) {
            judge("note written", n.created(), sleeps, out);
            if (!n.edited().equals(n.created())) {
                judge("note edited", n.edited(), sleeps, out);
            }
        }
        for (VaultEntry e : v.vault().entries()) {
            judge("login saved", e.created(), sleeps, out);
        }
        for (Visit visit : v.browser().history()) {
            judge("page visit", visit.at(), sleeps, out);
        }
        for (UsageSession s : v.usage().sessions()) {
            if (!(s.pkg().equals(SystemApps.DIALER) && ringsAtNight(s.origin(), story))) {
                judge("app session", s.start(), sleeps, out);
            }
        }
        // saved and edited at the persona's own hand (hostile reading, 2026-12-02: contacts and networks saved at two at night)
        for (Contact c : v.people().contacts()) {
            judge("contact made", c.created(), sleeps, out);
            judge("contact changed", c.changed(), sleeps, out);
        }
        for (WifiNetwork w : v.network().wifi()) {
            judge("network saved", w.savedAt(), sleeps, out);
        }
        for (BluetoothPair b : v.network().bluetooth()) {
            judge("accessory paired", b.pairedAt(), sleeps, out);
        }
    }

    /** A call that rang in the sleep woke the persona: answering it, and the dialer in front for it, are no fault. */
    private static boolean ringsAtNight(Origin origin, PlanStory story) {
        return origin.kind() == Origin.Kind.EVENT && story.chronicle().event(origin.id()).map(Event::night).orElse(false);
    }

    private void judge(String what, Instant at, List<Event> sleeps, List<Violation> out) {
        Duration edge = Availability.SLEEP_EDGE;
        for (Event sleep : sleeps) {
            if (at.isAfter(sleep.start().plus(edge)) && at.isBefore(sleep.end().minus(edge))) {
                out.add(new Violation(id(), what + " at " + at + " in the sleep from " + sleep.start()));
                return;
            }
        }
    }
}
