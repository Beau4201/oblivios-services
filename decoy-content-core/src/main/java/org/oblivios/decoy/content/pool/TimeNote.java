// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.LocalTime;

/** A phrase of the message that points at a day ({@code dayOffset} from the message's day) and maybe a time; {@code at} may be null. */
public record TimeNote(int message, String phrase, int dayOffset, LocalTime at) implements Annotation {}
