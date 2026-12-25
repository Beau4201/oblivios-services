// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import java.util.List;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * What one app is served instead of the address book, the call log, the messages and the calendar (ADR-470). {@code country}
 * is the one where these people live, {@code callsBefore} the number of older calls that the call log has dropped: with it a
 * call keeps its number as the days pass.
 */
public record TripwirePersona(String country, List<Contact> contacts, List<Call> calls, long callsBefore, List<SmsThread> threads,
        List<CalEvent> events) {
    public TripwirePersona {
        contacts = List.copyOf(contacts);
        calls = List.copyOf(calls);
        threads = List.copyOf(threads);
        events = List.copyOf(events);
    }
}
