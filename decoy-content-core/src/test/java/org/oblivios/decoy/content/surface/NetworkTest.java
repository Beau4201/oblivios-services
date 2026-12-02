package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.NetworkData;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.TripAnswer;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPlace;

/** Task 20: the network as a view of the world and the chronicle, from the forms read at their sources. */
class NetworkTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final NetworkData DATA = NetworkData.load("NL");
    private static final String VENDOR_DATA = "# source: test\n# licence: test\n# version: test\n# source: test data\n"
            + "accessory.HEADPHONES=Test Headphones:3CE0F9:1048:2000-01-01\naccessory.percent.HEADPHONES=100\n";

    record Setup(Persona persona, World world, Chronicle chronicle, NetworkPlan plan) {}

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private static Setup setup(long n, NetworkData data) {
        return setup(n, data, PersonaProfile.open(Profiles.inputs()));
    }

    /** A persona whose past year holds a trip of four days in its own country, so that it sleeps in a hotel. */
    private static Setup setupWithHotelTrip(long n, NetworkData data) {
        return setup(n, data, Profiles.fullBuilder(Profiles.inputs())
                .trips(List.of(new TripAnswer(YearMonth.of(2026, 7), 4, "NL", PersonaProfile.TravelMode.CAR))).build());
    }

    private static Setup setup(long n, NetworkData data, PersonaProfile profile) {
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.world(), told.chronicle(), NetworkSurface.generate(told.world(), told.chronicle(), data,
                Draws.of(Seed.of(n, 5))));
    }

    private static Setup setup(long n) {
        return setup(n, DATA);
    }

    private static WifiNetwork home(Setup s) {
        return s.plan().wifi().stream().filter(w -> s.world().place(w.placeId()).map(p -> p.kind() == PlaceKind.HOME).orElse(false))
                .findFirst().orElseThrow(() -> new AssertionError("no home network"));
    }

    /** The kind of the place of a network: of the world, or the hotel of a trip. */
    private static PlaceKind kindOf(Setup s, WifiNetwork w) {
        return s.world().place(w.placeId()).map(p -> p.kind()).orElseGet(() -> s.chronicle().trips().stream()
                .flatMap(t -> t.places().stream()).filter(p -> p.id().equals(w.placeId())).map(p -> p.kind()).findFirst()
                .orElseThrow(() -> new AssertionError("a network at no place of the world or of a trip: " + w)));
    }

    private static final String HOTEL_FORMS = "# source: test\n# licence: test\n# version: test\n# source: test data\n"
            + "ssid.venue.HOTEL=Hotelnet {name}\nssid.venue.formShare.HOTEL=100\nssid.venue.saved.percent.HOTEL=100\n";

    @Test
    void aHotelNetworkIsOfTheTripAndSavedAndUsedDuringIt() {
        NetworkData data = NetworkData.parse("NL", HOTEL_FORMS);
        int hotels = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setupWithHotelTrip(n, data);
            for (WifiNetwork w : s.plan().wifi()) {
                if (kindOf(s, w) != PlaceKind.HOTEL) {
                    continue;
                }
                hotels++;
                Trip trip = s.chronicle().trips().stream().filter(t -> t.id().equals(w.origin().id())).findFirst().orElseThrow();
                WorldPlace hotel = trip.places().stream().filter(p -> p.id().equals(w.placeId())).findFirst().orElseThrow();
                assertEquals("Hotelnet " + hotel.name(), w.ssid());
                assertFalse(w.savedAt().isBefore(trip.from()) || w.savedAt().isAfter(trip.to()), "saved outside the trip: " + w);
                assertFalse(w.lastConnected().isBefore(w.savedAt()) || w.lastConnected().isAfter(trip.to())
                        || w.lastConnected().isAfter(s.chronicle().now()), "used outside the stay: " + w);
            }
        }
        assertTrue(hotels > 3, "hotel networks over 40 personas: " + hotels);
    }

    /** T-AWAY, seed 54 of the 1000-seed run: the home network was first saved on a trip that began within the first two days. */
    @Test
    void theHomeNetworkIsFirstSavedAtHomeNeverInsideATrip() {
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            Chronicle c = s.chronicle();
            Trip away = new Trip("event.trip.test", List.of(), PersonaProfile.TravelMode.CAR,
                    c.phoneStart().plus(Duration.ofHours(6)), c.phoneStart().plus(Duration.ofDays(10)), ZONE, Origin.world("test"));
            Chronicle withTrip = new Chronicle(c.events(), c.routine(), List.of(away), c.phoneStart(), c.now(), c.zone());
            WifiNetwork home = home(new Setup(s.persona(), s.world(), withTrip,
                    NetworkSurface.generate(s.world(), withTrip, DATA, Draws.of(Seed.of(n, 5)))));
            assertFalse(!home.savedAt().isBefore(away.from()) && !home.savedAt().isAfter(away.to()),
                    "the home network is saved on a trip: " + home.savedAt() + " in " + away.from() + " to " + away.to());
        }
    }

    @Test
    void aHotelWithoutAFormGetsNoNetwork() {
        for (long n = 0; n < 40; n++) {
            Setup s = setupWithHotelTrip(n, NetworkData.parse("NL", KIND_FORMS));
            assertTrue(s.plan().wifi().stream().noneMatch(w -> kindOf(s, w) == PlaceKind.HOTEL), "a hotel network without a form");
        }
    }

    @Test
    void aTripAbroadAndATripOfOneDayHaveNoHotel() {
        int withHotel = 0;
        for (long n = 0; n < 40; n++) {
            Setup abroad = setup(n, DATA, Profiles.fullBuilder(Profiles.inputs())
                    .trips(List.of(new TripAnswer(YearMonth.of(2026, 7), 7, "FR", PersonaProfile.TravelMode.CAR))).build());
            Setup day = setup(n, DATA, Profiles.fullBuilder(Profiles.inputs())
                    .trips(List.of(new TripAnswer(YearMonth.of(2026, 7), 1, "NL", PersonaProfile.TravelMode.CAR))).build());
            Setup nights = setupWithHotelTrip(n, DATA);
            assertTrue(abroad.chronicle().trips().stream().flatMap(t -> t.places().stream()).noneMatch(p -> p.kind() == PlaceKind.HOTEL),
                    "a hotel on a trip abroad");
            // an earlier year's trip may last up to two days more than the answered one, so only a trip within one day is judged
            for (Trip t : day.chronicle().trips()) {
                boolean oneDay = t.from().atZone(ZONE).toLocalDate().equals(t.to().atZone(ZONE).toLocalDate());
                assertTrue(!oneDay || t.places().stream().noneMatch(p -> p.kind() == PlaceKind.HOTEL), "a hotel on a trip of one day: " + t);
            }
            withHotel += nights.chronicle().trips().stream().flatMap(t -> t.places().stream()).anyMatch(p -> p.kind() == PlaceKind.HOTEL) ? 1 : 0;
        }
        assertTrue(withHotel > 30, "personas with a hotel on a trip of four days at home: " + withHotel + " of 40");
    }

    @Test
    void networksOfVisitedPlacesInFirstVisitOrder() {
        int venues = 0;
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n);
            List<WifiNetwork> wifi = s.plan().wifi();
            for (int i = 1; i < wifi.size(); i++) {
                assertFalse(wifi.get(i).savedAt().isBefore(wifi.get(i - 1).savedAt()), "not in the order first visited: " + wifi);
            }
            for (WifiNetwork w : wifi) {
                assertFalse(w.savedAt().isBefore(s.chronicle().phoneStart()), "saved before the phone: " + w);
                assertFalse(w.lastConnected().isAfter(s.chronicle().now()), "connected in the future: " + w);
                if (w.origin().kind() == Origin.Kind.EVENT && kindOf(s, w) == PlaceKind.HOTEL) {
                    assertTrue(s.chronicle().trips().stream().anyMatch(t -> t.id().equals(w.origin().id())), "a hotel network of no trip: " + w);
                } else if (w.origin().kind() == Origin.Kind.EVENT) {
                    venues++;
                    Event first = s.chronicle().event(w.origin().id()).orElseThrow();
                    assertEquals(w.placeId(), first.placeId(), "the origin event is elsewhere: " + w);
                    assertEquals(first.start(), w.savedAt(), "not saved at the first visit: " + w);
                    s.chronicle().events().stream().filter(e -> w.placeId().equals(e.placeId()))
                            .forEach(e -> assertFalse(e.start().isBefore(first.start()), "an earlier visit than the first: " + w));
                }
            }
        }
        assertTrue(venues > 5, "venue networks over 20 personas: " + venues);
    }

    @Test
    void homeNetworkIsSavedInTheFirstDaysAndWorkHasNone() {
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n);
            WifiNetwork h = home(s);
            assertTrue(Duration.between(s.chronicle().phoneStart(), h.savedAt()).compareTo(Duration.ofDays(2)) <= 0, "saved late: " + h);
            assertEquals(1, s.plan().wifi().stream().filter(w -> kindOf(s, w) == PlaceKind.HOME).count());
            assertTrue(s.plan().wifi().stream().noneMatch(w -> kindOf(s, w) == PlaceKind.WORK),
                    "a work network without a source");
        }
    }

    @Test
    void homeSsidFollowsTheOperator() {
        for (long n = 0; n < 30; n++) {
            Setup s = setup(n);
            String operator = s.world().choices().operator();
            String ssid = home(s).ssid();
            assertEquals(ssid, s.world().choices().homeSsid());
            String own = switch (operator) {
                case "KPN" -> "KPN[0-9A-F]{6}";
                case "Odido" -> "Odido-[0-9A-F]{6}";
                case "VodafoneZiggo" -> "Ziggo([0-9]{7}|[0-9A-F]{7})";
                default -> "(KPN[0-9A-F]{6}|Odido-[0-9A-F]{6}|Ziggo([0-9]{7}|[0-9A-F]{7}))";
            };
            String family = s.persona().inputs().familyName().trim();
            String given = s.persona().inputs().givenName().trim();
            boolean renamed = ssid.equals("Thuis") || ssid.equals("Home") || ssid.equals(family)
                    || ssid.equals("Familie " + family) || ssid.equals("Fam. " + family) || ssid.equals("WiFi " + family)
                    || ssid.equals("Huize " + family) || ssid.equals(given + " " + family);
            assertTrue(ssid.matches(own) || renamed, "operator " + operator + " has the home network " + ssid);
        }
    }

    @Test
    void aShareOfHomesIsRenamedAndTheRestKeepsTheRouterName() {
        int renamed = 0;
        int total = 200;
        for (long n = 0; n < total; n++) {
            String ssid = home(setup(n)).ssid();
            if (!ssid.matches("(KPN[0-9A-F]{6}|Odido-[0-9A-F]{6}|Ziggo([0-9]{7}|[0-9A-F]{7}))")) {
                renamed++;
            }
        }
        int expected = DATA.renamedPercent() * total / 100;
        assertTrue(Math.abs(renamed - expected) <= 25, "renamed homes " + renamed + " of " + total + ", expected about " + expected);
    }

    @Test
    void currentNetworkIsWhereThePersonaIsAtNow() {
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n);
            WifiNetwork h = home(s);
            Instant end = s.chronicle().now();
            for (Trip t : s.chronicle().trips()) {
                if (!t.from().isAfter(end) && t.to().isAfter(end)) {
                    end = t.from();
                }
            }
            assertFalse(h.lastConnected().isAfter(end), "connected at home during a trip: " + h);
            assertTrue(Duration.between(h.lastConnected(), end).compareTo(Duration.ofHours(3)) <= 0 || h.lastConnected().equals(h.savedAt()),
                    "the home network was last used long before the persona left: " + h);
        }
    }

    private static final String KIND_FORMS = "# source: test\n# licence: test\n# version: test\n# source: test data\n"
            + "ssid.venue.CAFE=Cafenet {name}\nssid.venue.SHOP=Shopnet {name}\nssid.venue.SUPERMARKET=Supernet {name}\n"
            + "ssid.venue.saved.percent=100\n";

    @Test
    void eachKindOfVenueHasItsOwnForms() {
        NetworkData data = NetworkData.parse("NL", KIND_FORMS);
        Set<PlaceKind> seen = new HashSet<>();
        for (long n = 0; n < 30; n++) {
            Setup s = setup(n, data);
            for (WifiNetwork w : s.plan().wifi()) {
                PlaceKind kind = kindOf(s, w);
                if (kind != PlaceKind.HOME) {
                    seen.add(kind);
                    String prefix = switch (kind) {
                        case CAFE -> "Cafenet ";
                        case SHOP -> "Shopnet ";
                        case SUPERMARKET -> "Supernet ";
                        default -> throw new AssertionError("a network for " + kind + ": " + w);
                    };
                    assertTrue(w.ssid().startsWith(prefix), kind + " takes the forms of another kind: " + w.ssid());
                }
            }
        }
        assertTrue(seen.size() >= 2, "kinds with a network over 30 personas: " + seen);
    }

    @Test
    void aVenueWhoseNameFollowsNoFormGetsNoNetwork() {
        NetworkData data = NetworkData.parse("NL", KIND_FORMS + "ssid.venue.formShare.CAFE=0\nssid.venue.formShare.SHOP=0\n"
                + "ssid.venue.formShare.SUPERMARKET=0\n");
        for (long n = 0; n < 20; n++) {
            assertTrue(setup(n, data).plan().wifi().stream().allMatch(w -> w.origin().kind() != Origin.Kind.EVENT),
                    "a venue network with no venue whose name follows a form");
        }
    }

    @Test
    void accessoriesFitTheFacts() {
        NetworkData data = NetworkData.parse("NL", VENDOR_DATA);
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n, data);
            assertEquals(1, s.plan().bluetooth().size());
            BluetoothPair b = s.plan().bluetooth().get(0);
            assertEquals("Test Headphones", b.name());
            assertEquals(1048, b.deviceClass());
            assertFalse(b.pairedAt().isBefore(s.chronicle().phoneStart()));
            assertFalse(b.pairedAt().isAfter(s.chronicle().now()));
            assertEquals(Origin.world(s.world().self().id()), b.origin());
        }
    }

    @Test
    void addressesAreUniversallyAdministered() {
        NetworkData data = NetworkData.parse("NL", VENDOR_DATA);
        for (long n = 0; n < 30; n++) {
            BluetoothPair b = setup(n, data).plan().bluetooth().get(0);
            assertTrue(b.address().matches("([0-9A-F]{2}:){5}[0-9A-F]{2}"), b.address());
            assertTrue(b.address().startsWith("3C:E0:F9:"), "not the maker's prefix: " + b.address());
            assertEquals(0, Integer.parseInt(b.address().substring(0, 2), 16) & 0x03, "local or group bit set: " + b.address());
        }
    }

    @Test
    void noPairingWithoutVendorData() {
        NetworkData none = NetworkData.parse("NL", KIND_FORMS);
        for (long n = 0; n < 10; n++) {
            assertTrue(setup(n, none).plan().bluetooth().isEmpty(), "a pairing with no product of the data");
        }
    }

    @Test
    void theDataMakesOnlyTheProductsItHolds() {
        Set<String> names = new HashSet<>();
        for (long n = 0; n < 60; n++) {
            for (BluetoothPair b : setup(n).plan().bluetooth()) {
                names.add(b.name());
                boolean headphones = b.name().equals("WH-1000XM5");
                assertTrue(b.address().startsWith(headphones ? "14:3F:A6:" : "F4:F3:AA:"), "not the maker's prefix: " + b);
                assertEquals(headphones ? 1048 : 1044, b.deviceClass(), b.toString());
            }
        }
        assertTrue(Set.of("WH-1000XM5", "JBL Flip 6", "JBL Charge 6").containsAll(names), "a product the data does not hold: " + names);
        assertTrue(names.size() >= 2, "products over 60 personas: " + names);
    }

    /** A product cannot be paired before it was sold (hostile reading, 2026-12-02: a JBL Charge 6 paired in 2024). */
    @Test
    void noAccessoryIsPairedBeforeItWasOnTheMarket() {
        java.util.Map<String, java.time.LocalDate> released = new java.util.HashMap<>();
        for (String kind : DATA.accessoryKinds()) {
            DATA.accessories(kind).forEach(a -> released.put(a.name(), a.released()));
        }
        assertEquals(java.time.LocalDate.of(2025, 4, 6), released.get("JBL Charge 6"));
        int paired = 0;
        for (long n = 0; n < 200; n++) {
            Setup s = setup(n);
            for (BluetoothPair b : s.plan().bluetooth()) {
                paired++;
                assertFalse(b.pairedAt().isBefore(released.get(b.name()).atStartOfDay(ZONE).toInstant()),
                        b.name() + " paired " + b.pairedAt() + ", sold from " + released.get(b.name()));
            }
        }
        assertTrue(paired > 20, "too few pairings to judge: " + paired);
    }

    @Test
    void anAccessoryNeedsItsDayOfSale() {
        NetworkData bad = NetworkData.parse("NL", "# source: test\n# licence: test\n# version: test\n# source: test data\n"
                + "accessory.CAR=Car:3CE0F9:1032\n");
        assertThrows(IllegalStateException.class, () -> bad.accessories("CAR"));
    }
}
