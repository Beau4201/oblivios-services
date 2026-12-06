// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.data.CallShape;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.Shuffle;
import org.oblivios.decoy.content.surface.Trip;
import org.oblivios.decoy.content.world.Labels;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The small events of a life, around everything the earlier layers hold: shop visits and what is paid there, online
 * orders with their payment and delivery, log-ins, and short calls and messages by the closeness of people. How often
 * is a range of the spreads scaled by the persona's own activity; what a day raises or lowers, how long a visit lasts,
 * when shops are open and when parcels come is {@code [assumption]}. An event done on the phone, and a delivery, takes
 * no time: it ends when it starts.
 */
final class SmallEvents {
    private static final int FIRST_NIGHT_HOUR = 1;
    private static final int LAST_NIGHT_HOUR = 6;
    private static final int SHOP_OPENS = 8;
    private static final int SHOP_CLOSES = 21;
    private static final int SHORTEST_VISIT = 10;
    private static final int LONGEST_VISIT = 45;
    private static final Duration THERE_AND_BACK = Duration.ofMinutes(10);
    private static final int VISIT_TRIES = 20;
    private static final int OFFICE_OPENS = 9;
    private static final int OFFICE_CLOSES = 17;
    private static final double AT_THE_SUPERMARKET = 0.7;
    private static final int LONGEST_DELIVERY_DAYS = 4;
    private static final int FIRST_DELIVERY_HOUR = 9;
    private static final int LAST_DELIVERY_HOUR = 20;
    private static final int LONGEST_CHECKOUT_SECONDS = 150;
    /** Two calls or messages closer than this belong together. */
    private static final Duration SAME_BURST = Duration.ofMinutes(10);
    private static final double SAME_THREAD = 0.8;
    /**
     * Added to every rank of closeness. A plain power law gives the closest person too much beside the next two to hold
     * both shares of {@code N-SHARE} ({@code [assumption]}, set with the range of the exponent).
     */
    private static final int FLATTER_HEAD = 1;
    /** Days tried to reach a person the rank draw left out, until one has free time. */
    private static final int REACH_TRIES = 50;
    /** The ten closest people, as {@code C-CLOSENESS} reads them. */
    private static final int CLOSEST = 10;
    /** The call log may leave out one call in this many (a call that no free moment fits), as {@code CallsTest} allows. */
    private static final int CALL_LOG_LEAVES_OUT = 50;
    /** The last days of the span that stay inside the 90 days that the rule looks back from now, at any hour. */
    private static final int RECENT_DAYS = 89;
    /** The sigma of the lognormal that gives how busy a week is with calls and messages; {@code [assumption]}, set against {@code N-BURST}. */
    private static final double WEEK_SPREAD = 0.5;
    /** The sigma of the lognormal that gives how busy a month is, so that the months do not all hold one count; {@code [assumption]}. */
    private static final double MONTH_SPREAD = 0.4;

    private final Chronicle before;
    private final World world;
    private final CountryPack pack;
    private final Spreads spreads;
    private final Draws draws;
    private final ZoneId home;
    private final List<LocalDate> days;
    private final Map<LocalDate, Set<EventKind>> marks = new HashMap<>();
    private final List<Event> out = new ArrayList<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private final LocalDate recentFrom;
    private final Set<String> calledRecently = new HashSet<>();
    private final Map<LocalDate, Double> weeks = new HashMap<>();

    private SmallEvents(Chronicle before, World world, CountryPack pack, Spreads spreads, Draws draws) {
        this.before = before;
        this.world = world;
        this.pack = pack;
        this.spreads = spreads;
        this.draws = draws;
        home = before.zone();
        days = LocalDate.ofInstant(before.phoneStart(), home)
                .datesUntil(LocalDate.ofInstant(before.now(), home).plusDays(1)).toList();
        recentFrom = days.get(Math.max(0, days.size() - RECENT_DAYS));
        for (Event e : before.events()) {
            if (e.kind().marksDays()) {
                marks.computeIfAbsent(LocalDate.ofInstant(e.start(), e.zone()), d -> EnumSet.noneOf(EventKind.class))
                        .add(e.kind());
            }
        }
    }

