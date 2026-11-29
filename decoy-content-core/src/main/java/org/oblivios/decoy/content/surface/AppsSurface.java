// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.ArrayList;
import java.util.List;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.world.World;

/**
 * The apps the owner picked, as the image has them. The version is read from {@link DeviceFacts}: an app the image holds
 * no version of is left out, because no version is invented. Install time and sizes are written by the platform when the
 * app is restored.
 */
public final class AppsSurface {
    private AppsSurface() {}

    public static AppsPlan generate(World world, List<AppSpec> picked, DeviceFacts facts) {
        List<AppEntry> apps = new ArrayList<>();
        for (AppSpec spec : picked) {
            String version = facts.appVersions().get(spec.pkg());
            if (version != null) {
                apps.add(new AppEntry(spec.pkg(), version, Origin.world(world.self().id())));
            }
        }
        return new AppsPlan(apps);
    }
}
