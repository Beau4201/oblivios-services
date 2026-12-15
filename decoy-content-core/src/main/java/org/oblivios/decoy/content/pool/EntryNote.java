// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/** The title under which the owner of the phone would put the event {@code event} of the conversation in the calendar. */
public record EntryNote(int message, String event, String title) implements Annotation {}
