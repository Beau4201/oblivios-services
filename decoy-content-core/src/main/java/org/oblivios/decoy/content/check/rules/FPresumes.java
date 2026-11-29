// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.surface.Alarm;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.Visit;

/**
 * {@code F-PRESUMES}: a calendar title, an alarm label or a note that is tagged with a fact of the persona's that the
 * persona lacks. The tag is the facts of the bundle line the text was written from and of its kind, so the rule judges
 * what a text was written to presume, whatever its words (ADR-354). A text without a tag presumes nothing, and a
 * Bluetooth name is judged by no tag until Task 20 tags it.
 */
public final class FPresumes implements ExaminerRule {
    @Override
    public String id() {
        return "F-PRESUMES";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        Set<Fact> has = persona.facts();
        for (CalEvent e : v.calendar().events()) {
            lacking(e.title(), e.presumes(), has, out);
        }
        for (Alarm a : v.calendar().alarms()) {
            lacking(a.label(), a.presumes(), has, out);
        }
        for (Note n : v.calendar().notes()) {
            lacking(n.text(), n.presumes(), has, out);
        }
        for (Visit visit : v.browser().history()) {
            lacking(visit.title(), visit.presumes(), has, out);
        }
    }

    private void lacking(String text, Set<Fact> presumes, Set<Fact> has, List<Violation> out) {
        for (Fact fact : presumes) {
            if (!has.contains(fact)) {
                out.add(new Violation(id(), "'" + text + "' presumes " + fact + ", which the persona lacks"));
            }
        }
    }
}
