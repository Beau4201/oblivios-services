// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.util.List;

/** The bundles read, and one error per bundle skipped, each starting with its line. */
public record BundleRead(List<Bundle> bundles, List<String> errors) {
    public BundleRead {
        bundles = List.copyOf(bundles);
        errors = List.copyOf(errors);
    }
}
