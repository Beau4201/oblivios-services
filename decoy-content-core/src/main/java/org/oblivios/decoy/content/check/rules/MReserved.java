// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;

/**
 * {@code M-RESERVED}: a name of a domain that is reserved for tests and examples (RFC 2606, RFC 6761) in a contact, a
 * mail, the browser or the vault: no real phone holds one, so it reads as made (ADR-337). One violation for each item.
 */
public final class MReserved implements ExaminerRule {
    private static final Pattern RESERVED = Pattern.compile(
            "(?i)(?<![a-z0-9-])(?:example\\.(?:com|net|org)|[a-z0-9-]+\\.(?:test|example|invalid|localhost))(?![a-z0-9-]|\\.[a-z0-9])");

    @Override
    public String id() {
        return "M-RESERVED";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        v.people().contacts().forEach(c -> judge(out, c, c.emails().stream()));
        v.mail().messages().forEach(m -> judge(out, m, Stream.of(m.from(), m.subject(), m.body())));
        v.browser().history().forEach(h -> judge(out, h, Stream.of(h.domain(), h.url())));
        v.browser().cookies().forEach(k -> judge(out, k, Stream.of(k.domain())));
        v.browser().bookmarks().forEach(b -> judge(out, b, Stream.of(b.url())));
        v.browser().openTabs().forEach(t -> judge(out, t, Stream.of(t)));
        v.vault().entries().forEach(e -> judge(out, e, Stream.of(e.domain(), e.username())));
    }

    private void judge(List<Violation> out, Object item, Stream<String> texts) {
        if (texts.anyMatch(t -> t != null && RESERVED.matcher(t).find())) {
            out.add(new Violation(id(), "a reserved domain in " + Checks.shown(item)));
        }
    }
}
