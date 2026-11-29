// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.List;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.surface.AppEntry;

/** {@code V-VERSION}: the version of an app is not the one the image holds ({@code DeviceFacts.appVersions}). */
public final class VVersion implements ExaminerRule {
    @Override
    public String id() {
        return "V-VERSION";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        for (AppEntry a : v.apps().apps()) {
            String held = v.facts().appVersions().get(a.pkg());
            if (!a.version().equals(held)) {
                out.add(new Violation(id(), a.pkg() + " has version '" + a.version() + "', the image holds '" + held + "'"));
            }
        }
    }
}
