// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.util.Set;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;

/**
 * The places of one contact's thread that no conversation of the pool filled (plan Task 27): who the persona and the
 * contact are as a pool conversation must match them, and where the supply ended. The contact was owed {@code wanted}
 * conversations and {@code missing} of them are not placed. {@code ofRelation} counts the
 * eligible conversations of the contact's relation, {@code fitting} those that also match both sides, {@code
 * unplaceable} the candidates that the world or the chronicle had no place for (a role without a holder, no free
 * day), {@code refused} those that the rewrite or the judge turned down. {@code dayKinds} are the kinds of day the
 * persona's chronicle has, which a conversation's day notes may name.
 */
public record Demand(String contact, Relation relation, int ownAge, Gender ownGender, Register ownRegister, int contactAge,
        Gender contactGender, Register contactRegister, Set<DayKind> dayKinds, int wanted, int missing, int ofRelation,
        int fitting, int unplaceable, int refused) {
    public Demand {
        dayKinds = Set.copyOf(dayKinds);
    }
}
