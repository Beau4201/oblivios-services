package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;

/** Task 19: the vault holds the accounts of the story, under the decoy's own mail address. */
class VaultTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final SiteData SITES = SiteData.load("NL");
    private static final String ADDRESS = "decoy.person@mail.invalid.test";

    private static Chronicle chronicle(long n) {
        PersonaProfile profile = PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZONE, Locale.forLanguageTag("nl-NL")));
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        return TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))),
                Packs.forDevice("NL", ZONE, Locale.ROOT).pack(), NOW, Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4))).chronicle();
    }

    private static VaultPlan vault(Chronicle c, long n) {
        return VaultSurface.generate(c, SITES, ADDRESS, Draws.of(Seed.of(n, 5)));
    }

    @Test
    void vaultHoldsTheAccountsOfTheStory() {
        int entries = 0;
        for (long n = 0; n < 15; n++) {
            Chronicle c = chronicle(n);
            Set<String> companies = new HashSet<>();
            c.events().stream().filter(e -> (e.kind() == EventKind.ORDER || e.kind() == EventKind.LOGIN) && !e.company().isEmpty())
                    .forEach(e -> companies.add(e.company()));
            for (VaultEntry e : vault(c, n).entries()) {
                SiteData.Site site = SITES.site(e.domain()).orElseThrow();
                assertTrue(companies.contains(site.company()), "an account of a company the story never meets: " + e.domain());
                Event first = c.event(e.origin().id()).orElseThrow();
                assertEquals(site.company(), first.company());
                assertFalse(e.created().isAfter(first.start()), "the account is made after its first event: " + e);
                assertFalse(e.created().isBefore(c.phoneStart()));
                entries++;
            }
        }
        assertTrue(entries > 10, "entries " + entries);
    }

    @Test
    void userNameIsTheDecoyMailAddress() {
        for (long n = 0; n < 8; n++) {
            vault(chronicle(n), n).entries().forEach(e -> assertEquals(ADDRESS, e.username()));
        }
    }

    @Test
    void passwordsAreNeverAGivenValue() {
        Set<String> seen = new HashSet<>();
        for (long n = 0; n < 15; n++) {
            for (VaultEntry e : vault(chronicle(n), n).entries()) {
                assertTrue(e.password().length() >= 12, e.domain());
                assertTrue(seen.add(e.password()), "a password twice: " + e.domain());
                assertFalse(e.password().equalsIgnoreCase(ADDRESS) || e.password().toLowerCase(Locale.ROOT).contains("sam"), e.domain());
            }
        }
    }

    @Test
    void noAddressNoEntry() {
        Chronicle c = chronicle(1);
        assertEquals(List.of(), VaultSurface.generate(c, SITES, "", Draws.of(Seed.of(1, 5))).entries());
        assertEquals(List.of(), VaultSurface.generate(c, SITES, null, Draws.of(Seed.of(1, 5))).entries());
    }

    @Test
    void noBankHasAnEntry() {
        for (long n = 0; n < 15; n++) {
            vault(chronicle(n), n).entries().forEach(e -> assertTrue(SITES.site(e.domain()).orElseThrow().kind() != SiteData.Kind.BANK, e.domain()));
        }
    }

    @Test
    void oneEntryPerSiteInTheOrderTheyWereMade() {
        for (long n = 0; n < 8; n++) {
            List<VaultEntry> entries = vault(chronicle(n), n).entries();
            assertEquals(entries.size(), entries.stream().map(VaultEntry::domain).distinct().count());
            for (int i = 1; i < entries.size(); i++) {
                assertFalse(entries.get(i).created().isBefore(entries.get(i - 1).created()));
            }
        }
    }

    @Test
    void sameSeedSameVault() {
        assertEquals(vault(chronicle(6), 6), vault(chronicle(6), 6));
    }
}
