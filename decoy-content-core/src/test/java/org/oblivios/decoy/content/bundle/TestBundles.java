// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/** The bundles of {@code test.bundle}: made-up tokens, no wording. */
public final class TestBundles {
    private TestBundles() {}

    public static List<Bundle> all() {
        BundleRead read = BundleReader.read(new InputStreamReader(
                Objects.requireNonNull(TestBundles.class.getResourceAsStream("/test.bundle")), StandardCharsets.UTF_8));
        if (!read.errors().isEmpty()) {
            throw new IllegalStateException(read.errors().toString());
        }
        return read.bundles();
    }
}