    /** The small events around {@code before}, which holds the earlier layers; they carry no traces yet. */
    static List<Event> add(Chronicle before, World world, CountryPack pack, Spreads spreads, Draws draws) {
        SmallEvents made = new SmallEvents(before, world, pack, spreads, draws);
        made.shopVisits();
        // from here on a shop visit is time that is taken
        Availability free = new Availability(Stream.concat(before.events().stream(), made.out.stream()).toList());
        made.orders(free);
        made.logins(free);
        made.contacts(EventKind.CALL, "small.calls.perWeek", world.habits().activity().calls(),
                world.habits().callBackShare(), free);
        made.callTheClosest(free);
        made.leadTheClosest(free);
        made.contacts(EventKind.MESSAGE, "small.messages.perWeek", world.habits().activity().texts(), SAME_THREAD, free);
        made.venueCalls(free);
        made.spamCalls(free);
        made.nightCalls(free);
        return made.out;
    }

    /**
     * Calls that ring while the persona sleeps, from the closest people: the share of the read calls in the hours from
     * 01:00 to 06:00, of the persona's own calls a week. They come last, so that no earlier draw or id moves.
     * shortcut: the hour is uniform over those five; weigh by the hour shares when a reader names the night's shape.
     */
    private void nightCalls(Availability free) {
        List<WorldPerson> reachable = reachable();
        List<WorldPerson> closest = reachable.subList(0, Math.min(CLOSEST, reachable.size()));
        if (closest.isEmpty()) {
            return;
        }
        double night = CallShape.load().hourShares().subList(FIRST_NIGHT_HOUR, LAST_NIGHT_HOUR).stream()
                .mapToDouble(Double::doubleValue).sum();
        double perDay = rate("small.calls.perWeek", world.habits().activity().calls()) / 7 * night;
        for (LocalDate day : days) {
            RandomGenerator r = draws.stream("small.nightCall." + day);
            if (r.nextDouble() >= perDay) {
                continue;
            }
            Instant at = day.atTime(r.nextInt(FIRST_NIGHT_HOUR, LAST_NIGHT_HOUR), 0).atZone(zone(day)).toInstant()
                    .plusMillis(r.nextInt(3_600_000));
            if (free.asleepWithin(at, Availability.SLEEP_EDGE)) {
                WorldPerson person = closest.get(r.nextInt(closest.size()));
                add(EventKind.CALL, day, at, at, zone(day), "", List.of(person.id()), Map.of("night", "true"),
                        Origin.world(person.id()));
            }
        }
    }

    /**
     * Calls with the practices and shops of the life, on a working day in office hours. What the persona and the place
     * have to say is not drawn: the call is all the story holds.
     */
    private void venueCalls(Availability free) {
        List<WorldPlace> venues = world.places().stream()
                .filter(p -> p.kind() == PlaceKind.DOCTOR || p.kind() == PlaceKind.DENTIST || p.kind() == PlaceKind.SHOP)
                .toList();
        if (venues.isEmpty()) {
            return;
        }
        // five working days of seven carry the whole year's calls
        double perDay = rate("calls.venues.perYear", 1) / 365 * 7 / 5;
        for (LocalDate day : days) {
            if (weekend(day) || marked(day, EventKind.PUBLIC_HOLIDAY) || trip(day) != null) {
                continue;
            }
            RandomGenerator r = draws.stream("small.venueCall." + day);
            if (r.nextDouble() >= perDay) {
                continue;
            }
            for (int tries = 0; tries < VISIT_TRIES; tries++) {
                Instant at = day.atTime(r.nextInt(OFFICE_OPENS, OFFICE_CLOSES), 0).atZone(home).toInstant()
                        .plusMillis(r.nextInt(3_600_000));
                if (free.free(at)) {
                    WorldPlace venue = venues.get(r.nextInt(venues.size()));
                    event(EventKind.CALL, day, at, at, home, venue.id(), List.of(), venue.name(), Origin.world(venue.id()));
                    break;
                }
            }
        }
    }

