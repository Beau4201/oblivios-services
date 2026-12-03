// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;

/** The styles of the persona and its contacts (the style section of the persona design). */
public final class Styles {
    /** Relations towards which the persona writes one register step more formally. */
    private static final Set<Relation> FORMAL_TOWARDS = EnumSet.of(Relation.PARENT, Relation.STEP_PARENT, Relation.GRANDPARENT,
            Relation.IN_LAW, Relation.RELATIVE, Relation.COLLEAGUE, Relation.MANAGER, Relation.REPORT, Relation.CLIENT, Relation.TEACHER,
            Relation.CHILDMINDER, Relation.LANDLORD, Relation.TENANT, Relation.TRADESPERSON, Relation.MARKETPLACE);
    private static final Set<Relation> FRIENDS = EnumSet.of(Relation.FRIEND, Relation.BEST_FRIEND, Relation.OLD_FRIEND);
    /** The chance that the persona takes over the way a contact ends a message, [assumption]. */
    private static final double TAKES_OVER = 0.3;

    private Styles() {}

    /**
     * The style of the persona (the chosen one, or its age band, with no voice when it sends none), its style towards
     * each contact, and the style of every contact, each contact from its own named stream. The style towards a contact
     * shares what the two have in common: half of the emoji of each, and now and then the way the contact ends a message.
     */
    public static StyleBook book(Persona p, World world, Draws s) {
        StyleVector own = p.voiceNotes() ? p.style() : p.style().withVoiceRate(0);
        LanguagePack lang = LanguagePack.of(p.language());
        Map<String, StyleVector> towards = new HashMap<>();
        Map<String, StyleVector> contacts = new HashMap<>();
        for (WorldPerson c : world.people()) {
            if (c.phone() == null) {
                continue;
            }
            RandomGenerator r = s.stream("style." + c.id());
            int age = p.today().getYear() - c.birthDate().getYear();
            StyleVector v = ageBand(age, lang, r);
            if (FRIENDS.contains(c.relation())) {
                Register reg = step(own.register(), r.nextInt(3) - 1);
                if (reg == Register.STREET && own.register() != Register.STREET) {
                    reg = Register.CASUAL; // street slang comes only from a street persona's friends
                }
                v = v.withRegister(reg);
            } else if (c.relation() == Relation.COLLEAGUE && v.register().ordinal() > Register.NEUTRAL.ordinal()) {
                v = v.withRegister(Register.NEUTRAL);
            }
            if (age >= 55) {
                v = new StyleVector(v.register(), Caps.STANDARD, Punctuation.FULL, v.emojiRate(), v.burst(), v.length(),
                        v.typoRate(), v.voiceRate());
            }
            contacts.put(c.id(), v);
            boolean takesOver = s.stream("pair." + c.id()).nextDouble() < TAKES_OVER;
            towards.put(c.id(), new StyleVector(FORMAL_TOWARDS.contains(c.relation()) ? step(own.register(), -1) : own.register(),
                    own.caps(), takesOver ? v.punctuation() : own.punctuation(), (own.emojiRate() + v.emojiRate()) / 2, own.burst(),
                    own.length(), own.typoRate(), own.voiceRate()));
        }
        return new StyleBook(own, towards, contacts);
    }

    /**
     * The style of a writer of this age: the values measured in the real chats of the language ({@code style.band.*},
     * written from the habits file), the emoji and slip rates varied by at most 30 percent per writer. The register is
     * not measured: it is casual below 45 and neutral from there, one step either way in half the writers, never into
     * {@code STREET}; the share of voice messages follows the age.
     */
    public static StyleVector ageBand(int age, LanguagePack lang, RandomGenerator r) {
        String band = band(lang, age);
        Register reg = age < 45 ? Register.CASUAL : Register.NEUTRAL;
        int roll = r.nextInt(4);
        if (roll == 0) {
            reg = step(reg, -1);
        } else if (roll == 1 && reg != Register.CASUAL) {
            reg = step(reg, 1);
        }
        Caps caps = r.nextDouble() < share(lang, band, "lower") ? Caps.LOWER : Caps.STANDARD;
        double mark = r.nextDouble();
        double none = share(lang, band, "punct-none");
        Punctuation punct = mark < none ? Punctuation.NONE : mark < none + share(lang, band, "punct-full") ? Punctuation.FULL : Punctuation.LIGHT;
        Length length = r.nextDouble() < share(lang, band, "short") ? Length.SHORT : Length.MEDIUM;
        double turn = r.nextDouble();
        int burst = 1;
        for (double sum = share(lang, band, "burst-1"); turn >= sum && burst < 4; ) {
            burst++;
            sum += share(lang, band, "burst-" + burst);
        }
        double voice = age < 25 ? 0.10 : age < 45 ? 0.08 : age < 65 ? 0.05 : 0.03;
        return new StyleVector(reg, caps, punct, vary(share(lang, band, "emoji"), r), burst, length,
                vary(share(lang, band, "typo"), r), Math.min(1.0, vary(voice, r)));
    }

    /** The band of the language's data that holds the age, as {@code from-to}. */
    private static String band(LanguagePack lang, int age) {
        for (String band : lang.list("style.bands")) {
            String[] range = band.split("-");
            if (age >= Integer.parseInt(range[0]) && age <= Integer.parseInt(range[1])) {
                return band;
            }
        }
        throw new IllegalStateException("language " + lang.tag() + " has no style band for age " + age);
    }

    private static double share(LanguagePack lang, String band, String field) {
        return Double.parseDouble(lang.text("style.band." + band + "." + field));
    }

    /** The register {@code steps} away (negative is more formal), bounded at both ends. */
    public static Register step(Register r, int steps) {
        int i = Math.max(0, Math.min(Register.values().length - 1, r.ordinal() + steps));
        return Register.values()[i];
    }

    private static double vary(double v, RandomGenerator r) {
        return v * (0.7 + 0.6 * r.nextDouble());
    }
}
