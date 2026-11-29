// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * One message to append to the decoy mailbox. {@code from} is the display name of a sender of the country pack, never
 * a person; the writer builds the address, and a message appended from a brand carries no DKIM signature, which the
 * writer's record states as a limit. {@code attachmentKeys} name files of the media view, none until that view makes
 * downloads (Task 17).
 */
public record MailMessage(String from, String subject, String body, Instant date, MailFolder folder, boolean read,
        List<String> attachmentKeys, Origin origin) implements Sourced {

    /** The folder of the mailbox that holds a message. */
    public enum MailFolder { INBOX, SENT, ARCHIVE, SPAM }

    public MailMessage {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(folder, "folder");
        Objects.requireNonNull(origin, "origin");
        attachmentKeys = List.copyOf(attachmentKeys);
    }
}
