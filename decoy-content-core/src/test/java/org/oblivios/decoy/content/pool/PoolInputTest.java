// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the pool refuses as input: contact data however it is spaced, an id twice and characters that hide. */
class PoolInputTest {
    private static String conversation(String id, String line) {
        return "#conv id=" + id + " sit=weekend-plans lang=nl group=- rel=-/FRIEND age=28-35/28-35 gender=MALE/FEMALE"
                + " reg=CASUAL/CASUAL topics=friends requires=- mix=-\n0 12:00 A " + line + "\n"
                + "0 12:01 B zz yy\n".repeat(14);
    }

    @Test
    void contactDataIsFoundHoweverItIsWritten() {
        for (String reach : List.of("zz 06 12 34 56 78", "zz (020) 123 45 67", "zz +31-6-1234.5678", "zz 12/34/56",
                "zz NL12 ABCD EF12 GH34", "zz example.com yy", "zz Voorbeeld.NL/pad", "zz www.example", "zz me@example")) {
            assertFalse(PoolSchema.contactData(reach).isEmpty(), reach);
        }
        for (String fine : List.of("zz 12:30 yy", "zz 10,50", "zz 1 of 2", "zz 25 yy 30 xx 45", "zz p.s. yy", "zz yy. Xx", "zz 10.000",
                "zz AB12 CDEF")) {
            assertEquals(List.of(), PoolSchema.contactData(fine), fine);
        }
    }

    @Test
    void anIdTwiceInOneFileIsRefused() {
        PoolRead read = PoolReader.read(new StringReader(conversation("c1", "zz") + conversation("c1", "yy")));
        assertEquals(1, read.conversations().size(), "the id c1 twice");
        assertTrue(read.errors().size() == 1 && read.errors().get(0).contains("c1"), read.errors().toString());
    }

    @Test
    void charactersThatHideOrTurnTextAreRefused() {
        for (int hidden : new int[] {0, 7, 0x85, 0x200E, 0x202E, 0x2066, 0x061C}) {
            PoolRead read = PoolReader.read(new StringReader(conversation("c1", "zz " + Character.toString(hidden) + "yy")));
            assertEquals(0, read.conversations().size(), "U+" + Integer.toHexString(hidden) + " was read");
        }
        // a joiner inside an emoji is no such character
        assertEquals(1, PoolReader.read(new StringReader(conversation("c1", "zz 👩‍💻"))).conversations().size());
    }
}
