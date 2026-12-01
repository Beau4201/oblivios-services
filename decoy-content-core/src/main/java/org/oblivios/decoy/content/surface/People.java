// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Contacts, call log, SMS, voicemail and blocked numbers of one life story. The phone's own number is the SIM's and is
 * no part of it.
 */
public record People(List<Contact> contacts, List<Call> calls, List<SmsThread> threads, List<Voicemail> voicemails,
        List<String> blocked) {
    /** Every number of every contact, in E.164 form. */
    public Set<String> savedNumbers() {
        return contacts.stream().flatMap(c -> c.numbers().stream()).map(ContactNumber::e164).collect(Collectors.toSet());
    }
}
