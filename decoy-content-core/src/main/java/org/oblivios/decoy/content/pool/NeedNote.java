// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/**
 * What the text of a message takes for granted about the persona (ADR-404): a fact, an employer, a child of at least an
 * age, the part of the day of an event, the weekday of a day, or something no persona can meet. {@code value} is a fact
 * name, {@code yes}, an age, a part, a weekday ({@code SAT}) or a reason; {@code event} is set for a part,
 * {@code dayOffset} counts from the day of the message for a weekday.
 */
public record NeedNote(int message, Kind kind, String value, String event, int dayOffset) implements Annotation {
    public enum Kind { FACT, BOSS, CHILD, PART, WEEKDAY, NEVER }
}
