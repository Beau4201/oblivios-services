// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.data.SiteData.CookieSpec;
import org.oblivios.decoy.content.data.SiteData.Form;
import org.oblivios.decoy.content.data.SiteData.Site;
import org.oblivios.decoy.content.surface.Bookmark;
import org.oblivios.decoy.content.surface.Cookie;
import org.oblivios.decoy.content.surface.Visit;

/**
 * {@code B-ADDRESS}: a visit, a bookmark or a cookie that the data of the sites does not hold: a site the data does not
 * know, an address that is no form of its site, a title that is not the title of that form's page, or a cookie the site
 * does not publish or with a lifetime other than the one it publishes. An address that does not exist shows to an
 * examiner who opens it.
 */
public final class BAddress implements ExaminerRule {
    @Override
    public String id() {
        return "B-ADDRESS";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        SiteData sites = SiteData.load(pack.code());
        for (Visit visit : v.browser().history()) {
            Optional<Site> site = sites.site(visit.domain());
            if (site.isEmpty()) {
                out.add(new Violation(id(), "a visit to " + visit.domain() + ", which the data of the sites does not hold"));
            } else if (site.get().titled().stream().noneMatch(f -> matches(site.get(), f, visit.url(), visit.title()))) {
                out.add(new Violation(id(), "a visit at " + visit.url() + " with the title '" + visit.title() + "', no form of " + visit.domain()));
            }
        }
        for (Bookmark b : v.browser().bookmarks()) {
            boolean known = sites.all().stream().anyMatch(s -> s.titled().stream().anyMatch(f -> matches(s, f, b.url(), b.title())));
            if (!known) {
                out.add(new Violation(id(), "a bookmark at " + b.url() + " with the title '" + b.title() + "', no form of a site"));
            }
        }
        for (Cookie c : v.browser().cookies()) {
            Optional<CookieSpec> spec = sites.site(c.domain()).flatMap(s -> s.cookies().stream().filter(k -> k.name().equals(c.name())).findFirst());
            if (spec.isEmpty() || !Duration.between(c.created(), c.expires()).equals(Duration.ofDays(spec.get().days()))) {
                out.add(new Violation(id(), "the cookie " + c.name() + " of " + c.domain() + " is not published with that lifetime"));
            }
        }
    }

    /**
     * Whether an address and a title are those of a form: its host and path, its title the form's, its slot any words,
     * and the words of the title those that the address holds. An address escapes its words, so no {@code &} or {@code #}
     * stands in them there; a title holds them as written.
     */
    private static boolean matches(Site site, Form form, String url, String title) {
        Matcher address = Pattern.compile(pattern("https://" + site.host() + form.path(), "[^&#]+")).matcher(url);
        Matcher shown = Pattern.compile(pattern(form.title(), ".+")).matcher(title);
        if (!address.matches() || !shown.matches()) {
            return false;
        }
        if (address.groupCount() == 0 || shown.groupCount() == 0) {
            return true;
        }
        try {
            return URLDecoder.decode(address.group(1), StandardCharsets.UTF_8).equals(shown.group(1));
        } catch (IllegalArgumentException e) { // a broken escape is no address of the form
            return false;
        }
    }

    private static String pattern(String text, String slot) {
        String[] parts = text.split("\\{q\\}", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            out.append(i == 0 ? "" : "(" + slot + ")").append(Pattern.quote(parts[i]));
        }
        return out.toString();
    }
}