    /** Calls nobody asked for, at any time the persona is free. */
    private void spamCalls(Availability free) {
        double perDay = rate("calls.spam.perMonth", 1) * 12 / 365;
        for (LocalDate day : days) {
            RandomGenerator r = draws.stream("small.spamCall." + day);
            if (r.nextDouble() >= perDay) {
                continue;
            }
            for (Instant at : Bursts.times(1, day, zone(day), world.habits().rhythm(), free, r)) {
                event(EventKind.CALL, day, at, at, zone(day), "", List.of(), "", Origin.world(world.self().id()));
            }
        }
    }

    private void shopVisits() {
        List<WorldPlace> shops = world.places().stream().filter(p -> p.kind() == PlaceKind.SHOP).toList();
        List<WorldPlace> supermarkets = world.places().stream().filter(p -> p.kind() == PlaceKind.SUPERMARKET).toList();
        if (shops.isEmpty() && supermarkets.isEmpty()) {
            return;
        }
        double perDay = rate("small.shopVisits.perWeek", 1) / 7;
        Availability free = before.availability();
        for (LocalDate day : days) {
            if (trip(day) != null) {
                continue;
            }
            List<Event> taken = new ArrayList<>();
            for (int n = count(EventKind.SHOP_VISIT, day, perDay * shopping(day)); n > 0; n--) {
                RandomGenerator r = stream(EventKind.SHOP_VISIT, day, "visit." + n);
                for (int tries = 0; tries < VISIT_TRIES; tries++) {
                    List<Instant> at = Bursts.times(1, day, home, world.habits().rhythm(), free, r);
                    if (at.isEmpty()) {
                        break;
                    }
                    Instant start = at.get(0);
                    Instant end = start.plus(Duration.ofMinutes(r.nextInt(SHORTEST_VISIT, LONGEST_VISIT + 1)));
                    int hour = start.atZone(home).getHour();
                    boolean open = hour >= SHOP_OPENS && end.atZone(home).getHour() < SHOP_CLOSES;
                    boolean apart = taken.stream().noneMatch(v -> v.start().isBefore(end.plus(THERE_AND_BACK))
                            && v.end().isAfter(start.minus(THERE_AND_BACK)));
                    if (!open || !apart || end.isAfter(before.now())
                            || !free.free(start.minus(THERE_AND_BACK), end.plus(THERE_AND_BACK))) {
                        continue;
                    }
                    List<WorldPlace> from = shops.isEmpty()
                            || !supermarkets.isEmpty() && r.nextDouble() < AT_THE_SUPERMARKET ? supermarkets : shops;
                    WorldPlace shop = from.get(r.nextInt(from.size()));
                    Event visit = event(EventKind.SHOP_VISIT, day, start, end, home, shop.id(), List.of(), shop.name(),
                            Origin.world(shop.id()));
                    if (visit != null) {
                        taken.add(visit);
                        Instant paid = end.minusSeconds(r.nextInt(30, 121));
                        event(EventKind.PAYMENT, day, paid, paid, home, shop.id(), List.of(), shop.name(),
                                Origin.event(visit.id()));
                    }
                    break;
                }
            }
        }
    }

    /**
     * The shops the persona orders from: some of the pack's, drawn once, as the operator is the persona's own. Orders drawn from
     * every shop for 2.6 years gave every decoy the same five accounts in its vault (audit, 2026-12-06).
     * shortcut: the count is uniform from two to all `[assumption]`, no source gives how many shops a person has an account with;
     * replace it when one does.
     */
    private List<Sender> orderShops(List<Sender> all) {
        List<Sender> mine = new ArrayList<>(all);
        Shuffle.inPlace(mine, draws.stream("small.orderShops"));
        int count = Math.min(2, mine.size());
        if (mine.size() > count) {
            count += draws.stream("small.orderShops.count").nextInt(mine.size() - count + 1);
        }
        return mine.subList(0, count);
    }

