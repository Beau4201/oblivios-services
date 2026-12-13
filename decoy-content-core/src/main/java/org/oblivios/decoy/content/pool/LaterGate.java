// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The exchanges a decoy's threads go on with after its set-up (ADR-447): short, between two people, and true on any day
 * of the year, since nobody knows when they are written. So a text holds no word of time (the list is per language),
 * no digit, no slot, no media and nothing that reaches a real person.
 */
public final class LaterGate {
    private static final int MIN_MESSAGES = 2;
    private static final int MAX_MESSAGES = 6;
    private static final int MAX_MINUTES = 180;
    private static final Pattern NOT_A_LETTER = Pattern.compile("[^\\p{L}\\p{M}]+");

    private LaterGate() {}

    /** Every rule the exchange breaks; empty when it passes. */
    public static List<String> problems(PoolConversation c, Set<String> timeWords) {
        List<String> out = new ArrayList<>();
        if (c.messages().size() < MIN_MESSAGES || c.messages().size() > MAX_MESSAGES) {
            out.add(c.messages().size() + " messages, the rule is " + MIN_MESSAGES + " to " + MAX_MESSAGES);
            return out;
        }
        if (c.isGroup() || c.sides().size() != 2) {
            out.add("an exchange is between two people");
        }
        if (c.messages().stream().map(PoolMessage::side).distinct().count() != 2) {
            out.add("both sides must write");
        }
        if (!c.requires().isEmpty() || !c.annotations().isEmpty()) {
            out.add("an exchange presumes nothing and has no annotation");
        }
        int previous = c.messages().get(0).minute();
        int first = previous;
        for (PoolMessage m : c.messages()) {
            if (m.day() != 0 || m.minute() < previous || m.minute() - first > MAX_MINUTES || m.minute() >= 1440) {
                out.add("all messages are of day 0, in order and within " + MAX_MINUTES + " minutes");
            }
            previous = m.minute();
            String text = m.text();
            if (text.indexOf('{') >= 0 || text.indexOf('|') >= 0 || text.indexOf('[') >= 0 || text.chars().anyMatch(Character::isDigit)) {
                out.add("a slot, a bar, a media marker or a digit in '" + text + "'");
            }
            if (PoolSchema.hidden(text) || !PoolSchema.contactData(text).isEmpty()) {
                out.add("a hidden character or contact data in a text");
            }
            for (String word : NOT_A_LETTER.split(text.toLowerCase(Locale.ROOT))) {
                if (timeWords.contains(word)) {
                    out.add("the word of time '" + word + "'");
                }
            }
        }
        return out;
    }

    /**
     * Whether the exchange may go on in a thread that holds this conversation: the same language and the contact's
     * relation and, unless the exchange mixes with anyone, the same genders, ages that overlap and registers that are near.
     */
    public static boolean fits(PoolConversation exchange, PoolConversation thread) {
        if (!exchange.language().equals(thread.language()) || exchange.sides().get(1).relation() != thread.sides().get(1).relation()) {
            return false;
        }
        if (exchange.mix().equals("any")) {
            return true;
        }
        for (int i = 0; i < 2; i++) {
            PoolSide a = exchange.sides().get(i);
            PoolSide b = thread.sides().get(i);
            if (a.gender() != b.gender() || a.age().from() > b.age().to() || b.age().from() > a.age().to()
                    || !ConversationPlacer.near(a.register(), b.register())) {
                return false;
            }
        }
        return true;
    }
}
