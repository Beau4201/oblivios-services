// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleKind;
import org.oblivios.decoy.content.bundle.BundleKind.Slot;
import org.oblivios.decoy.content.bundle.BundleLine;
import org.oblivios.decoy.content.chronicle.Bursts;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.data.SiteData.CookieSpec;
import org.oblivios.decoy.content.data.SiteData.Form;
import org.oblivios.decoy.content.data.SiteData.Kind;
import org.oblivios.decoy.content.data.SiteData.Site;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The browser of the decoy as a view of the story: visits caused by events (an order, a payment or a log-in online,
 * the searches before a trip or a gift) and the persona's own habit, in bursts seconds apart, only at addresses of
 * forms the site shows and with the title that page has (ADR-336: a page whose title was not read is not visited). A
 * site is visited only when the data holds it, so a company without a read site leaves no visit. The cookies are
 * those a visited site publishes, valid at {@code now} and set at a visit; a site without a published list has none,
 * and none lives only for the session. History reaches back {@value #RETENTION_DAYS} days, as the browser keeps it.
 * {@code [assumption]} where a share below has no source.
 */
public final class BrowserSurface {
    public static final int RETENTION_DAYS = 90;

    /** The pages a phone browser visits a day on average (Vassio and others, docs/research/decoy-content-sources.md), times the persona's browsing. */
    private static final double VISITS_PER_DAY = 10;
    /** How many sites the persona goes to out of habit, [assumption]. */
    private static final int FAVOURITES_FROM = 5;
    private static final int FAVOURITES_TO = 12;
    private static final double ZIPF = 1.1;
    private static final Duration SAME_BURST = Duration.ofMinutes(10);
    private static final double RELOAD = 0.5;
    private static final double BOOKMARKED_TYPED = 0.5;
    private static final int MOST_BOOKMARKS = 4;
    private static final int MOST_TABS = 3;
    private static final Duration TABS_WITHIN = Duration.ofDays(2);
    private static final double GIFT_SEARCH = 0.15;
    private static final int LONGEST_STAY_SECONDS = 1800;
    private static final double MEAN_STAY_SECONDS = 60;
    /** The habit kinds: sites a person goes to by habit, not because an event took them there. */
    private static final Set<Kind> HABIT = EnumSet.of(Kind.NEWS, Kind.WEATHER, Kind.TRANSPORT, Kind.TECH, Kind.GOVERNMENT,
            Kind.MARKETPLACE, Kind.PROPERTY);

    private BrowserSurface() {}

    public static BrowserPlan generate(World world, Chronicle chronicle, SiteData sites, Bundle words, Draws draws) {
        View v = new View(world, chronicle, sites, words, draws);
        List<Site> favourites = v.favourites();
        List<Visit> history = new ArrayList<>();
        List<Bookmark> bookmarks = v.bookmarks(favourites);
        Set<String> saved = new LinkedHashSet<>();
        bookmarks.forEach(b -> saved.add(b.url()));
        v.habit(favourites, saved, history);
        v.caused(history);
        v.searches(history);
        history.sort(Comparator.comparing(Visit::at).thenComparing(Visit::url));
        leaveBeforeTheNext(history, chronicle.now());
        return new BrowserPlan(history, v.cookies(history), bookmarks, v.tabs(history));
    }

    /**
     * A page is left when the next one opens: a visit never lasts past the next visit's start, so a reload does not
     * overlap the page it replaces (hostile reading, 2026-12-02), and the last one never past now. A visit that begins
     * less than a second before the next one lasts 0 seconds.
     */
    static void leaveBeforeTheNext(List<Visit> history, Instant now) {
        for (int i = 0; i < history.size(); i++) {
            Visit v = history.get(i);
            Instant until = i + 1 < history.size() ? history.get(i + 1).at() : now;
            long room = Math.max(0, java.time.Duration.between(v.at(), until).toSeconds());
            if (v.seconds() > room) {
                history.set(i, new Visit(v.domain(), v.url(), v.title(), v.at(), v.transition(), (int) room, v.presumes(), v.origin()));
            }
        }
    }

    private static final class View {
        private final World world;
        private final Chronicle chronicle;
        private final SiteData sites;
        private final Bundle words;
        private final Draws draws;
        private final Instant now;
        private final Instant from;
        private final Origin self;

        View(World world, Chronicle chronicle, SiteData sites, Bundle words, Draws draws) {
            this.world = world;
            this.chronicle = chronicle;
            this.sites = sites;
            this.words = words;
            this.draws = draws;
            this.now = chronicle.now();
            Instant window = now.minus(Duration.ofDays(RETENTION_DAYS));
            this.from = window.isBefore(chronicle.phoneStart()) ? chronicle.phoneStart() : window;
            this.self = Origin.world(world.self().id());
        }

        private boolean kept(Instant at) {
            return !at.isBefore(from) && at.isBefore(now);
        }

        private ZoneId zone(LocalDate day) {
            return chronicle.trips().stream().filter(t -> !day.isBefore(LocalDate.ofInstant(t.from(), chronicle.zone()))
                    && !day.isAfter(LocalDate.ofInstant(t.to(), chronicle.zone()))).findFirst().map(Trip::zone).orElse(chronicle.zone());
        }

        private static int seconds(RandomGenerator r) {
            return (int) Math.min(LONGEST_STAY_SECONDS, 5 + -Math.log(1 - r.nextDouble()) * MEAN_STAY_SECONDS);
        }

        private Visit visit(Site site, Form form, String words, Instant at, Visit.Transition how, Set<Fact> presumes, Origin origin,
                RandomGenerator r) {
            String title = form.search() ? form.title().replace("{q}", words) : form.title();
            return new Visit(site.domain(), site.url(form, form.search() ? URLEncoder.encode(words, StandardCharsets.UTF_8) : ""),
                    title, at, how, seconds(r), presumes, origin);
        }

        // ---- the sites of the persona -----------------------------------------------------------------------

        /** The sites the persona goes to by habit, the first the one it goes to most: a person has a few and a long tail. */
        List<Site> favourites() {
            RandomGenerator r = draws.stream("browser.favourites");
            List<Site> pool = new ArrayList<>();
            for (Kind k : HABIT) {
                pool.addAll(sites.ofKind(k));
            }
            sites.ofCompany(world.choices().supermarket()).ifPresent(pool::add);
            // the site of an interest is one more a person may go to by habit, not a certain one
            for (String interest : world.choices().interests()) {
                sites.ofInterest(interest).stream().filter(s -> !pool.contains(s)).forEach(pool::add);
            }
            pool.removeIf(s -> s.titled().isEmpty());
            pool.sort(Comparator.comparing(Site::domain));
            Shuffle.inPlace(pool, r);
            int n = Math.min(pool.size(), FAVOURITES_FROM + r.nextInt(FAVOURITES_TO - FAVOURITES_FROM + 1));
            return List.copyOf(pool.subList(0, n));
        }

        List<Bookmark> bookmarks(List<Site> favourites) {
            RandomGenerator r = draws.stream("browser.bookmarks");
            int n = Math.min(favourites.size(), r.nextInt(MOST_BOOKMARKS + 1));
            List<Bookmark> out = new ArrayList<>();
            for (Site s : favourites.subList(0, n)) {
                out.add(new Bookmark(s.url(s.home(), ""), s.home().title(), self));
            }
            return out;
        }

        // ---- visits -----------------------------------------------------------------------------------------

        /** The persona's own visits: days of bursts, each at a site of the habit, the first sites the most. */
        void habit(List<Site> favourites, Set<String> saved, List<Visit> out) {
            if (favourites.isEmpty()) {
                return;
            }
            double[] upTo = new double[favourites.size()];
            double sum = 0;
            for (int i = 0; i < upTo.length; i++) {
                sum += 1.0 / Math.pow(i + 1, ZIPF);
                upTo[i] = sum;
            }
            double mean = VISITS_PER_DAY * world.habits().activity().browsing();
            for (LocalDate day = LocalDate.ofInstant(from, chronicle.zone()); !day.isAfter(LocalDate.ofInstant(now, chronicle.zone())); day = day.plusDays(1)) {
                RandomGenerator r = draws.stream("browser.day." + day);
                Instant last = null;
                Site at = null;
                for (Instant when : Bursts.times(poisson(mean, r), day, zone(day), world.habits().rhythm(), chronicle.availability(), r)) {
                    if (!kept(when)) {
                        continue;
                    }
                    boolean again = last != null && Duration.between(last, when).compareTo(SAME_BURST) <= 0 && r.nextDouble() < RELOAD;
                    if (!again) {
                        double roll = r.nextDouble() * upTo[upTo.length - 1];
                        int i = 0;
                        while (i < upTo.length - 1 && roll >= upTo[i]) {
                            i++;
                        }
                        at = favourites.get(i);
                    }
                    String url = at.url(at.home(), "");
                    Visit.Transition how = again ? Visit.Transition.RELOAD
                            : saved.contains(url) && r.nextDouble() >= BOOKMARKED_TYPED ? Visit.Transition.BOOKMARK : Visit.Transition.TYPED;
                    out.add(visit(at, at.home(), "", when, how, Set.of(), self, r));
                    last = when;
                }
            }
        }

        private static int poisson(double mean, RandomGenerator r) {
            double limit = Math.exp(-mean);
            double product = r.nextDouble();
            int n = 0;
            while (product > limit) {
                product *= r.nextDouble();
                n++;
            }
            return n;
        }

        /** The visit that an order, a payment or a log-in online came from: the company's site, minutes before it. */
        void caused(List<Visit> out) {
            for (Event e : chronicle.events()) {
                boolean online = e.kind() == EventKind.ORDER || e.kind() == EventKind.PAYMENT || e.kind() == EventKind.LOGIN
                        || e.kind() == EventKind.BOOKING;
                if (!online || !e.traces().contains(Trace.VISIT) || e.company().isEmpty()) {
                    continue;
                }
                Optional<Site> site = sites.ofCompany(e.company()).filter(s -> !s.titled().isEmpty());
                if (site.isEmpty()) {
                    continue;
                }
                RandomGenerator r = draws.stream("browser.cause." + e.id());
                Instant at = e.start().minusSeconds(20 + r.nextInt(280));
                if (!chronicle.availability().free(at)) {
                    at = e.start();
                }
                if (kept(at)) {
                    out.add(visit(site.get(), site.get().home(), "", at, Visit.Transition.TYPED, Set.of(), Origin.event(e.id()), r));
                }
            }
        }

        // ---- searches ---------------------------------------------------------------------------------------

        /** The words of a search as the persona's bundle writes them, the facts they presume, none where no line fits. */
        private Optional<Map.Entry<String, Set<Fact>>> write(BundleKind kind, Map<Slot, String> values, RandomGenerator r) {
            List<Map.Entry<String, Set<Fact>>> usable = new ArrayList<>();
            for (BundleLine line : words.lines(kind, world.choices().facts())) {
                String text = line.text();
                boolean fits = true;
                for (Slot s : Slot.values()) {
                    if (text.contains("{" + s.name() + "}")) {
                        String value = values.get(s);
                        if (value == null || value.isBlank()) {
                            fits = false;
                        } else {
                            text = text.replace("{" + s.name() + "}", value);
                        }
                    }
                }
                if (fits && !text.contains("{")) {
                    Set<Fact> tag = EnumSet.noneOf(Fact.class);
                    tag.addAll(kind.requires());
                    tag.addAll(line.presumes());
                    usable.add(Map.entry(text, tag));
                }
            }
            return usable.isEmpty() ? Optional.empty() : Optional.of(usable.get(r.nextInt(usable.size())));
        }

        /** Searches before a trip is booked and before a birthday; each is a visit to the search engine's results page. */
        void searches(List<Visit> out) {
            Optional<Site> engine = sites.ofKind(Kind.SEARCH).stream().filter(s -> s.search().isPresent()).findFirst();
            if (engine.isEmpty()) {
                return;
            }
            Site google = engine.get();
            Form form = google.search().orElseThrow();
            for (Trip trip : chronicle.trips()) {
                if (trip.places().isEmpty()) {
                    continue;
                }
                Instant booked = chronicle.events().stream().filter(e -> e.kind() == EventKind.BOOKING
                        && e.origin().equals(Origin.event(trip.id()))).map(Event::start).min(Comparator.naturalOrder())
                        .orElse(trip.from().minus(Duration.ofDays(14)));
                Map<Slot, String> values = new EnumMap<>(Slot.class);
                values.put(Slot.PLACE, trip.places().get(0).name());
                searchesBefore(out, google, form, BundleKind.SEARCH_TRIP, values, booked, 7, 3, "trip." + trip.id(), Origin.event(trip.id()));
            }
            for (Event e : chronicle.events()) {
                // nobody searches a gift for the persona's own birthday
                if (e.kind() == EventKind.BIRTHDAY && !e.people().contains(world.self().id())
                        && draws.stream("browser.gift.pick." + e.id()).nextDouble() < GIFT_SEARCH) {
                    searchesBefore(out, google, form, BundleKind.SEARCH_GIFT, Map.of(), e.start(), 5, 2, "gift." + e.id(), Origin.event(e.id()));
                }
            }
        }

        /** One to {@code most} searches on a day up to {@code days} before {@code anchor}, in a burst. */
        private void searchesBefore(List<Visit> out, Site google, Form form, BundleKind kind, Map<Slot, String> values, Instant anchor,
                int days, int most, String name, Origin origin) {
            RandomGenerator r = draws.stream("browser.search." + name);
            LocalDate day = LocalDate.ofInstant(anchor, chronicle.zone()).minusDays(1 + r.nextInt(days));
            for (Instant at : Bursts.times(1 + r.nextInt(most), day, zone(day), world.habits().rhythm(), chronicle.availability(), r)) {
                if (!kept(at) || !at.isBefore(anchor)) {
                    continue;
                }
                write(kind, values, r).ifPresent(w -> out.add(visit(google, form, w.getKey(), at, Visit.Transition.GENERATED,
                        w.getValue(), origin, r)));
            }
        }

        // ---- cookies and tabs -------------------------------------------------------------------------------

        /**
         * The cookies a site publishes, from the visit that set them: set at the first visit and again at the first visit
         * after one ran out, so every one is valid at {@code now}; a cookie with no visit to set it is left out.
         */
        List<Cookie> cookies(List<Visit> history) {
            Map<String, List<Visit>> byDomain = new TreeMap<>();
            history.forEach(v -> byDomain.computeIfAbsent(v.domain(), d -> new ArrayList<>()).add(v));
            List<Cookie> out = new ArrayList<>();
            for (Map.Entry<String, List<Visit>> e : byDomain.entrySet()) {
                Optional<Site> site = sites.site(e.getKey());
                if (site.isEmpty()) {
                    continue;
                }
                for (CookieSpec spec : site.get().cookies()) {
                    Visit setBy = e.getValue().get(0);
                    Duration lives = Duration.ofDays(spec.days());
                    while (!setBy.at().plus(lives).isAfter(now)) {
                        Instant ran = setBy.at().plus(lives);
                        setBy = e.getValue().stream().filter(x -> !x.at().isBefore(ran)).findFirst().orElse(null);
                        if (setBy == null) {
                            break;
                        }
                    }
                    if (setBy != null) {
                        out.add(new Cookie(e.getKey(), spec.name(), setBy.at(), setBy.at().plus(lives), setBy.origin()));
                    }
                }
            }
            return out;
        }

        /** The pages left open: the latest different addresses of the last two days, a few. */
        List<String> tabs(List<Visit> history) {
            RandomGenerator r = draws.stream("browser.tabs");
            int n = r.nextInt(MOST_TABS + 1);
            Map<String, Instant> latest = new LinkedHashMap<>();
            for (int i = history.size() - 1; i >= 0 && latest.size() < n; i--) {
                Visit v = history.get(i);
                if (!v.at().isBefore(now.minus(TABS_WITHIN))) {
                    latest.putIfAbsent(v.url(), v.at());
                }
            }
            return new ArrayList<>(latest.keySet());
        }
    }
}
