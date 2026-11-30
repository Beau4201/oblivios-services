// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/**
 * A photograph, video, voice message, sticker or link that a side sends. A photograph, video or voice message belongs
 * to an event (the id of an {@link EventNote}); a sticker or a link has none, since it is no fact of the world, and
 * names one only when the conversation holds an event it belongs to (ADR-370).
 */
public record MediaNote(int message, Kind kind, char by, String event) implements Annotation {
    public enum Kind {
        PHOTO, VIDEO, AUDIO, STICKER, LINK;

        /** Whether a note of this kind has to name its event. */
        public boolean needsEvent() {
            return this != STICKER && this != LINK;
        }
    }

    public MediaNote {
        if (event == null && kind.needsEvent()) {
            throw new IllegalArgumentException("event");
        }
    }
}
