// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.ChronicleBuilder;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPlace;

/** The volume model, and the world and the frame of the chronicle that the volume's phone start and the persona's rhythm come from. */
class VolumeAndFrameTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final YearMonth LAST = YearMonth.of(2026, 10);

    private record Told(World world, Chronicle chronicle) {}

    private static VolumeCounts shaped(int months) {
        List<MonthCount> list = new ArrayList<>();
        for (int i = 0; i < months; i++) {
            list.add(new MonthCount(LAST.minusMonths(months - 1 - i), 40 + i * 15 + (i % 3) * 60, 10 + (i % 4) * 8, 5 + i, 1_000_000L * (i + 1)));
        }
        return new VolumeCounts(list);
    }

    private static Persona persona(String city) {
        return org.oblivios.decoy.content.TestSetup.derive(Seed.of(1, 2),
                PersonaProfile.open(new PersonaInputs("Sam", "Example", city, "NL", ZoneId.of("Europe/Amsterdam"), Locale.forLanguageTag("nl-NL"))), 2026);
    }

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZoneId.of("Europe/Amsterdam"), Locale.ROOT).pack();
    }

    /** The world of a persona in a country and the frame of its chronicle, from the world and the volume. */
    private static Told told(String city, VolumeModel v, CountryPack pack, Draws world, Draws chronicle) {
        Persona p = persona(city);
        World w = WorldBuilder.build(p, pack, DataSet.of(pack.code()), world);
        return new Told(w, ChronicleBuilder.frame(p, w, DataSet.of(pack.code()), v, NOW, chronicle));
    }

    private static int totalCamera(VolumeModel v) {
        int t = 0;
        for (YearMonth m : v.months()) {
            t += v.targetCamera(m);
        }
        return t;
    }

    private static double pearson(double[] x, double[] y) {
        double mx = 0, my = 0;
        for (int i = 0; i < x.length; i++) {
            mx += x[i];
            my += y[i];
        }
        mx /= x.length;
        my /= y.length;
        double sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < x.length; i++) {
            sxy += (x[i] - mx) * (y[i] - my);
            sxx += (x[i] - mx) * (x[i] - mx);
            syy += (y[i] - my) * (y[i] - my);
        }
        return sxy / Math.sqrt(sxx * syy);
    }

    private static double km(double lat, double lon, WorldPlace b) {
        double dLat = Math.toRadians(b.lat() - lat);
        double dLon = Math.toRadians(b.lon() - lon);
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLon / 2), 2);
        return 6371 * 2 * Math.asin(Math.sqrt(h));
    }

    @Test
    void degenerateCountsGiveDefaults() {
        List<VolumeCounts> degenerate = List.of(
                new VolumeCounts(List.of()),
                new VolumeCounts(List.of(new MonthCount(LAST, 5, 1, 0, 100))),
                new VolumeCounts(List.of(new MonthCount(LAST.minusMonths(1), 0, 30, 0, 100), new MonthCount(LAST, 0, 25, 0, 100))));
        for (VolumeCounts c : degenerate) {
            VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(3, 4)), LAST);
            assertFalse(v.warnings().isEmpty(), "a warning is expected for " + c);
            assertTrue(totalCamera(v) >= 200, "camera total " + totalCamera(v));
        }
    }

    /** The pool of gated saved images is small (about 1,800), so a default decoy takes about four a month (owner, 2026-12-06). */
    @Test
    void defaultSavedImagesAreAboutFourAMonth() {
        VolumeCounts none = new VolumeCounts(List.of());
        double total = 0;
        double months = 0;
        for (long i = 0; i < 100; i++) {
            VolumeModel v = VolumeModel.fromCounts(none, Draws.of(Seed.of(i, 5)), LAST);
            for (YearMonth m : v.months()) {
                total += v.targetSaved(m);
                months++;
            }
        }
        assertTrue(Math.abs(total / months - 4.0) < 0.5, "saved a month " + total / months);
    }

    /** No count ends the axis in the month the caller names, never in the month of the clock (DECOY-R2). */
    @Test
    void emptyCountsEndInTheMonthTheCallerNames() {
        VolumeCounts none = new VolumeCounts(List.of());
        VolumeModel v = VolumeModel.fromCounts(none, Draws.of(Seed.of(3, 4)), LAST);
        assertEquals(LAST, v.months().get(v.months().size() - 1));
        assertThrows(IllegalArgumentException.class, () -> VolumeModel.fromCounts(none, Draws.of(Seed.of(3, 4))));
    }

    @Test
    void cleanCountsGiveNoWarning() {
        assertTrue(VolumeModel.fromCounts(shaped(18), Draws.of(Seed.of(3, 4))).warnings().isEmpty());
    }

    @Test
    void targetWithin15Percent() {
        VolumeCounts c = shaped(18);
        VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(5, 6)));
        for (MonthCount m : c.months()) {
            assertTrue(v.targetCamera(m.month()) >= Math.floor(0.85 * m.camera()) && v.targetCamera(m.month()) <= Math.ceil(1.15 * m.camera()),
                    "camera " + m.camera() + " -> " + v.targetCamera(m.month()));
            assertTrue(v.targetScreenshots(m.month()) >= Math.floor(0.85 * m.screenshots()) && v.targetScreenshots(m.month()) <= Math.ceil(1.15 * m.screenshots()));
            assertTrue(v.targetSaved(m.month()) >= Math.floor(0.85 * m.saved()) && v.targetSaved(m.month()) <= Math.ceil(1.15 * m.saved()));
        }
    }

    @Test
    void monthlyShapeFollowsInput() {
        VolumeCounts c = shaped(18);
        VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(7, 8)));
        double[] in = new double[18];
        double[] out = new double[18];
        for (int i = 0; i < 18; i++) {
            in[i] = c.months().get(i).camera();
            out[i] = v.targetCamera(c.months().get(i).month());
        }
        assertTrue(pearson(in, out) >= 0.8, "correlation " + pearson(in, out));
    }

    private static VolumeCounts heavy(int months, long bytesPerMonth) {
        List<MonthCount> list = new ArrayList<>();
        for (int i = 0; i < months; i++) {
            list.add(new MonthCount(LAST.minusMonths(months - 1 - i), 40 + i * 15 + (i % 3) * 60, 10 + (i % 4) * 8, 5 + i, bytesPerMonth));
        }
        return new VolumeCounts(list);
    }

    /** The planned gallery stays under the cap, for the owner's counts and for the defaults (owner, 2026-11-25, ADR-318 (5)). */
    @Test
    void plannedBytesWithinCap() {
        for (long i = 0; i < 50; i++) {
            VolumeModel owner = VolumeModel.fromCounts(heavy(18, 900_000_000L), Draws.of(Seed.of(i, 1)));
            assertTrue(owner.plannedBytes() <= VolumeModel.GALLERY_CAP_BYTES, "owner counts, seed " + i + ": " + owner.plannedBytes());
            assertTrue(owner.warnings().stream().anyMatch(w -> w.contains("2 GB")), "a scaled volume says so: " + owner.warnings());
            VolumeModel none = VolumeModel.fromCounts(new VolumeCounts(List.of()), Draws.of(Seed.of(i, 2)), LAST);
            assertTrue(none.plannedBytes() <= VolumeModel.GALLERY_CAP_BYTES, "defaults, seed " + i + ": " + none.plannedBytes());
        }
    }

    @Test
    void shapeKeptUnderCap() {
        VolumeCounts c = heavy(18, 900_000_000L);
        VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(7, 8)));
        assertTrue(v.scale() < 0.5, "the counts are far over the cap: scale " + v.scale());
        double[] in = new double[18];
        double[] out = new double[18];
        for (int i = 0; i < 18; i++) {
            in[i] = c.months().get(i).camera();
            out[i] = v.targetCamera(c.months().get(i).month());
        }
        assertTrue(pearson(in, out) >= 0.8, "correlation " + pearson(in, out));
    }

    /** Screenshots and saved images are real items of small size: the cap scales the camera ceiling only. */
    @Test
    void screenshotsAndSavedKeepTheirTargetsUnderCap() {
        VolumeCounts c = heavy(18, 900_000_000L);
        VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(5, 6)));
        assertTrue(v.scale() < 1.0, "the cap applies: scale " + v.scale());
        for (MonthCount m : c.months()) {
            assertTrue(v.targetScreenshots(m.month()) >= Math.floor(0.85 * m.screenshots()) && v.targetScreenshots(m.month()) <= Math.ceil(1.15 * m.screenshots()),
                    "screenshots " + m.screenshots() + " -> " + v.targetScreenshots(m.month()));
            assertTrue(v.targetSaved(m.month()) >= Math.floor(0.85 * m.saved()) && v.targetSaved(m.month()) <= Math.ceil(1.15 * m.saved()),
                    "saved " + m.saved() + " -> " + v.targetSaved(m.month()));
        }
    }

    @Test
    void smallGalleryNotScaledUp() {
        VolumeCounts c = shaped(18);
        VolumeModel v = VolumeModel.fromCounts(c, Draws.of(Seed.of(5, 6)));
        assertEquals(1.0, v.scale());
        assertTrue(v.warnings().stream().noneMatch(w -> w.contains("2 GB")), "no cap warning: " + v.warnings());
        for (MonthCount m : c.months()) {
            assertTrue(v.targetCamera(m.month()) >= Math.floor(0.85 * m.camera()), "camera " + m.camera() + " -> " + v.targetCamera(m.month()));
        }
    }

    @Test
    void sameSeedSameTargets() {
        VolumeModel a = VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(9, 9)));
        VolumeModel b = VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(9, 9)));
        for (YearMonth m : a.months()) {
            assertEquals(a.targetCamera(m), b.targetCamera(m));
        }
    }

    @Test
    void noEventAfterNow() {
        for (long i = 0; i < 200; i++) {
            Chronicle c = told("Utrecht", VolumeModel.fromCounts(shaped(18), Draws.of(Seed.of(i, 1))), nl(), Draws.of(Seed.of(i, 2)), Draws.of(Seed.of(i, 2))).chronicle();
            assertTrue(c.phoneStart().isBefore(NOW.minus(Duration.ofDays(180))), "phone start " + c.phoneStart());
        }
    }

    @Test
    void phoneStartPrecedesTheFirstVolumeMonth() {
        VolumeCounts counts = shaped(18);
        Instant first = counts.months().get(0).month().atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        for (long i = 0; i < 50; i++) {
            Chronicle c = told("Utrecht", VolumeModel.fromCounts(counts, Draws.of(Seed.of(i, 1))), nl(), Draws.of(Seed.of(i, 2)), Draws.of(Seed.of(i, 2))).chronicle();
            assertFalse(c.phoneStart().isAfter(first), "phone start " + c.phoneStart() + " after first month " + first);
        }
    }

    @Test
    void rhythmHasNoWakeBetween0200And0500() {
        for (long i = 0; i < 500; i++) {
            Chronicle c = told("Utrecht", VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(i, 1))), nl(), Draws.of(Seed.of(i, 3)), Draws.of(Seed.of(i, 3))).chronicle();
            LocalTime w = c.routine().wakeWorkday();
            assertFalse(!w.isBefore(LocalTime.of(2, 0)) && w.isBefore(LocalTime.of(5, 0)), "wake " + w);
            assertTrue(!w.isBefore(LocalTime.of(5, 30)) && !w.isAfter(LocalTime.of(9, 30)), "wake " + w);
        }
    }

    @Test
    void homeAndWorkSitNearTheCity() {
        World world = told("Utrecht", VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(1, 1))), nl(), Draws.of(Seed.of(1, 2)), Draws.of(Seed.of(1, 2))).world();
        WorldPlace home = world.places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst().orElseThrow();
        WorldPlace work = world.places().stream().filter(p -> p.kind() == PlaceKind.WORK).findFirst().orElseThrow();
        assertTrue(km(52.09, 5.12, home) < 8, "home " + km(52.09, 5.12, home) + " km from the centre");
        assertTrue(km(52.09, 5.12, work) < 30, "work " + km(52.09, 5.12, work) + " km from the centre");
        assertTrue(km(home.lat(), home.lon(), work) > 0.2, "work is at home");
        // the places the persona goes to, as the timeline held them: home, work, cafes and shops
        Set<PlaceKind> daily = Set.of(PlaceKind.HOME, PlaceKind.WORK, PlaceKind.CAFE, PlaceKind.SHOP, PlaceKind.SUPERMARKET);
        assertTrue(world.places().stream().filter(p -> daily.contains(p.kind())).count() >= 5);
    }

    @Test
    void aCityWithoutPlaceDataIsRefusedNotReplaced() {
        // a pack that does not hold the persona's city: the world never takes another one
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> told("Utrecht",
                VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(1, 1))), Packs.neutral(), Draws.of(Seed.of(1, 2)), Draws.of(Seed.of(1, 2))));
        assertTrue(e.getMessage().startsWith("city: "), e.getMessage());
    }

    @Test
    void sameSeedSameStory() {
        Told a = told("Utrecht", VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(2, 2))), nl(), Draws.of(Seed.of(4, 4)), Draws.of(Seed.of(4, 4)));
        Told b = told("Utrecht", VolumeModel.fromCounts(shaped(12), Draws.of(Seed.of(2, 2))), nl(), Draws.of(Seed.of(4, 4)), Draws.of(Seed.of(4, 4)));
        assertEquals(a.world().places(), b.world().places());
        assertEquals(a.chronicle().routine().wakeWorkday(), b.chronicle().routine().wakeWorkday());
        assertEquals(a.chronicle().phoneStart(), b.chronicle().phoneStart());
    }
}
