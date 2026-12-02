// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * A copy of an enum set that is read in the order of the enum. {@code Set.copyOf} orders by identity hash, which differs
 * between JVM runs, and the digest of a pool is made from the text of its records (G-REPRO).
 */
final class EnumSets {
    private EnumSets() {
    }

    static <E extends Enum<E>> Set<E> copy(Collection<E> from, Class<E> type) {
        EnumSet<E> out = EnumSet.noneOf(type);
        out.addAll(from);
        return Collections.unmodifiableSet(out);
    }
}
