// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.List;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.surface.WifiNetwork;

/** {@code R-WIFI-PLACE}: a saved network sits at a place of the world. */
public final class RWifiPlace implements OriginRule {
    @Override
    public String id() {
        return "R-WIFI-PLACE";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        for (WifiNetwork w : v.network().wifi()) {
            if (story.world().place(w.placeId()).isEmpty()) {
                out.add(new Violation(id(), "network " + w.ssid() + " sits at " + w.placeId() + ", which is no place of the world"));
            }
        }
    }
}
