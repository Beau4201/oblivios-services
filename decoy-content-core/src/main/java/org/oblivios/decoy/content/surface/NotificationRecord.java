// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** A notification in the app's own words (taken from the image), for an event of the chronicle (the origin). */
public record NotificationRecord(String pkg, String title, Instant at, Origin origin) implements Sourced {}
