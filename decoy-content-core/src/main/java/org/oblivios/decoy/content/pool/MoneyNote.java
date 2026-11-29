// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

/** The amount of the {@code AMOUNT} slot as a decimal text, who pays ({@code from}, a side letter) and who is paid ({@code to}: a side letter or a sender kind). */
public record MoneyNote(int message, String value, char from, String to) implements Annotation {}
