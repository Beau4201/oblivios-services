// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/** A photograph, video or voice message that a side sends, and the event it belongs to (the id of an {@link EventNote}). */
public record MediaNote(int message, Kind kind, char by, String event) implements Annotation {
    public enum Kind {
        PHOTO, VIDEO, AUDIO
    }
}
