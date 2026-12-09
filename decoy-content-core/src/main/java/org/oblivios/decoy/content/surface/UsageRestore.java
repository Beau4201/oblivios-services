// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.List;

/** The interval files a restore of the old phone brings (ADR-434), none after the day of the set-up. */
public record UsageRestore(List<RestoredInterval> intervals) {}
