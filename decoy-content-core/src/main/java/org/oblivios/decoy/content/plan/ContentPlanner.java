// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundlePicker;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.ChronicleBuilder;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.data.MailTexts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.SetupInputs;
import org.oblivios.decoy.content.review.ReviewEdits;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.pool.ConversationPlacer;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.pool.Judge;
import org.oblivios.decoy.content.pool.Leanings;
import org.oblivios.decoy.content.pool.Placed;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.Rewriter;
import org.oblivios.decoy.content.pool.WorldJudge;
import org.oblivios.decoy.content.style.Typos;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.story.Timeline;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.style.Styles;
import org.oblivios.decoy.content.surface.AppsSurface;
import org.oblivios.decoy.content.surface.BrowserSurface;
import org.oblivios.decoy.content.surface.CalendarPlan;
import org.oblivios.decoy.content.surface.CalendarSurface;
import org.oblivios.decoy.content.surface.DeviceSurface;
import org.oblivios.decoy.content.surface.MailSurface;
import org.oblivios.decoy.content.surface.MediaPlan;
import org.oblivios.decoy.content.surface.MediaSurface;
import org.oblivios.decoy.content.surface.NetworkSurface;
import org.oblivios.decoy.content.surface.People;
import org.oblivios.decoy.content.surface.PeopleSurface;
import org.oblivios.decoy.content.surface.TracesSurface;
import org.oblivios.decoy.content.surface.TravelPlan;
import org.oblivios.decoy.content.surface.UsageSurface;
import org.oblivios.decoy.content.surface.VaultSurface;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;

/**
 * Builds the whole plan from the persona inputs, the owner's counted volume and choices, and one seed. Every surface
 * draws from its own named stream of that seed, so the surfaces do not shift each other's values.
 *
 * <p>Throws {@link IllegalArgumentException} for a country without number data or without place data:
 * there is no plan without contacts, and no number is invented. The setup shows that as the refusal of the country
 * step and offers another country. It throws {@code no conversation pool for <tag>} when the pool holds no conversation
 * in the persona's language: the personal threads come only from the pool, and only a conversation of format 2 is placed
 * ({@link ConversationPlacer}); a pool without one gives a plan with no conversation and a warning. The conversations are
 * placed between the frame of the chronicle and its completion, so the events they bring are in the chronicle. Each
 * placed conversation is rewritten by {@code rewriter} and judged by {@code judge} (the local model on the device),
 * and the slips of typing come last. One of {@code bundles} words the
 * decoy (ADR-340); it throws when none fits the persona's language and age.
 */
public final class ContentPlanner {
    private ContentPlanner() {}

