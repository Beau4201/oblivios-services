// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.ContactNumber;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.surface.Voicemail;

/**
 * {@code N-CREATED}: a saved number is no bare number in the call log or the messages, so no call, voicemail or message
 * of a contact's number is older than the contact (hostile reading, 2026-12-02: a mother who calls from the first days
 * of the phone and is saved sixteen months later). A group thread counts for the numbers of its address.
 */
public final class NCreated implements ExaminerRule {
    @Override
    public String id() {
        return "N-CREATED";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        Map<String, Instant> first = new HashMap<>();
        for (Call c : v.people().calls()) {
            first.merge(c.number(), c.at(), (a, b) -> a.isBefore(b) ? a : b);
        }
        for (Voicemail m : v.people().voicemails()) {
            first.merge(m.fromNumber(), m.at(), (a, b) -> a.isBefore(b) ? a : b);
        }
        for (SmsThread t : v.people().threads()) {
            for (SmsMessage m : t.messages()) {
                for (String number : t.address().split(";")) {
                    first.merge(number, m.at(), (a, b) -> a.isBefore(b) ? a : b);
                }
            }
        }
        for (Contact c : v.people().contacts()) {
            for (ContactNumber n : c.numbers()) {
                Instant seen = first.get(n.e164());
                if (seen != null && c.created().isAfter(seen)) {
                    out.add(new Violation(id(), "contact " + c.label() + " was made " + c.created() + ", after its number's first call, voicemail or message at " + seen));
                }
            }
        }
    }
}
