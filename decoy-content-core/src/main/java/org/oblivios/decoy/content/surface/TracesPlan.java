// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.List;

/** The notification history; the times of the cache directories are the platform's own. */
public record TracesPlan(List<NotificationRecord> notifications) {}