    private void orders(Availability free) {
        List<Sender> shops = orderShops(pack.senders(SenderKind.SHOP));
        List<Sender> carriers = pack.senders(SenderKind.PARCEL);
        if (shops.isEmpty() || carriers.isEmpty()) {
            return;
        }
        double perDay = rate("small.orders.perMonth", world.habits().activity().browsing()) * 12 / 365;
        for (LocalDate day : days) {
            double factor = day.getMonth() == Month.DECEMBER ? 1.4 : 1;
            RandomGenerator r = stream(EventKind.ORDER, day, "items");
            for (Instant at : Bursts.times(count(EventKind.ORDER, day, perDay * factor), day, zone(day),
                    world.habits().rhythm(), free, r)) {
                String shop = shops.get(r.nextInt(shops.size())).name();
                Event order = event(EventKind.ORDER, day, at, at, zone(day), "", List.of(), shop, Origin.world(world.self().id()));
                if (order == null) {
                    continue;
                }
                Origin of = Origin.event(order.id());
                Instant paid = at.plusSeconds(r.nextInt(20, LONGEST_CHECKOUT_SECONDS));
                event(EventKind.PAYMENT, day, paid, paid, zone(day), "", List.of(), shop, of);
                LocalDate comes = day.plusDays(1 + r.nextInt(LONGEST_DELIVERY_DAYS));
                while (trip(comes) != null) {
                    comes = comes.plusDays(1); // nobody is there to take it in during a trip
                }
                Instant door = comes.atTime(r.nextInt(FIRST_DELIVERY_HOUR, LAST_DELIVERY_HOUR), 0).atZone(home).toInstant()
                        .plusMillis(r.nextInt(3_600_000));
                event(EventKind.DELIVERY, comes, door, door, home, WorldBuilder.HOME, List.of(),
                        carriers.get(r.nextInt(carriers.size())).name(), of);
            }
        }
    }

    private void logins(Availability free) {
        List<String> services = new ArrayList<>(List.of(world.choices().bank(), world.choices().operator()));
        pack.senders(SenderKind.GLOBAL).forEach(s -> services.add(s.name()));
        double perDay = rate("small.logins.perMonth", world.habits().activity().browsing()) * 12 / 365;
        for (LocalDate day : days) {
            RandomGenerator r = stream(EventKind.LOGIN, day, "items");
            for (Instant at : Bursts.times(count(EventKind.LOGIN, day, perDay), day, zone(day), world.habits().rhythm(),
                    free, r)) {
                event(EventKind.LOGIN, day, at, at, zone(day), "", List.of(), services.get(r.nextInt(services.size())),
                        Origin.world(world.self().id()));
            }
        }
    }

    /**
     * The people with a number, the closest first, without the persona's share of unused contacts: a real phone holds
     * contacts nobody calls. The same stream for calls and messages leaves out the same people.
     */
    private List<WorldPerson> reachable() {
        List<WorldPerson> reachable = new ArrayList<>(world.people().stream().filter(p -> p.phone() != null)
                .sorted(Comparator.comparingInt(WorldPerson::closeness)).toList());
        List<WorldPerson> farther = new ArrayList<>(reachable.subList(reachable.size() / 2, reachable.size()));
        Shuffle.inPlace(farther, draws.stream("small.unused"));
        int unused = unusedCount(world, spreads);
        reachable.removeAll(farther.subList(0, Math.min(unused, farther.size())));
        return reachable;
    }

