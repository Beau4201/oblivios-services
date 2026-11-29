// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.style.StyleVector;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.style.Styles;
import org.oblivios.decoy.content.world.World;

/** Task 21: the device settings as a view of the world, the chronicle and the persona's own messages. */
class DeviceTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final DeviceFacts FACTS = TestSetup.device();
    private static final Spreads SPREADS = DataSet.of("NL").spreads();
    private static final StyleBook CASUAL = book(Register.CASUAL);
    private static final StyleBook FORMAL = book(Register.FORMAL);

    record Setup(Persona persona, World world, Chronicle chronicle, People people) {
        DevicePlan plan(StyleBook styles, Optional<String> renamed, People with) {
            return DeviceSurface.generate(persona, world, chronicle, with, styles, FACTS, SPREADS, renamed,
                    Draws.of(Seed.of(7, 9)));
        }

        DevicePlan plan() {
            return plan(CASUAL, Optional.empty(), people);
        }
    }

    private static StyleBook book(Register register) {
        return new StyleBook(new StyleVector(register, StyleVector.Caps.LOWER, StyleVector.Punctuation.LIGHT, 0, 1,
                StyleVector.Length.SHORT, 0, 0), Map.of(), Map.of());
    }

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private static Setup setup(long n) {
        PersonaProfile profile = PersonaProfile.open(Profiles.inputs());
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.world(), told.chronicle(), told.people());
    }

    /** The people of {@code s} with one thread of the persona's own messages and one of the contact's. */
    private static People talking(Setup s, String own, String theirs) {
        Origin o = Origin.world(s.world().self().id());
        Instant at = s.chronicle().now().minusSeconds(3600);
        SmsThread thread = new SmsThread("+31600000000", null, List.of(
                new SmsMessage(at, at, false, own, true, null, SmsMessage.MessageStatus.SENT, null, o),
                new SmsMessage(at, at, true, theirs, true, null, SmsMessage.MessageStatus.RECEIVED, null, o)), List.of(), o);
        return new People(s.people().ownNumber(), s.people().contacts(), s.people().calls(), List.of(thread),
                s.people().voicemails(), s.people().blocked());
    }

    @Test
    void deviceNameIsThePlatformDefaultUnlessRenamed() {
        int renamed = 0;
        for (long n = 0; n < 80; n++) {
            Setup s = setup(n);
            boolean habit = s.world().habits().renamesDevice();
            assertEquals(FACTS.defaultDeviceName(), s.plan().deviceName(), "a name without a form of the language");
            String name = s.plan(CASUAL, Optional.of("Ada's phone"), s.people()).deviceName();
            if (habit) {
                renamed++;
                assertEquals("Ada's phone", name);
            } else {
                assertEquals(FACTS.defaultDeviceName(), name, "renamed without the habit");
            }
        }
        assertTrue(renamed > 0 && renamed < 80, "personas that rename the phone: " + renamed);
    }

    @Test
    void languagesInThePersonasOrder() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            DevicePlan d = s.plan();
            assertEquals(s.persona().languages(), d.languages());
            assertEquals("Layout nl", d.keyboardLayouts().get(0), "the layout of the first language");
            assertTrue(FACTS.keyboardLayouts().values().containsAll(d.keyboardLayouts()), "a layout the build lacks");
            assertEquals(Origin.world(s.world().self().id()), d.origin());
        }
    }

    @Test
    void learnedWordsComeFromTheMessages() {
        Setup s = setup(1);
        String contact = s.people().contacts().get(0).name().split("\\s+")[0];
        String own = "hoi " + contact + " ff ff ff de de de de morgen morgen morgen Zonderling ik ben er";
        String theirs = "Ontbijtkoek Ontbijtkoek Ontbijtkoek zzz zzz zzz";
        People talking = talking(s, own, theirs);

        List<String> casual = s.plan(CASUAL, Optional.empty(), talking).learnedWords();
        assertTrue(casual.contains(contact), "a name the persona typed, as typed: " + casual);
        assertTrue(casual.contains("ff"), "a short word typed often: " + casual);
        assertFalse(casual.contains("de"), "a stop word: " + casual);
        assertFalse(casual.contains("morgen"), "a long word is of the main dictionary: " + casual);
        assertFalse(casual.contains("Zonderling"), "a word typed once: " + casual);
        assertFalse(casual.contains("zzz") || casual.contains("Ontbijtkoek"), "what the contact typed: " + casual);

        List<String> formal = s.plan(FORMAL, Optional.empty(), talking).learnedWords();
        assertTrue(formal.contains(contact), "a name stays: " + formal);
        assertFalse(formal.contains("ff"), "a formal persona writes no abbreviation: " + formal);

        assertTrue(s.plan(CASUAL, Optional.empty(), talking(s, "hallo", "hoi")).learnedWords().stream()
                .noneMatch(w -> w.equals("hallo")), "a word nobody repeated");
        assertEquals(List.of(), s.plan().learnedWords(), "no message, no learned word");
    }

    @Test
    void aPlannerPlanLearnsOnlyWhatItsPersonaTyped() {
        org.oblivios.decoy.content.plan.ContentPlan p = org.oblivios.decoy.content.check.RuleFixtures.base();
        List<String> typed = p.people().threads().stream().flatMap(t -> t.messages().stream()).filter(m -> !m.incoming())
                .map(SmsMessage::body).toList();
        for (String word : p.device().learnedWords()) {
            assertTrue(typed.stream().anyMatch(b -> java.util.regex.Pattern.compile("(?<!\\p{L})" + word + "(?!\\p{L})").matcher(b).find()),
                    "learned, but never typed as written: " + word);
        }
    }

    @Test
    void ringtoneIsOfTheImage() {
        int standard = 0;
        Setup s = setup(3);
        for (long n = 0; n < 200; n++) {
            String ringtone = DeviceSurface.generate(s.persona(), s.world(), s.chronicle(), s.people(), CASUAL, FACTS, SPREADS,
                    Optional.empty(), Draws.of(Seed.of(n, 9))).ringtone();
            assertTrue(FACTS.ringtones().contains(ringtone), "a ringtone the build lacks: " + ringtone);
            if (ringtone.equals(FACTS.defaultRingtone())) {
                standard++;
            }
        }
        assertTrue(standard > 160 && standard < 200, "the default is the usual one: " + standard + " of 200");
    }

    @Test
    void dndOnlyByHabit() {
        int on = 0;
        for (long n = 0; n < 80; n++) {
            Setup s = setup(n);
            DevicePlan d = s.plan();
            if (s.world().habits().dnd()) {
                on++;
                assertEquals(s.chronicle().routine().sleepWorkday(), d.dndFrom());
                assertEquals(s.chronicle().routine().wakeWorkday(), d.dndTo());
            } else {
                assertNull(d.dndFrom());
                assertNull(d.dndTo());
            }
        }
        assertTrue(on > 0 && on < 80, "personas with Do Not Disturb: " + on);
    }
}
