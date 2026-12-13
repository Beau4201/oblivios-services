// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds again, from the texts of a thread, which one-to-one conversation of the pool it holds, and so the relation of the
 * contact, which the phone's contacts do not store (ADR-447). A slot of a pool text stands for any words. A text that
 * fits more than one conversation says nothing; fewer than two texts that fit are no match. A text the typing slips
 * changed does not fit (shortcut: a thread needs two texts without a slip).
 */
public final class ThreadMatch {
    private static final int VOTES = 2;
    private static final Pattern SLOT = Pattern.compile("\\{[A-Z_]+\\}");

    private final Map<String, PoolConversation> byId = new HashMap<>();
    private final Map<String, LinkedHashSet<String>> plain = new HashMap<>();
    private final List<Slotted> slotted;

    private record Slotted(Pattern text, String id) {}

    public ThreadMatch(List<PoolConversation> pool) {
        List<Slotted> patterns = new java.util.ArrayList<>();
        for (PoolConversation c : pool) {
            if (c.isGroup()) {
                continue;
            }
            byId.put(c.id(), c);
            for (PoolMessage m : c.messages()) {
                String text = ConversationPlacer.stored(m.text());
                if (SLOT.matcher(text).find()) {
                    patterns.add(new Slotted(Pattern.compile(java.util.Arrays.stream(SLOT.split(text, -1))
                            .map(Pattern::quote).collect(Collectors.joining(".+?"))), c.id()));
                } else if (!text.isEmpty()) {
                    plain.computeIfAbsent(text, k -> new LinkedHashSet<>()).add(c.id());
                }
            }
        }
        slotted = List.copyOf(patterns);
    }

    /** The matched conversation, which gives the language and the sides (A the persona, B the contact); empty when none has two texts. */
    public Optional<PoolConversation> find(List<String> bodies) {
        Map<String, Integer> votes = new TreeMap<>(); // in the order of the ids: equal votes go to the lower id
        for (String body : new LinkedHashSet<>(bodies)) {
            LinkedHashSet<String> fits = plain.get(body);
            if (fits == null) {
                fits = slotted.stream().filter(s -> s.text().matcher(body).matches()).map(Slotted::id)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
            }
            if (fits.size() == 1) {
                votes.merge(fits.iterator().next(), 1, Integer::sum);
            }
        }
        String best = null;
        for (Map.Entry<String, Integer> e : votes.entrySet()) {
            if (e.getValue() >= VOTES && (best == null || e.getValue() > votes.get(best))) {
                best = e.getKey();
            }
        }
        return Optional.ofNullable(best).map(byId::get);
    }
}
