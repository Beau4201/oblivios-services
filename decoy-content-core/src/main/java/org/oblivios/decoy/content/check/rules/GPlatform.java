// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.List;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.DevicePlan;

/**
 * {@code G-PLATFORM}: the device name or the ringtone is not one of the platform's own values that the setup read on
 * the device ({@link DeviceFacts}). Versions are {@code V-VERSION}'s.
 */
public final class GPlatform implements ExaminerRule {
    @Override
    public String id() {
        return "G-PLATFORM";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        DevicePlan d = v.device();
        DeviceFacts f = v.facts();
        // shortcut: a renamed phone is never made (no language has a form for one), so any name but the platform's is wrong; widen when one is read
        if (!d.deviceName().equals(f.defaultDeviceName())) {
            out.add(new Violation(id(), "the device name '" + d.deviceName() + "' is not the platform's '" + f.defaultDeviceName() + "'"));
        }
        if (!f.ringtones().contains(d.ringtone())) {
            out.add(new Violation(id(), "the ringtone '" + d.ringtone() + "' is not one of the image's"));
        }
        for (Contact c : v.people().contacts()) {
            if (c.ringtone() != null && !f.ringtones().contains(c.ringtone())) {
                out.add(new Violation(id(), "the ringtone '" + c.ringtone() + "' of a contact is not one of the image's"));
            }
        }
    }
}
