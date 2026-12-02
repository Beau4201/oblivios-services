// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * One message: {@code at} is when the phone got or sent it and {@code sent} when its sender did, {@code from} is the
 * contact id of the sender of an incoming group message and {@code mediaKey} selects the picture of an MMS; both are
 * {@code null} otherwise.
 */
public record SmsMessage(Instant at, Instant sent, boolean incoming, String body, boolean read, String from,
        MessageStatus status, String mediaKey, Origin origin) implements Sourced {
    public enum MessageStatus { RECEIVED, SENT, FAILED, DRAFT }

    public SmsMessage {
        Objects.requireNonNull(origin, "origin");
    }
}