    /**
     * How many of the people with a number the persona leaves out. {@code G-TIDY} counts every saved contact with a number:
     * the people, the practices that the language has a word for (nothing here decides whether those are called) and one person
     * saved twice. The count keeps the share of unused contacts inside the range of the spreads even when all of those extra
     * contacts stay unused, and the persona's own share is kept to that where it lies at the edge of the range.
     */
    static int unusedCount(World world, Spreads spreads) {
        LanguagePack lang = LanguagePack.of(world.choices().language());
        long practices = world.places().stream().filter(p -> (p.kind() == PlaceKind.DOCTOR || p.kind() == PlaceKind.DENTIST)
                && Labels.roleLabel(p.kind(), lang).isPresent()).count();
        int people = (int) world.people().stream().filter(p -> p.phone() != null).count();
        return unusedCount(people, (int) practices + (world.habits().duplicateContact() ? 1 : 0),
                world.habits().tidiness().unusedContacts(), spreads.value("tidiness.unusedContacts.low"),
                spreads.value("tidiness.unusedContacts.high"));
    }

    /** {@code people} with a number and {@code extra} saved contacts beside them: the unused people, as the persona's share of them. */
    static int unusedCount(int people, int extra, double share, double low, double high) {
        int saved = people + extra;
        int atLeast = (int) Math.ceil(saved * low);
        int atMost = (int) Math.floor(saved * high) - extra;
        // shortcut: a phone too small for both limits (under about 12 contacts) keeps the lower one, upgrade when the rule judges fewer than 20 contacts
        return Math.max(atLeast, Math.min((int) Math.round(people * share), atMost));
    }

    /** Remembers a call of the last days: the closest people must have one ({@link #callTheClosest}). */
    private void note(EventKind kind, LocalDate day, String person) {
        if (kind == EventKind.CALL && !day.isBefore(recentFrom)) {
            calledRecently.add(person);
        }
    }

    /**
     * A person of the ten closest that no call of the last days reached gets one, on a day of those days: {@code
     * C-CLOSENESS} reads a real phone as one where the people who matter most are in touch lately, and the one
     * reach of every person (above) falls in the last days only by the share that they are of the span (ruling 177).
     * A call is the sure trace: a message shows on the phone only as far as a conversation of the pool is placed.
     */
    private void callTheClosest(Availability free) {
        List<WorldPerson> reachable = reachable();
        List<LocalDate> recent = days.subList(days.indexOf(recentFrom), days.size());
        for (WorldPerson person : reachable.subList(0, Math.min(CLOSEST, reachable.size()))) {
            if (calledRecently.contains(person.id())) {
                continue;
            }
            RandomGenerator r = draws.stream("small.closest." + person.id());
            for (int tries = 0; tries < REACH_TRIES; tries++) {
                LocalDate day = recent.get(r.nextInt(recent.size()));
                List<Instant> at = Bursts.times(1, day, zone(day), world.habits().rhythm(), free, r);
                if (!at.isEmpty() && event(EventKind.CALL, day, at.get(0), at.get(0), zone(day), "", List.of(person.id()), "",
                        Origin.world(person.id())) != null) {
                    note(EventKind.CALL, day, person.id());
                    break;
                }
            }
        }
    }

    /**
     * Calls to acquaintances may not outnumber those to the ten closest people ({@code C-CLOSENESS}); with a flat rank draw and
     * a long list of acquaintances the tail outweighs the head. Calls are added to the ten closest, by the same rank draw, until
     * they lead by the one in {@value #CALL_LOG_LEAVES_OUT} calls that the call log may still leave out.
     */
    private void leadTheClosest(Availability free) {
        List<WorldPerson> reachable = reachable();
        List<WorldPerson> closest = reachable.subList(0, Math.min(CLOSEST, reachable.size()));
        if (closest.isEmpty()) {
            return;
        }
        Map<String, Integer> calls = new HashMap<>();
        Stream.concat(before.events().stream(), out.stream()).filter(e -> e.kind() == EventKind.CALL && e.people().size() == 1)
                .forEach(e -> calls.merge(e.people().get(0), 1, Integer::sum));
        int toClosest = closest.stream().mapToInt(p -> calls.getOrDefault(p.id(), 0)).sum();
        int toAcquaintances = world.people().stream().filter(p -> p.relation() == Relation.ACQUAINTANCE)
                .mapToInt(p -> calls.getOrDefault(p.id(), 0)).sum();
        int missing = toAcquaintances + toAcquaintances / CALL_LOG_LEAVES_OUT + 1 - toClosest;
        double[] upTo = new double[closest.size()];
        double sum = 0;
        for (int i = 0; i < upTo.length; i++) {
            sum += Math.pow(i + 1 + FLATTER_HEAD, -world.habits().rankExponent());
            upTo[i] = sum;
        }
        RandomGenerator r = draws.stream("small.lead");
        for (int tries = REACH_TRIES * Math.max(0, missing); missing > 0 && tries > 0; tries--) {
            double roll = r.nextDouble() * sum;
            int i = 0;
            while (i < upTo.length - 1 && roll >= upTo[i]) {
                i++;
            }
            WorldPerson person = closest.get(i);
            LocalDate day = days.get(r.nextInt(days.size()));
            List<Instant> at = Bursts.times(1, day, zone(day), world.habits().rhythm(), free, r);
            if (!at.isEmpty() && event(EventKind.CALL, day, at.get(0), at.get(0), zone(day), "", List.of(person.id()), "",
                    Origin.world(person.id())) != null) {
                note(EventKind.CALL, day, person.id());
                missing--;
            }
        }
    }

