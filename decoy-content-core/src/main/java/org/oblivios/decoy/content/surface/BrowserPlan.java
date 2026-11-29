// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.List;

/**
 * The history the browser keeps (90 days), the cookies that are valid at the moment of seeding, the pages the persona
 * saved, and the addresses still open in tabs.
 */
public record BrowserPlan(List<Visit> history, List<Cookie> cookies, List<Bookmark> bookmarks, List<String> openTabs) {
    public BrowserPlan {
        history = List.copyOf(history);
        cookies = List.copyOf(cookies);
        bookmarks = List.copyOf(bookmarks);
        openTabs = List.copyOf(openTabs);
    }
}
