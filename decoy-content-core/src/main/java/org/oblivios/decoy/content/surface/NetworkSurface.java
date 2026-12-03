// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.data.NetworkData;
import org.oblivios.decoy.content.data.NetworkData.Accessory;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The saved Wi-Fi networks and the paired accessories as a view of the story. The home network is the one the world
 * holds ({@code World.choices().homeSsid}, saved in the first two days of the phone, its router form read at the
 * operator's page and at WiGLE); a venue's network is saved at the persona's first visit when the venue has a form
 * and the persona leaves one ({@code venueSavedPercent}). The network the phone is on at {@code now} is the home one,
 * unless a trip spans {@code now}. A trip with a night in the home country saves its hotel's network for a share of
 * the personas. No network of work or of a station is made: no source gave a form (ADR-336). An accessory needs a product of the data, so a country without them has no pairing.
 */
public final class NetworkSurface {
    private static final Duration FIRST_DAYS = Duration.ofDays(2);
    private static final Duration LAST_SEEN_WITHIN = Duration.ofHours(3);
    /** A hotel is reached at the earliest this long after leaving home, and its network is saved within this long. */
    private static final Duration HOTEL_ARRIVES_AFTER = Duration.ofHours(4);
    private static final Duration HOTEL_SAVED_BY = Duration.ofHours(16);
    private static final Duration LEAVES_BEFORE_HOME = Duration.ofHours(4);
    private static final List<PlaceKind> VENUES = List.of(PlaceKind.CAFE, PlaceKind.SHOP, PlaceKind.SUPERMARKET);

    private NetworkSurface() {}

    public static NetworkPlan generate(World world, Chronicle chronicle, NetworkData data, Draws draws) {
        List<WifiNetwork> wifi = new ArrayList<>();
        home(world, chronicle, draws).ifPresent(wifi::add);
        wifi.addAll(venues(world, chronicle, data, draws));
        wifi.addAll(hotels(chronicle, data, draws));
        wifi.sort(Comparator.comparing(WifiNetwork::savedAt).thenComparing(WifiNetwork::ssid));
        return new NetworkPlan(wifi, accessories(world, chronicle, data, draws));
    }

    private static Instant between(Instant from, Instant to, RandomGenerator r) {
        long span = Math.max(1, Duration.between(from, to).getSeconds());
        return from.plusSeconds((long) (r.nextDouble() * span));
    }

    /** {@code t}, or the morning after where it falls in a sleep: no network is saved or accessory paired at night. */
    private static Instant awake(Instant t, Chronicle chronicle, RandomGenerator r) {
        Instant at = chronicle.availability().awake(t, r);
        return at.isAfter(chronicle.now()) ? t : at;
    }

    /** The moment of the last connection to the home network: at {@code now}, or when the persona left on a trip over it. */
    private static Instant lastAtHome(Chronicle chronicle, RandomGenerator r) {
        Instant end = chronicle.now();
        for (Trip t : chronicle.trips()) {
            if (!t.from().isAfter(end) && t.to().isAfter(end)) {
                end = t.from();
            }
        }
        return end.minusSeconds((long) (r.nextDouble() * LAST_SEEN_WITHIN.getSeconds()));
    }

    private static Optional<WifiNetwork> home(World world, Chronicle chronicle, Draws draws) {
        String ssid = world.choices().homeSsid();
        Optional<WorldPlace> home = world.places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst();
        if (ssid.isBlank() || home.isEmpty()) {
            return Optional.empty();
        }
        RandomGenerator r = draws.stream("network.home");
        Instant saved = awake(between(chronicle.phoneStart(), chronicle.phoneStart().plus(FIRST_DAYS), r), chronicle, r);
        // The home network is saved at home: a trip that holds that moment moves it to the first days back (T-AWAY).
        // shortcut: a trip that runs to now leaves the moment where it is, upgrade when a persona's phone can start on a trip
        for (Trip t : chronicle.trips().stream().sorted(Comparator.comparing(Trip::from)).toList()) {
            if (!saved.isBefore(t.from()) && !saved.isAfter(t.to()) && t.to().isBefore(chronicle.now())) {
                Instant end = t.to().plus(FIRST_DAYS);
                saved = awake(between(t.to(), end.isAfter(chronicle.now()) ? chronicle.now() : end, r), chronicle, r);
            }
        }
        Instant last = lastAtHome(chronicle, r);
        // shortcut: a router's default security is WPA2 (the Odido sticker reads WPA2); a renamed one may differ, upgrade when read
        return Optional.of(new WifiNetwork(ssid, home.get().id(), WifiNetwork.Security.WPA2, false, saved,
                last.isBefore(saved) ? saved : last, Origin.world(home.get().id())));
    }

    private static List<WifiNetwork> venues(World world, Chronicle chronicle, NetworkData data, Draws draws) {
        List<WifiNetwork> out = new ArrayList<>();
        for (WorldPlace place : world.places()) {
            if (!VENUES.contains(place.kind()) || place.name().isBlank()) {
                continue;
            }
            List<Event> visits = chronicle.events().stream().filter(e -> place.id().equals(e.placeId()))
                    .filter(e -> e.start().isBefore(chronicle.now())).sorted(Comparator.comparing(Event::start)).toList();
            RandomGenerator r = draws.stream("network.venue." + place.id());
            if (visits.isEmpty() || r.nextInt(100) >= data.venueSavedPercent()
                    || r.nextInt(100) >= data.venueFormShare(place.kind())) {
                continue;
            }
            Optional<String> form = data.venueForm(place.kind(), r);
            if (form.isEmpty()) {
                continue;
            }
            Event first = visits.get(0);
            Instant last = visits.get(visits.size() - 1).start();
            // shortcut: a venue's network is open, as a guest network is [assumption]; upgrade when a source gives the security
            out.add(new WifiNetwork(NetworkData.fill(form.get(), Map.of("name", place.name()), r), place.id(),
                    WifiNetwork.Security.OPEN, false, first.start(), last, Origin.event(first.id())));
        }
        return out;
    }

    /**
     * The network of the hotel of a trip with a night in the home country: saved on the day of arrival, between the
     * afternoon and the night, and last used before the persona left for home, or just before {@code now} on a trip that
     * is not over. Its place is the trip's, not the world's (the world holds no hotel).
     */
    private static List<WifiNetwork> hotels(Chronicle chronicle, NetworkData data, Draws draws) {
        List<WifiNetwork> out = new ArrayList<>();
        for (Trip trip : chronicle.trips()) {
            for (WorldPlace hotel : trip.places()) {
                if (hotel.kind() != PlaceKind.HOTEL || !trip.from().isBefore(chronicle.now())) {
                    continue;
                }
                RandomGenerator r = draws.stream("network.hotel." + hotel.id());
                if (r.nextInt(100) >= data.venueSavedPercent(PlaceKind.HOTEL) || r.nextInt(100) >= data.venueFormShare(PlaceKind.HOTEL)) {
                    continue;
                }
                Optional<String> form = data.venueForm(PlaceKind.HOTEL, r);
                boolean over = !trip.to().isAfter(chronicle.now());
                Instant earliest = trip.from().plus(HOTEL_ARRIVES_AFTER);
                Instant latest = Collections.min(List.of(trip.from().plus(HOTEL_SAVED_BY), over ? trip.to().minus(LEAVES_BEFORE_HOME)
                        : chronicle.now()));
                if (form.isEmpty() || !latest.isAfter(earliest)) {
                    continue;
                }
                Instant saved = awake(between(earliest, latest, r), chronicle, r);
                if (saved.isAfter(latest)) {
                    // the sleep runs past the last moment: the persona saved it before it slept, or never
                    saved = chronicle.availability().awakeBefore(latest, r);
                    if (saved.isBefore(trip.from())) {
                        continue;
                    }
                }
                Instant end = over ? trip.to().minus(LEAVES_BEFORE_HOME) : chronicle.now();
                Instant last = over ? between(saved, end, r) : end.minusSeconds((long) (r.nextDouble() * LAST_SEEN_WITHIN.getSeconds()));
                // shortcut: a hotel's network is open behind a portal, as a guest network is [assumption]; upgrade when a source gives the security
                out.add(new WifiNetwork(NetworkData.fill(form.get(), Map.of("name", hotel.name()), r), hotel.id(),
                        WifiNetwork.Security.OPEN, false, saved, last.isBefore(saved) ? saved : last, Origin.event(trip.id())));
            }
        }
        return out;
    }

    private static List<BluetoothPair> accessories(World world, Chronicle chronicle, NetworkData data, Draws draws) {
        List<BluetoothPair> out = new ArrayList<>();
        Origin self = Origin.world(world.self().id());
        for (String kind : data.accessoryKinds()) {
            RandomGenerator r = draws.stream("network.accessory." + kind);
            List<Accessory> products = data.accessories(kind);
            if (products.isEmpty() || r.nextInt(100) >= data.accessoryPercent(kind)) {
                continue;
            }
            Accessory product = products.get(r.nextInt(products.size()));
            // nobody pairs a product before it was sold: from the later of the phone's start and its first day of sale
            Instant sold = product.released().atStartOfDay(chronicle.zone()).toInstant();
            Instant from = sold.isAfter(chronicle.phoneStart()) ? sold : chronicle.phoneStart();
            if (!from.isBefore(chronicle.now())) {
                continue;
            }
            // the first three octets are the maker's prefix, so the local bit of the first octet stays clear
            String address = String.format(java.util.Locale.ROOT, "%s:%s:%s:%02X:%02X:%02X", product.prefix().substring(0, 2), product.prefix().substring(2, 4),
                    product.prefix().substring(4, 6), r.nextInt(256), r.nextInt(256), r.nextInt(256));
            out.add(new BluetoothPair(product.name(), address, product.deviceClass(),
                    awake(between(from, chronicle.now(), r), chronicle, r), self));
        }
        out.sort(Comparator.comparing(BluetoothPair::pairedAt).thenComparing(BluetoothPair::name));
        return out;
    }
}