    public static ContentPlan build(PersonaProfile profile, SetupInputs setup, ReviewEdits edits, Seed seed,
            List<PoolConversation> pool, List<Bundle> bundles, Rewriter rewriter, Judge judge) {
        if (!edits.isEmpty()) {
            // shortcut: the review is not built, so edits are refused rather than dropped (plan Task 28)
            throw new IllegalArgumentException("edits: the review edits are not applied yet");
        }
        PersonaInputs in = profile.inputs();
        Instant now = setup.now();
        Draws draws = Draws.of(seed);
        CountryPack pack = Packs.forDevice(in.countryCode(), in.zone(), in.locale()).pack();
        DataSet data = DataSet.of(pack.code());
        Persona persona = Persona.derive(draws, profile, now.atZone(in.zone()).toLocalDate(), pack, data);
        if (pool.stream().noneMatch(c -> c.language().equals(persona.language()))) {
            throw new IllegalArgumentException("no conversation pool for " + persona.language());
        }
        try {
            data.names(persona.background());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("background: " + e.getMessage(), e);
        }
        data.numbers(); // records the version of the number formats the contacts are drawn from
        data.sites(); // records the version of the sites the browser and the vault are drawn from
        data.network(); // records the version of the network names (WorldBuilder and NetworkSurface read it)
        Bundle bundle = BundlePicker.pick(bundles, persona, draws);
        VolumeModel volume = VolumeModel.fromCounts(setup.counts(), draws);
        World world = WorldBuilder.build(persona, pack, data, bundle, draws);
        LanguagePack lang = LanguagePack.of(persona.language());
        // The placer needs the style book, the style book needs the contacts, and the calls of the contacts need the
        // chronicle that the placed conversations complete. The contacts of the frame are the same people, so they give
        // the style book; the people are made again from the complete chronicle below.
        Chronicle frame = ChronicleBuilder.frame(persona, world, data, volume, now, draws);
        People framePeople = PeopleSurface.generate(persona, world, frame, pack, draws);
        StyleBook styles = Styles.book(persona, framePeople, draws);
        Map<String, Contact> contactsById = new HashMap<>();
        framePeople.contacts().forEach(c -> contactsById.put(c.id(), c));
        WorldJudge worldJudge = judge == null ? null
                : (c, self, others) -> judge.judge(c, persona, others.stream().map(o -> contactsById.get(o.id())).toList());
        Placed placed = ConversationPlacer.place(world, frame, styles, lang, pack, pool, draws, Leanings.of(persona), rewriter,
                worldJudge);
        Chronicle chronicle = ChronicleBuilder.complete(frame, placed.events(), world, data, draws);
        Timeline timeline = Timeline.of(chronicle, world, lang);
        People generated = PeopleSurface.withGroups(PeopleSurface.generate(persona, world, chronicle, pack, draws), world,
                bundle, persona.facts());
        // the slips come last, after the rewrite and the judge, so that no decoy has the slips of the pool
        Set<String> keep = names(world);
        List<FilledConversation> conversations = placed.conversations().stream()
                .map(c -> Typos.apply(c, styles, lang, keep, draws.stream("typos." + c.poolId()))).toList();
        List<FilledConversation> reserve = placed.reserve().stream()
                .map(c -> Typos.apply(c, styles, lang, keep, draws.stream("typos." + c.poolId()))).toList();
        People people = PeopleSurface.withConversations(generated, conversations);

        CalendarPlan calendar = CalendarSurface.generate(persona, world, chronicle, people, pack, bundle, draws);
        TravelPlan travel = new TravelPlan(chronicle.trips());
        MediaPlan media = MediaSurface.generate(volume, timeline, travel, pack, setup.cam(), setup.chosen(), draws);

        List<String> warnings = new ArrayList<>(volume.warnings());
        warnings.addAll(timeline.warnings());
        warnings.addAll(media.warnings());
        warnings.addAll(placed.unfilled());
        if (pool.stream().noneMatch(c -> c.format() == 2 && c.language().equals(persona.language()))) {
            warnings.add("pool: no conversation of format 2 in " + persona.language() + ", so no conversation is placed");
        }
        Map<String, String> versions = new TreeMap<>(data.versions());
        versions.put("pool", digest(pool));
        versions.put("bundle", bundle.id() + " " + digest(List.of(bundle)));
        return new ContentPlan(persona, world, chronicle, timeline, people, calendar, travel,
                DeviceSurface.generate(persona, world, chronicle, people, styles, setup.device(), data.spreads(), draws), NetworkSurface.generate(persona, world, chronicle, data.network(), draws),
                UsageSurface.generate(chronicle, setup.apps()), AppsSurface.generate(world, setup.apps(), setup.device()), BrowserSurface.generate(persona, world, chronicle, data.sites(), bundle, draws),
                VaultSurface.generate(chronicle, data.sites(), setup.mailAddress(), draws),
                TracesSurface.generate(chronicle, setup.device(), draws), media, MailSurface.generate(persona, world, chronicle, pack,
                        MailTexts.of(pack, LanguagePack.forService(pack, persona.language()).tag()), setup.probe(), draws), styles,
                conversations, reserve, warnings, versions, setup.simNumber(), setup.device());
    }

    /** The names and places the placer fills into a conversation: a slip never lands in one. */
    private static Set<String> names(World world) {
        Set<String> out = new HashSet<>();
        for (WorldPerson p : world.people()) {
            out.add(p.given().trim().split("\\s+")[0]);
            for (String called : new String[] {p.addressedAs(), p.addressesPersonaAs()}) {
                if (called != null && !called.isBlank()) {
                    out.add(called.trim());
                }
            }
        }
        for (WorldPlace place : world.places()) {
            for (String name : new String[] {place.name(), place.municipality()}) {
                if (name != null && !name.isBlank()) {
                    out.add(name.trim());
                }
            }
        }
        return out;
    }

    /** A pool and a bundle have no version of their own, so what they hold names them. */
    private static String digest(List<?> held) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            held.forEach(c -> sha.update(c.toString().getBytes(StandardCharsets.UTF_8)));
            return String.format("sha256:%016x", ByteBuffer.wrap(sha.digest()).getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }
}