    /**
     * Calls or messages. A share of the people, from the farther half, is never reached: a real phone holds contacts
     * nobody calls. Within a burst the same person comes back with the chance {@code again}.
     */
    private void contacts(EventKind kind, String key, double activity, double again, Availability free) {
        List<WorldPerson> reachable = reachable();
        if (reachable.isEmpty()) {
            return;
        }
        double[] upTo = new double[reachable.size()];
        double sum = 0;
        for (int i = 0; i < upTo.length; i++) {
            sum += Math.pow(i + 1 + FLATTER_HEAD, -world.habits().rankExponent());
            upTo[i] = sum;
        }
        double perDay = rate(key, activity) / 7;
        Set<String> reached = new HashSet<>();
        for (LocalDate day : days) {
            RandomGenerator r = stream(kind, day, "items");
            Instant last = null;
            WorldPerson with = null;
            for (Instant at : Bursts.times(count(kind, day, perDay * phone(day)), day, zone(day), world.habits().rhythm(),
                    free, r)) {
                if (last == null || Duration.between(last, at).compareTo(SAME_BURST) > 0 || r.nextDouble() >= again) {
                    double roll = r.nextDouble() * sum;
                    int i = 0;
                    while (i < upTo.length - 1 && roll >= upTo[i]) {
                        i++;
                    }
                    with = reachable.get(i);
                }
                last = at;
                if (event(kind, day, at, at, zone(day), "", List.of(with.id()), "", Origin.world(with.id())) != null) {
                    reached.add(with.id());
                    note(kind, day, with.id());
                }
            }
        }
        // The tail of the rank draw alone leaves far more people unreached than the persona's own share of unused
        // contacts (0.36 to 0.67 against 0.05 to 0.34 in a list of 200 or more, measured over the real pool of format 2): a person
        // the persona did not leave out is reached once, on a day of the phone's own.
        for (WorldPerson person : reachable) {
            if (reached.contains(person.id())) {
                continue;
            }
            RandomGenerator r = draws.stream("small.reached." + kind + "." + person.id());
            for (int tries = 0; tries < REACH_TRIES; tries++) {
                LocalDate day = days.get(r.nextInt(days.size()));
                List<Instant> at = Bursts.times(1, day, zone(day), world.habits().rhythm(), free, r);
                if (!at.isEmpty() && event(kind, day, at.get(0), at.get(0), zone(day), "", List.of(person.id()), "",
                        Origin.world(person.id())) != null) {
                    note(kind, day, person.id());
                    break;
                }
            }
        }
    }

