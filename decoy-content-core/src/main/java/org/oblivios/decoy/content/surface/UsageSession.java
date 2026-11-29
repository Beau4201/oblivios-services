// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** One stay in an app, behind an event of the chronicle (the origin). */
public record UsageSession(Instant start, int seconds, String pkg, Origin origin) implements Sourced {}
