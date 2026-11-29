// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/** An app the owner picked, with the version the image holds; install time and sizes are the platform's own. */
public record AppEntry(String pkg, String version, Origin origin) implements Sourced {}
