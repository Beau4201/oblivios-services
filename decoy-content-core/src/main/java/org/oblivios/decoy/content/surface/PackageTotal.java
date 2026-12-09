// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;

/** What one package holds in one restored interval: its time in front, the last time it was used and how often it was opened. */
public record PackageTotal(String pkg, long foregroundMillis, Instant lastUsed, int launches) {}
