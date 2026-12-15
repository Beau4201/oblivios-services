// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The pool and the writer bundles that an image carries read from the library's own resources. */
class ShippedContentTest {
    /** Skipped only where the private checkout is absent; where it is present a missing file fails. */
    private static void needsPrivateContent() {
        assumeTrue(Files.isDirectory(Path.of("../../oblivios-foundation/tools/decoy-pool")), "no private content here");
    }

    @Test
    void nlPoolReadsWithoutError() {
        needsPrivateContent();
        assertEquals(437, ShippedContent.pool("nl").size());
    }

    /** Every exchange the roll-forward may write passes its gate: reading refuses the file on one that does not. */
    @Test
    void theExchangesAfterTheSetUpAreShipped() {
        assertEquals(114, ShippedContent.later("nl").size());
    }

    @Test
    void nlBundlesReadWithoutError() {
        needsPrivateContent();
        assertFalse(ShippedContent.bundles("nl").isEmpty());
    }

    @Test
    void unknownLanguageThrows() {
        assertThrows(IllegalStateException.class, () -> ShippedContent.pool("xx"));
        assertThrows(IllegalStateException.class, () -> ShippedContent.bundles("xx"));
    }
}
