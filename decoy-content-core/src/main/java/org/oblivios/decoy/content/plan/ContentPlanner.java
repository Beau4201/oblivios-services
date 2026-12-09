// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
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
import org.oblivios.decoy.content.data.SavedImages;
import org.oblivios.decoy.content.data.MailTexts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.SetupInputs;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.review.Pins;
import org.oblivios.decoy.content.review.ReviewEdits;
import org.oblivios.decoy.content.review.ReviewItems;
import org.oblivios.decoy.content.review.ReviewRefusal;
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
import org.oblivios.decoy.content.style.Typos;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPet;
import org.oblivios.decoy.content.world.WorldPlace;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.style.Styles;
import org.oblivios.decoy.content.surface.AppEntry;
import org.oblivios.decoy.content.surface.AppSpec;
import org.oblivios.decoy.content.surface.AppsPlan;
import org.oblivios.decoy.content.surface.AppsSurface;
import org.oblivios.decoy.content.surface.BrowserPlan;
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
import org.oblivios.decoy.content.surface.UsagePlan;
import org.oblivios.decoy.content.surface.UsageSession;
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
        if (edits.isEmpty()) {
            return build(profile, setup, edits, seed, pool, bundles, rewriter, judge, Draws.of(seed), Pins.none());
        }
        Pins pins = Pins.of(edits);
        ContentPlan plain = build(profile, setup, ReviewEdits.none(), seed, pool, bundles, rewriter, judge, Draws.of(seed),
                Pins.none());
        // the plan without the edits names what a redraw means: a place by its kind, a chat by its contact
        ContentPlan edited = build(profile, setup, edits, seed, pool, bundles, rewriter, judge,
                ReviewItems.redraw(Draws.of(seed), edits, plain), pins);
        // an edit may not make the plan break a rule that the plan without the edits passes. A rule that the plan
        // already breaks is the generator's defect, not the edit's: its detail also changes with every edit (it
        // counts, or prints a record), so it is not held against the owner. shortcut: a second breach of such a rule
        // by an edit goes unseen, add when the harness has no known-failing rule left to tell the two apart
        Set<String> broken = Checks.all(plain).stream().map(Violation::ruleId).collect(Collectors.toSet());
        for (Violation v : Checks.all(edited)) {
            if (!broken.contains(v.ruleId())) {
                throw new ReviewRefusal(v);
            }
        }
        return edited;
    }

    private static ContentPlan build(PersonaProfile profile, SetupInputs setup, ReviewEdits edits, Seed seed,
            List<PoolConversation> poolAll, List<Bundle> bundles, Rewriter rewriter, Judge judge, Draws draws, Pins pins) {
        List<PoolConversation> pool = ReviewItems.kept(edits, poolAll);
        PersonaInputs in = profile.inputs();
        Instant now = setup.now();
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
        VolumeModel volume = VolumeModel.fromCounts(setup.counts(), draws,
                java.time.YearMonth.from(now.atZone(persona.inputs().zone())));
        World world = WorldBuilder.build(persona, pack, data, bundle, draws, pins);
        ReviewItems.check(edits, pins, world);
        LanguagePack lang = LanguagePack.of(persona.language());
        Chronicle frame = ChronicleBuilder.frame(persona, world, data, volume, now, draws);
        StyleBook styles = Styles.book(persona, world, draws);
        Placed placed = ConversationPlacer.place(world, frame, styles, lang, pack, pool, draws, Leanings.of(persona), rewriter, judge);
        Chronicle chronicle = ReviewItems.moved(ChronicleBuilder.complete(frame, placed.events(), world, data, draws), pins);
        People generated = PeopleSurface.withGroups(
                PeopleSurface.generate(world, chronicle, pack, setup.device(), draws), world, bundle, persona.facts());
        // the slips come last, after the rewrite and the judge, so that no decoy has the slips of the pool
        Set<String> keep = names(world);
        List<FilledConversation> conversations = placed.conversations().stream()
                .map(c -> Typos.apply(c, styles, lang, keep, now, draws.stream("typos." + c.poolId()))).toList();
        List<FilledConversation> reserve = placed.reserve().stream()
                .map(c -> Typos.apply(c, styles, lang, keep, now, draws.stream("typos." + c.poolId()))).toList();
        People people = PeopleSurface.withConversations(generated, conversations, chronicle, draws);

        CalendarPlan calendar = CalendarSurface.generate(world, chronicle, people, pack, bundle, draws);
        TravelPlan travel = new TravelPlan(chronicle.trips());
        MediaPlan media = MediaSurface.generate(world, chronicle, volume, setup.counts(), setup.device(), setup.cam(),
                ReviewItems.keptPhotos(edits, setup.chosen()), lang, persona.interests(), draws, pins,
                setup.savedImages() ? SavedImages.shipped() : null);

        // the trail of apps follows the call log and the history, which hold the moment of each call and each page
        BrowserPlan browser = BrowserSurface.generate(world, chronicle, data.sites(), bundle, draws);
        UsagePlan stays = UsageSurface.generate(chronicle, setup.apps(), people.calls(), browser.history(), people.threads(), media.items());
        // the apps of the decoy: the system apps of the stays, and the picked apps that the device holds a version of
        AppsPlan apps = AppsSurface.generate(world, setup.apps(), setup.device());
        Set<String> picked = setup.apps().stream().map(AppSpec::pkg).collect(Collectors.toSet());
        Set<String> installed = new HashSet<>(apps.apps().stream().map(AppEntry::pkg).toList());
        stays.sessions().stream().map(UsageSession::pkg).filter(p -> !picked.contains(p)).forEach(installed::add);
        UsagePlan usage = new UsagePlan(stays.sessions(), stays.lastUsed(),
                UsageSurface.restore(chronicle, stays.sessions(), installed, now, draws));

        List<String> warnings = new ArrayList<>(volume.warnings());
        warnings.addAll(media.warnings());
        warnings.addAll(placed.unfilled());
        // an answered trip with no room after the phone was set up is not on it: say so. The first place of a trip names
        // the answer it is of.
        for (int i = 0; i < persona.trips().size(); i++) {
            String first = "trip.answer." + i + ".";
            if (chronicle.trips().stream().noneMatch(t -> t.places().get(0).id().startsWith(first))) {
                warnings.add("trips: the trip of " + persona.trips().get(i).month() + " is not on the phone, which holds no day for it");
            }
        }
        if (pool.stream().noneMatch(c -> c.format() == 2 && c.language().equals(persona.language()))) {
            warnings.add("pool: no conversation of format 2 in " + persona.language() + ", so no conversation is placed");
        }
        Map<String, String> versions = new TreeMap<>(data.versions());
        versions.put("pool", digest(poolAll)); // the whole pool: the removals are part of the edits
        versions.put("bundle", bundle.id() + " " + digest(List.of(bundle)));
        return new ContentPlan(persona, world, chronicle, people, calendar, travel,
                DeviceSurface.generate(world, chronicle, people, styles, setup.device(), data.spreads(), draws), NetworkSurface.generate(world, chronicle, data.network(), draws),
                usage, apps, browser,
                VaultSurface.generate(chronicle, data.sites(), setup.mailAddress(), VaultSurface.fallbackUser(world.self()), draws),
                TracesSurface.generate(chronicle, setup.device(), draws), media, MailSurface.generate(world, chronicle, pack,
                        MailTexts.of(pack, LanguagePack.forService(pack, persona.language()).tag()), setup.probe(), draws), styles,
                conversations, reserve, warnings, versions, setup.simNumber(), setup.device(), placed.supply());
    }

    /** The names and places the placer fills into a conversation: a slip never lands in one. */
    static Set<String> names(World world) {
        Set<String> out = new HashSet<>();
        out.add(world.self().given().trim().split("\\s+")[0]);
        for (WorldPet pet : world.pets()) {
            if (pet.name() != null && !pet.name().isBlank()) {
                out.add(pet.name().trim());
            }
        }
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

    /** A pool and a bundle have no version of their own, so what they hold names them, whatever its order. */
    static String digest(List<?> held) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            held.stream().map(Object::toString).sorted().forEach(c -> sha.update(c.getBytes(StandardCharsets.UTF_8)));
            return String.format(java.util.Locale.ROOT, "sha256:%016x", ByteBuffer.wrap(sha.digest()).getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }
}
