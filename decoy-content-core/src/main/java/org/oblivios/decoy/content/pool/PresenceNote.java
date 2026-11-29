// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.LocalTime;

/** Where a side is ({@code where} is one of {@link Annotation#PLACES}) on a day, from and until a time; {@code from} and {@code until} may be null. */
public record PresenceNote(int message, char side, String where, int dayOffset, LocalTime from, LocalTime until) implements Annotation {}
