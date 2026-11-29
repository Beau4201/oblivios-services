package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;

/** Task 20: the network as a view of the world and the chronicle, from the forms read at their sources. */
class NetworkTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final NetworkData DATA = NetworkData.load("NL");
    private static final String VENDOR_DATA = "# source: test\n# licence: test\n# version: test\n# source: test data\n"
            + "accessory.HEADPHONES=Test Headphones:3CE0F9:1048\naccessory.percent.HEADPHONES=100\n";

    record Setup(Persona persona, World world, Chronicle chronicle, NetworkPlan plan) {}

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private static Setup setup(long n, NetworkData data) {
        PersonaProfile profile = PersonaProfile.open(Profiles.inputs());
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.world(), told.chronicle(), NetworkSurface.generate(p, told.world(), told.chronicle(), data,
                Draws.of(Seed.of(n, 5))));
    }

    private static Setup setup(long n) {
        return setup(n, DATA);
    }

    private static WifiNetwork home(Setup s) {
        return s.plan().wifi().stream().filter(w -> s.world().place(w.placeId()).map(p -> p.kind() == PlaceKind.HOME).orElse(false))
                .findFirst().orElseThrow(() -> new AssertionError("no home network"));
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
                if (w.origin().kind() == Origin.Kind.EVENT) {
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
            assertEquals(1, s.plan().wifi().stream().filter(w -> s.world().place(w.placeId()).get().kind() == PlaceKind.HOME).count());
            assertTrue(s.plan().wifi().stream().noneMatch(w -> s.world().place(w.placeId()).get().kind() == PlaceKind.WORK),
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
            assertTrue(ssid.matches(own), "operator " + operator + " has the home network " + ssid);
        }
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
        for (long n = 0; n < 10; n++) {
            assertTrue(setup(n).plan().bluetooth().isEmpty(), "a pairing with no product of the data");
        }
    }
}
