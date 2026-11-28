// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.Transport;

class BundlePickerTest {
    private static final Persona P = persona();

    private static Persona persona() {
        var in = PlanHarness.inputs("nl", "NL");
        CountryPack pack = Packs.forDevice(in.countryCode(), in.zone(), in.locale()).pack();
        return Persona.derive(Draws.of(Seed.of(4, 4)),
                PersonaProfile.builder(in).birthYear(1990).transport(Transport.BIKE).build(),
                PlanHarness.NOW.atZone(ZoneOffset.UTC).toLocalDate(), pack, DataSet.of(pack.code()));
    }

    private static Bundle bundle(String id, String lang, int from, int to, Fact... requires) {
        return bundle(id, lang, P.gender(), from, to, requires);
    }

    private static Bundle bundle(String id, String lang, Gender gender, int from, int to, Fact... requires) {
        return new Bundle(id, lang, gender, from, to, Set.of(requires), List.of(new BundleLine(BundleKind.NOTE_TODO, "zz", Set.of())));
    }

    @Test
    void onlyAFittingBundleIsPicked() {
        int age = P.age();
        List<Bundle> all = List.of(bundle("lang", "en", 0, 99), bundle("young", "nl", 0, age - 1),
                bundle("old", "nl", age + 1, 99), bundle("car", "nl", 0, 99, Fact.CAR),
                bundle("fits", "nl", age, age, Fact.BIKE),
                bundle("gender", "nl", P.gender() == Gender.MALE ? Gender.FEMALE : Gender.MALE, 0, 99));
        for (int n = 0; n < 30; n++) {
            assertEquals("fits", BundlePicker.pick(all, P, Draws.of(Seed.of(n, n))).id());
        }
    }

    @Test
    void noFittingBundleIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BundlePicker.pick(List.of(bundle("lang", "en", 0, 99)), P, Draws.of(Seed.of(1, 1))));
        assertEquals("no writer bundle fits language nl, " + P.gender() + ", age " + P.age(), e.getMessage());
    }

    @Test
    void aLineThePersonaCannotShowIsNotOne() {
        Bundle b = new Bundle("a", "nl", Gender.FEMALE, 0, 99, Set.of(), List.of(
                new BundleLine(BundleKind.NOTE_TODO, "xx", Set.of(Fact.DOG)),
                new BundleLine(BundleKind.NOTE_TODO, "yy", Set.of()),
                new BundleLine(BundleKind.CONTACT_GROUP_WORK, "zz", Set.of())));
        assertEquals(List.of("yy"), b.lines(BundleKind.NOTE_TODO, Set.of()).stream().map(BundleLine::text).toList());
        assertEquals(2, b.lines(BundleKind.NOTE_TODO, Set.of(Fact.DOG)).size());
        assertEquals(List.of(), b.lines(BundleKind.CONTACT_GROUP_WORK, Set.of()));
        assertEquals(1, b.lines(BundleKind.CONTACT_GROUP_WORK, Set.of(Fact.WORKS)).size());
    }

    @Test
    void sameDrawsSameBundle() {
        List<Bundle> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            all.add(bundle("b-" + i, "nl", 0, 99));
        }
        List<Bundle> reversed = new ArrayList<>(all);
        Collections.reverse(reversed);
        Set<String> picked = new HashSet<>();
        for (int n = 0; n < 40; n++) {
            Draws d = Draws.of(Seed.of(n, 31L * n));
            String id = BundlePicker.pick(all, P, d).id();
            assertEquals(id, BundlePicker.pick(reversed, P, d).id(), "the order of the file must not matter");
            picked.add(id);
        }
        assertEquals(true, picked.size() > 5, picked.toString());
    }
}