    /**
     * How busy a week is with calls and messages, one factor for the persona's week (a lognormal of mean 1): a real phone
     * has busy weeks and quiet ones, and a plain count per day makes a phone of about one a day no burstier than independent
     * instants ({@code N-BURST}).
     */
    private double week(LocalDate day) {
        return weeks.computeIfAbsent(day.with(DayOfWeek.MONDAY), monday -> Math.exp(
                WEEK_SPREAD * draws.stream("small.week." + monday).nextGaussian() - WEEK_SPREAD * WEEK_SPREAD / 2));
    }

    /** How busy a month is with calls and messages, on top of the weeks: a lognormal of mean 1. */
    private double month(LocalDate day) {
        return Math.exp(MONTH_SPREAD * draws.stream("small.month." + YearMonth.from(day)).nextGaussian()
                - MONTH_SPREAD * MONTH_SPREAD / 2);
    }

    /** What a day does to calls and messages. */
    private double phone(LocalDate day) {
        double f = (trip(day) != null ? 0.5 : 1) * week(day) * month(day);
        f *= weekend(day) || marked(day, EventKind.PUBLIC_HOLIDAY) ? 1.2 : 0.95;
        f *= marked(day, EventKind.BIRTHDAY) ? 1.2 : 1;
        f *= marked(day, EventKind.SICK) ? 0.8 : 1;
        return f * (day.getMonth() == Month.JULY || day.getMonth() == Month.AUGUST ? 0.9 : 1);
    }

    /** What a day does to shop visits; a week without anything else adds up to seven days. */
    private double shopping(LocalDate day) {
        double f = day.getDayOfWeek() == DayOfWeek.SATURDAY ? 1.6 : day.getDayOfWeek() == DayOfWeek.SUNDAY ? 0.5 : 0.98;
        f *= marked(day, EventKind.PUBLIC_HOLIDAY) ? 0.5 : 1;
        return f * (marked(day, EventKind.SICK) ? 0.3 : 1);
    }

    private static boolean weekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    private boolean marked(LocalDate day, EventKind kind) {
        return marks.getOrDefault(day, Set.of()).contains(kind);
    }

    private Trip trip(LocalDate day) {
        return before.trips().stream().filter(t -> !day.isBefore(LocalDate.ofInstant(t.from(), home))
                && !day.isAfter(LocalDate.ofInstant(t.to(), home))).findFirst().orElse(null);
    }

    private ZoneId zone(LocalDate day) {
        Trip t = trip(day);
        return t == null ? home : t.zone();
    }

    /** The persona's own amount, drawn once from the range of the spreads. */
    private double rate(String key, double activity) {
        return spreads.draw(key, draws.stream("small.rate." + key)) * activity;
    }

    /** A count of one day around its mean (Poisson). */
    private int count(EventKind kind, LocalDate day, double mean) {
        RandomGenerator r = stream(kind, day, "count");
        double limit = Math.exp(-mean);
        double product = r.nextDouble();
        int n = 0;
        while (product > limit) {
            product *= r.nextDouble();
            n++;
        }
        return n;
    }

    private RandomGenerator stream(EventKind kind, LocalDate day, String what) {
        return draws.stream("small." + kind.name().toLowerCase(Locale.ROOT) + "." + day + "." + what);
    }

    /** The new event, or {@code null} for one outside the time of the phone; an empty company is left out. */
    private Event event(EventKind kind, LocalDate day, Instant start, Instant end, ZoneId zone, String placeId,
            List<String> people, String company, Origin origin) {
        return add(kind, day, start, end, zone, placeId, people,
                company.isEmpty() ? Map.of() : Map.of("company", company), origin);
    }

    private Event add(EventKind kind, LocalDate day, Instant start, Instant end, ZoneId zone, String placeId,
            List<String> people, Map<String, String> details, Origin origin) {
        if (!start.isBefore(before.now()) || start.isBefore(before.phoneStart())) {
            return null;
        }
        String name = "event.small." + kind.name().toLowerCase(Locale.ROOT) + "." + day;
        Event e = new Event(name + "." + counts.merge(name, 1, Integer::sum), kind, start, end, zone, placeId, people,
                Event.Layer.SMALL, Set.of(), details, origin);
        out.add(e);
        return e;
    }
}
