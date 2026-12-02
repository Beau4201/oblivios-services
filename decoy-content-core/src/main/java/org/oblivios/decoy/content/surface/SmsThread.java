// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.List;
import java.util.Objects;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * One conversation. For a person the address is the contact's number and {@code senderKind} is null; for a
 * service the address is the sender id the company uses and {@code senderKind} says which kind. A group
 * thread lists the contact ids of its {@code members} (empty otherwise) and its address holds their numbers,
 * separated by {@code ;}. The app computes a thread's title.
 */
public record SmsThread(String address, SenderKind senderKind, List<SmsMessage> messages, List<String> members,
        Origin origin) implements Sourced {
    public SmsThread {
        Objects.requireNonNull(origin, "origin");
        messages = List.copyOf(messages);
        members = List.copyOf(members);
    }
}
