// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/** A change of life the talk announces ({@code kind} is one of {@link Annotation#CHANGES}) and who it happens to (a side letter or a role name). */
public record ChangeNote(int message, String kind, String who) implements Annotation {}
