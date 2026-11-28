// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.country;

/**
 * A service that sends messages; the name is shown as plain text, never with a logo (sources record). {@code id} is the
 * sender id its SMS show, read at the company's own page, and empty where none was read: such a sender sends no SMS.
 */
public record Sender(String name, String id, SenderKind kind) {}
