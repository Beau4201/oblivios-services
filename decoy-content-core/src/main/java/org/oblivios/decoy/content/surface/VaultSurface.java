// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.data.SiteData.Kind;
import org.oblivios.decoy.content.data.SiteData.Site;
import org.oblivios.decoy.content.origin.Origin;

/**
 * The logins a person has saved for the accounts of the story: the shops it ordered from, its operator and the
 * marketplaces and the like that a log-in of the story names. The account was made at the first event of its company.
 * The user name is the decoy's own mail address; a decoy without one has no entries (no address is made up). A bank
 * has no entry, and the apps the owner signs in to by hand fill the vault themselves (ADR-317). The passwords are
 * random and work nowhere.
 */
public final class VaultSurface {
    private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int LENGTH = 16;
    private static final Set<Kind> SAVED = EnumSet.of(Kind.SHOP, Kind.SUPERMARKET, Kind.OPERATOR, Kind.MARKETPLACE);
    private static final Set<EventKind> ACCOUNT_EVENTS = EnumSet.of(EventKind.ORDER, EventKind.LOGIN);

    private VaultSurface() {}

    public static VaultPlan generate(Chronicle chronicle, SiteData sites, String mailAddress, Draws draws) {
        if (mailAddress == null || mailAddress.isBlank()) {
            return new VaultPlan(List.of());
        }
        // the first event of each company that an account serves
        Map<String, Event> first = new LinkedHashMap<>();
        chronicle.events().stream().filter(e -> ACCOUNT_EVENTS.contains(e.kind()) && !e.company().isEmpty())
                .sorted(Comparator.comparing(Event::start).thenComparing(Event::id)).forEach(e -> first.putIfAbsent(e.company(), e));
        List<VaultEntry> out = new ArrayList<>();
        for (Map.Entry<String, Event> e : first.entrySet()) {
            Optional<Site> site = sites.ofCompany(e.getKey()).filter(s -> SAVED.contains(s.kind()));
            if (site.isEmpty()) {
                continue;
            }
            RandomGenerator r = draws.stream("vault." + site.get().domain());
            StringBuilder password = new StringBuilder();
            for (int i = 0; i < LENGTH; i++) {
                password.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
            }
            Instant made = e.getValue().start().minus(Duration.ofMinutes(1 + r.nextInt(10)));
            out.add(new VaultEntry(site.get().domain(), mailAddress, password.toString(),
                    made.isBefore(chronicle.phoneStart()) ? chronicle.phoneStart() : made, Origin.event(e.getValue().id())));
        }
        out.sort(Comparator.comparing(VaultEntry::created).thenComparing(VaultEntry::domain));
        return new VaultPlan(out);
    }
}
