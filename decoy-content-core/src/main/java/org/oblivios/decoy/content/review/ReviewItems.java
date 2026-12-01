// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.world.World;

/**
 * The items of the review by their stable ids ({@code person:p3}, {@code person:p3.given}, {@code chat:<pool id>}) and
 * the streams of the builders they stand for. An id that names no item is refused, never ignored.
 */
public final class ReviewItems {
    private static final Pattern PERSON = Pattern.compile("person:([A-Za-z0-9]+)(?:\\.(given|label|addressedAs|birthDate))?");
    /** The part of an item id, and the name of its stream in {@code WorldBuilder}. */
    private static final Map<String, String> STREAM = Map.of("given", "given", "label", "label", "addressedAs", "addressed",
            "birthDate", "birth");
    private static final String CHAT = "chat:";

    private ReviewItems() {}

    /** {@code base} with every redraw of {@code edits} salted into the stream of its item. */
    public static Draws redraw(Draws base, ReviewEdits edits) {
        Draws out = base;
        for (Map.Entry<String, Integer> e : edits.redraws().entrySet()) {
            Matcher m = PERSON.matcher(e.getKey());
            if (!m.matches()) {
                throw new ReviewRefusal("redraw " + e.getKey() + ": only a person or a part of one can be drawn again");
            }
            if (e.getValue() < 1) {
                throw new ReviewRefusal("redraw " + e.getKey() + ": the count of redraws is at least 1");
            }
            String stream = "world.person." + m.group(1) + (m.group(2) == null ? "" : "." + STREAM.get(m.group(2)));
            out = out.redraw(stream, e.getValue());
        }
        return out;
    }

    /** The conversations of the pool that the review did not take out; refuses an id that is no conversation. */
    public static List<PoolConversation> kept(ReviewEdits edits, List<PoolConversation> pool) {
        for (String id : edits.removed()) {
            if (!id.startsWith(CHAT) || pool.stream().noneMatch(c -> c.id().equals(id.substring(CHAT.length())))) {
                throw new ReviewRefusal("remove " + id + ": only a conversation of the pool, as chat:<id>, can be taken out");
            }
        }
        return pool.stream().filter(c -> !edits.removed().contains(CHAT + c.id())).toList();
    }

    /** Refuses a pin or a redraw of a person that the world does not have. */
    public static void check(ReviewEdits edits, Pins pins, World world) {
        java.util.Set<String> wanted = new java.util.TreeSet<>(pins.personIds());
        for (String item : edits.redraws().keySet()) {
            Matcher m = PERSON.matcher(item);
            if (m.matches()) {
                wanted.add(m.group(1));
            }
        }
        for (String id : wanted) {
            if (world.people().stream().noneMatch(w -> w.id().equals(id))) {
                throw new ReviewRefusal("person:" + id + ": the story has no such person");
            }
        }
    }
}
