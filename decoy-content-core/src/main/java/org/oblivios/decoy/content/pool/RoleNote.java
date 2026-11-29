// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/** Who the name in a slot of the message is to the persona. */
public record RoleNote(int message, Slot slot, Role role) implements Annotation {}
