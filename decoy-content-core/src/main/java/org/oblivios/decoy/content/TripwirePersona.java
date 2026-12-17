// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import java.util.List;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.SmsThread;

/** What one app is served instead of the address book, the call log, the messages and the calendar (ADR-470). */
public record TripwirePersona(List<Contact> contacts, List<Call> calls, List<SmsThread> threads, List<CalEvent> events) {
    public TripwirePersona {
        contacts = List.copyOf(contacts);
        calls = List.copyOf(calls);
        threads = List.copyOf(threads);
        events = List.copyOf(events);
    }
}
