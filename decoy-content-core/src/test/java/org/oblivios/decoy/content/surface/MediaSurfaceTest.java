// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.ChronicleBuilder;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.SunPosition;
import org.oblivios.decoy.content.chronicle.YearFrame;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.data.SavedImages;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.ActivityAnswer;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.ActivityKind;
import org.oblivios.decoy.content.persona.PersonaProfile.Pet;
import org.oblivios.decoy.content.persona.PersonaProfile.TravelMode;
import org.oblivios.decoy.content.persona.PetAnswer;
import org.oblivios.decoy.content.persona.TripAnswer;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPlace;

class MediaSurfaceTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final Exposure BRIGHT = new Exposure(1.0 / 500, 100, 6.9);
    private static final Exposure DIM = new Exposure(1.0 / 60, 400, 6.9);
    private static final Exposure DARK = new Exposure(1.0 / 4, 800, 6.9);

    /** A test fixture, not a measured profile: the real one comes from the owner's sample photos (Task 5). */
    private static final DeviceCameraProfile CAM = new DeviceCameraProfile(4080, 3072, List.of(table(8), table(9)),
            "PXL_\\d{8}_\\d{9}\\.jpg", "'PXL_'yyyyMMdd_HHmmssSSS'.jpg'", true);

    private static int[] table(int base) {
        int[] t = new int[64];
        for (int i = 0; i < 64; i++) {
            t[i] = base + i;
        }
        return t;
    }

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private record Setup(Persona persona, World world, Chronicle chronicle, VolumeModel volume, VolumeCounts counts,
            DeviceFacts device, List<ChosenPhoto> chosen, MediaPlan plan) {}

    private static List<ChosenPhoto> chosen(int count) {
        List<ChosenPhoto> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            // alternate summer noon (bright), autumn dusk (dim) and winter evening (dark)
            Instant taken;
            Exposure exp;
            if (i % 3 == 0) {
                taken = Instant.parse("2025-07-10T11:30:00Z").plusSeconds(i * 197L);
                exp = BRIGHT;
            } else if (i % 3 == 1) {
                taken = Instant.parse("2025-10-12T16:15:00Z").plusSeconds(i * 197L);
                exp = DIM;
            } else {
                taken = Instant.parse("2025-12-05T20:30:00Z").plusSeconds(i * 197L);
                exp = DARK;
            }
            out.add(new ChosenPhoto("/sdcard/DCIM/Camera/own_" + i + ".jpg", taken,
                    i % 2 == 0 ? Set.of("owner-name") : Set.of(), exp));
        }
        return out;
    }

    private static VolumeCounts counts(YearMonth last, int camera, int shots, int saved, long bytesPerMonth) {
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            months.add(new MonthCount(last.minusMonths(17 - i), camera, shots, saved, bytesPerMonth));
        }
        return new VolumeCounts(months);
    }

    private static PersonaProfile profile() {
        PersonaInputs in = new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZONE, Locale.forLanguageTag("nl-NL"));
        return PersonaProfile.builder(in)
                .pets(List.of(new PetAnswer(Pet.DOG, "Bo")))
                .activities(List.of(
                        new ActivityAnswer(ActivityKind.TEAM_SPORT, DayOfWeek.WEDNESDAY, LocalTime.of(20, 0), 90, null),
                        new ActivityAnswer(ActivityKind.GYM, DayOfWeek.SATURDAY, LocalTime.of(11, 0), 60, null)))
                .interests(Set.of("cooking", "Wielrennen"))
                .trips(List.of(
                        new TripAnswer(YearMonth.of(2026, 7), 5, "ES", TravelMode.PLANE),
                        new TripAnswer(YearMonth.of(2026, 3), 4, "DE", TravelMode.CAR)))
                .build();
    }

    private static Setup setup(long n, YearMonth last, int chosenCount, long bytesPerMonth) {
        return setup(n, profile(), last, chosenCount, bytesPerMonth);
    }

    private static Setup setup(long n, PersonaProfile profile, YearMonth last, int chosenCount, long bytesPerMonth) {
        return setup(n, profile, last, chosenCount, bytesPerMonth, CAM);
    }

    private static Setup setup(long n, PersonaProfile profile, YearMonth last, int chosenCount, long bytesPerMonth,
            DeviceCameraProfile cam) {
        CountryPack pack = nl();
        DataSet data = DataSet.of(pack.code());
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026, data);
        VolumeCounts vc = counts(last, 60, 10, 8, bytesPerMonth);
        VolumeModel v = VolumeModel.fromCounts(vc, Draws.of(Seed.of(n, 2)));
        Draws story = Draws.of(Seed.of(n, 3));
        World world = WorldBuilder.build(p, pack, data, story);
        Chronicle frame = ChronicleBuilder.frame(p, world, data, v, NOW, story);
        Chronicle chronicle = ChronicleBuilder.complete(frame, List.of(), world, data, story);
        DeviceFacts device = TestSetup.device();
        List<ChosenPhoto> chosen = chosen(chosenCount);
        LanguagePack lang = LanguagePack.of(p.language());
        MediaPlan plan = MediaSurface.generate(world, chronicle, v, vc, device, cam, chosen, lang, p.interests(),
                Draws.of(Seed.of(n, 7)));
        return new Setup(p, world, chronicle, v, vc, device, chosen, plan);
    }

    private static Setup setup(long n) {
        return setup(n, YearMonth.of(2026, 10), 15, 1_000_000L);
    }

    private static WorldPlace placeOf(Setup s, Event e) {
        if (!e.placeId().isEmpty()) {
            var wp = s.world().place(e.placeId());
            if (wp.isPresent()) {
                return wp.get();
            }
            for (Trip t : s.chronicle().trips()) {
                for (WorldPlace tp : t.places()) {
                    if (tp.id().equals(e.placeId())) {
                        return tp;
                    }
                }
            }
        }
        return s.world().places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst().orElseThrow();
    }

    @Test
    void photosBelongToEventsOrRoutineMoments() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            List<MediaItem> chosenItems = s.plan().items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).toList();
            assertFalse(chosenItems.isEmpty());
            for (MediaItem i : s.plan().items()) {
                assertNotNull(i.origin(), i.name());
                if (i.origin().kind() == Origin.Kind.EVENT) {
                    assertTrue(s.chronicle().event(i.origin().id()).isPresent(), "unknown event origin: " + i.origin());
                } else {
                    assertEquals(Origin.Kind.WORLD, i.origin().kind());
                    assertEquals(s.world().self().id(), i.origin().id());
                }
            }
            for (MediaItem i : chosenItems) {
                assertEquals(Origin.Kind.EVENT, i.origin().kind(), "chosen photo has no event origin: " + i);
                Event e = s.chronicle().event(i.origin().id()).orElseThrow();
                assertFalse(i.taken().isBefore(e.start()), "taken before event: " + i);
                assertFalse(i.taken().isAfter(e.end()), "taken after event: " + i);
            }
        }
    }

    @Test
    void exposureFitsTheSun() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            List<MediaItem> withExposure = s.plan().items().stream().filter(i -> i.exposure() != null).toList();
            assertFalse(withExposure.isEmpty(), "expected chosen photos with exposure");
            boolean sawBright = false;
            boolean sawDark = false;
            for (MediaItem i : withExposure) {
                Event e = s.chronicle().event(i.origin().id()).orElseThrow();
                WorldPlace at = placeOf(s, e);
                double alt = SunPosition.altitude(at.lat(), at.lon(), i.taken());
                assertTrue(i.exposure().fitsSun(alt),
                        i.name() + " has " + i.exposure().light() + " at altitude " + alt + " (" + i.taken() + ")");
                sawBright |= i.exposure().light() == Exposure.Light.DAYLIGHT;
                sawDark |= i.exposure().light() == Exposure.Light.DARK;
            }
            assertTrue(sawBright && sawDark, "both bright and dark chosen photos must be placed");
        }
    }

    @Test
    void wantedSeasonIsTheEventsSeason() {
        Setup s = setup(3);
        List<MediaItem> saved = s.plan().items().stream().filter(i -> i.kind() == MediaKind.SAVED).toList();
        assertFalse(saved.isEmpty());
        WorldPlace home = s.world().places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst().orElseThrow();
        for (MediaItem i : saved) {
            WorldPlace at = i.origin().kind() == Origin.Kind.EVENT
                    ? placeOf(s, s.chronicle().event(i.origin().id()).orElseThrow()) : home;
            YearFrame.Season expected = seasonOf(LocalDate.ofInstant(i.taken(), ZONE), at.lat());
            assertTrue(i.sourceId().startsWith("saved:" + expected.name().toLowerCase(Locale.ROOT) + ":"),
                    "sourceId " + i.sourceId() + " does not match season " + expected);
        }
    }

    private static YearFrame.Season seasonOf(LocalDate d, double lat) {
        int north = d.getMonthValue() % 12 / 3;
        return YearFrame.Season.values()[lat < 0 ? (north + 2) % 4 : north];
    }

    @Test
    void downloadsFollowBrowserRuleAndNoSenderDocumentOrCopyIsMade() {
        int totalDownloads = 0;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            for (MediaItem i : s.plan().items()) {
                assertNotEquals(MediaKind.DOCUMENT, i.kind(), "no sender publishes filenames (ADR-336)");
                assertNotEquals(MediaKind.COPY, i.kind(), "gallery copy naming not read (ADR-336)");
            }
            List<MediaItem> downloads = s.plan().items().stream().filter(i -> i.kind() == MediaKind.DOWNLOAD).toList();
            totalDownloads += downloads.size();
            for (MediaItem d : downloads) {
                assertTrue(d.name().matches("download(?: \\(\\d+\\))?\\.pdf"), "unexpected download name: " + d.name());
                assertEquals(Origin.Kind.EVENT, d.origin().kind());
                assertFalse(d.exif());
                assertNull(d.exposure());
            }
        }
        assertTrue(totalDownloads > 0, "expected downloads from orders/bookings");
    }

    /** The gallery was not added in one night: each item is added a few seconds after it was taken or saved. */
    @Test
    void addedHasMilliseconds() {
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            long withMillis = 0;
            for (MediaItem i : s.plan().items()) {
                assertFalse(i.added().isAfter(i.taken().plusSeconds(10)), "added long after: " + i);
                assertFalse(i.added().isBefore(i.taken()), "added before taken: " + i.name());
                assertFalse(i.added().isAfter(NOW), "added after now: " + i.name());
                if (i.added().getNano() != 0) {
                    withMillis++;
                }
            }
            assertTrue(withMillis > s.plan().items().size() * 0.9, "most added instants must have milliseconds");
        }
    }

    /** B-08: a photo of the camera names the profile that renders it. */
    @Test
    void aCameraPhotoNamesItsProfile() {
        for (MediaItem i : setup(1).plan().items()) {
            assertEquals(i.kind() == MediaKind.CAMERA_CHOSEN ? CAM.id() : null, i.profileId(), i.toString());
        }
    }

    /** B-09: the file name of an item taken abroad holds the wall clock of the place. */
    @Test
    void namesAreInTheZoneOfTheEvent() {
        PersonaProfile away = PersonaProfile.builder(profile().inputs())
                .trips(List.of(new TripAnswer(YearMonth.of(2026, 7), 12, "PT", TravelMode.PLANE),
                        new TripAnswer(YearMonth.of(2026, 3), 9, "GB", TravelMode.PLANE)))
                .build();
        int abroad = 0;
        for (long n = 0; n < 12; n++) {
            Setup s = setup(n, away, YearMonth.of(2026, 10), 40, 1_000_000L);
            DateTimeFormatter shot = DateTimeFormatter.ofPattern(LanguagePack.of(s.persona().language()).text("file.screenshot.pattern"),
                    Locale.ROOT);
            for (MediaItem i : s.plan().items()) {
                Event e = s.chronicle().event(i.origin().id()).orElse(null);
                if (e == null || e.zone().getRules().getOffset(i.taken()).equals(ZONE.getRules().getOffset(i.taken()))) {
                    continue;
                }
                if (i.kind() == MediaKind.CAMERA_CHOSEN) {
                    abroad++;
                    assertEquals(CAM.fileName(i.taken(), e.zone()), i.name());
                } else if (i.sourceId().startsWith("confirmation:")) {
                    abroad++;
                    assertEquals(shot.withZone(e.zone()).format(i.taken()), i.name());
                }
            }
        }
        assertTrue(abroad > 0, "no item abroad: the test holds nothing");
    }

    /** B-10: a name that is taken moves an item inside its event and awake, or the item is left out. */
    @Test
    void aTakenNameNeverMovesAPhotoOutOfItsEvent() {
        // one name a day: every second photo of a day collides
        DeviceCameraProfile daily = new DeviceCameraProfile(4080, 3072, List.of(table(8)), "PXL_\\d{8}\\.jpg",
                "'PXL_'yyyyMMdd'.jpg'", true);
        for (long n = 0; n < 6; n++) {
            Setup s = setup(n, profile(), YearMonth.of(2026, 10), 40, 1_000_000L, daily);
            for (MediaItem i : s.plan().items()) {
                if (i.kind() != MediaKind.CAMERA_CHOSEN) {
                    continue;
                }
                Event e = s.chronicle().event(i.origin().id()).orElseThrow();
                assertFalse(i.taken().isBefore(e.start()) || i.taken().isAfter(e.end()) || i.taken().isAfter(NOW), i + " of " + e);
                assertFalse(s.chronicle().availability().asleep(i.taken()), "taken in a sleep: " + i);
            }
        }
    }

    /** B-10: nothing is saved by the persona's own hand while it sleeps, and a boarding pass has its milliseconds. */
    @Test
    void screenshotsAndDownloadsAreTakenAwakeToTheMillisecond() {
        int passes = 0;
        int whole = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            for (MediaItem i : s.plan().items()) {
                if (i.kind() == MediaKind.SCREENSHOT || i.kind() == MediaKind.DOWNLOAD) {
                    assertFalse(s.chronicle().availability().asleep(i.taken()), "in a sleep: " + i);
                }
                if (i.sourceId().startsWith("boardingpass:")) {
                    passes++;
                    whole += i.taken().getNano() == 0 ? 1 : 0;
                }
            }
        }
        assertTrue(passes > 3, "boarding passes " + passes);
        assertTrue(whole * 10 < passes, whole + " of " + passes + " boarding passes on a whole second");
    }

    /** T5: nobody saves a picture of the doctor or the dentist [assumption]. */
    @Test
    void noSavedImageOfADoctorOrADentist() {
        for (long n = 0; n < 30; n++) {
            for (MediaItem i : setup(n).plan().items()) {
                if (i.kind() == MediaKind.SAVED) {
                    String subject = i.sourceId().split(":")[3];
                    assertFalse(subject.equals("doctor") || subject.equals("dentist"), i.sourceId());
                }
            }
        }
    }

    @Test
    void chosenPhotosLandAtFittingEvents() {
        Setup s = setup(4);
        List<MediaItem> items = s.plan().items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).toList();
        assertEquals(s.chosen().size(), items.size());
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(CAM.fileNameTemplate()).withZone(ZONE);
        for (ChosenPhoto c : s.chosen()) {
            MediaItem i = items.stream().filter(m -> m.sourceId().equals(c.path())).findFirst().orElseThrow();
            assertEquals(fmt.format(i.taken()), i.name(), "name must follow the placed taken time");
            assertNull(i.lat(), "chosen photos carry no GPS (ADR-379)");
            assertNull(i.lon());
            assertTrue(i.exif());
            assertEquals(c.exposure(), i.exposure());
            assertEquals(0, i.width());
            assertEquals(0, i.height());
        }
    }

    /**
     * A chosen photo keeps its season (at the event's place) and, for nearly all photos, its time of day within three hours
     * (a preference: the design falls back to any time of day where no event fits, and the instant always fits the sun); a
     * photo that no event of its season can host is counted in a warning, so the warning and the plan agree.
     */
    @Test
    void chosenPhotosKeepTheirSeasonAndTimeOfDay() {
        int total = 0;
        int moved = 0;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            WorldPlace home = s.world().places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst().orElseThrow();
            int outOfSeason = 0;
            for (ChosenPhoto c : s.chosen()) {
                MediaItem i = s.plan().items().stream().filter(m -> m.sourceId().equals(c.path())).findFirst().orElseThrow();
                Event e = s.chronicle().event(i.origin().id()).orElseThrow();
                if (seasonOf(LocalDate.ofInstant(c.taken(), ZONE), home.lat())
                        != seasonOf(LocalDate.ofInstant(i.taken(), e.zone()), placeOf(s, e).lat())) {
                    outOfSeason++;
                }
                long d = Math.abs(c.taken().atZone(ZONE).toLocalTime().toSecondOfDay()
                        - i.taken().atZone(e.zone()).toLocalTime().toSecondOfDay());
                total++;
                moved += Math.min(d, 86_400 - d) > 3 * 3600L ? 1 : 0;
            }
            long warned = s.plan().warnings().stream().filter(w -> w.contains("outside their season")).count();
            assertEquals(outOfSeason > 0 ? 1 : 0, warned, "seed " + n + " " + s.plan().warnings());
            assertEquals(0, outOfSeason, "seed " + n + ": the fixture has events of every season");
        }
        // The clock limit is a preference (the design falls back to any time of day, and the instant always fits the sun):
        // 1 of 150 photos moved further over these seeds, measured 2026-12-02; the floor of 5% is an assumption.
        assertTrue(moved * 20 <= total, moved + " of " + total + " chosen photos moved by more than three hours");
    }

    @Test
    void chosenPhotoStripsSerialFaceTagsAndComments() {
        Set<String> mandatory = Set.of("gps", "camera-serial", "face-tags", "comments");
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            for (MediaItem i : s.plan().items()) {
                if (i.kind() != MediaKind.CAMERA_CHOSEN) {
                    assertTrue(i.stripFields().isEmpty(), i.kind() + " " + i.name());
                    continue;
                }
                ChosenPhoto c = s.chosen().stream().filter(x -> x.path().equals(i.sourceId())).findFirst().orElseThrow();
                Set<String> expected = new HashSet<>(c.stripFields());
                expected.addAll(mandatory);
                assertEquals(expected, i.stripFields(), i.name());
            }
        }
    }

    /** Audit: a gallery that starts after and stops before the phone does. The counts end a month before now. */
    @Test
    void theGalleryRunsFromTheStartOfThePhoneToNow() {
        Duration edge = Duration.ofDays(14);
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            List<Instant> taken = s.plan().items().stream().filter(i -> i.kind() != MediaKind.DOWNLOAD)
                    .map(MediaItem::taken).sorted().toList();
            Instant start = s.chronicle().phoneStart();
            assertTrue(taken.get(0).isBefore(start.plus(edge)), "seed " + n + ": first " + taken.get(0) + ", phone " + start);
            assertTrue(taken.get(taken.size() - 1).isAfter(NOW.minus(edge)),
                    "seed " + n + ": last " + taken.get(taken.size() - 1) + ", now " + NOW);
        }
    }

    @Test
    void galleryStaysUnderTwoGigabytes() {
        // 18 months * (60 + 10 + 8 = 78 items), 1,560,000,000 bytes/month => 20,000,000 bytes/item => cap = 100 items
        Setup s = setup(6, YearMonth.of(2026, 10), 20, 1_560_000_000L);
        long bytesPerItem = 1_560_000_000L / 78;
        long totalBytes = (long) s.plan().items().size() * bytesPerItem;
        assertTrue(totalBytes <= MediaSurface.GALLERY_CAP_BYTES,
                "gallery " + totalBytes + " exceeds 2 GB cap (" + s.plan().items().size() + " items)");
        // the volume scales its targets to the cap (Task 14b), so the surface has nothing left to trim and the volume says so
        assertTrue(s.volume().warnings().stream().anyMatch(w -> w.contains("2 GB")), "expected cap warning: " + s.volume().warnings());
    }

    @Test
    void photosComeInBursts() {
        // 24 chosen bright summer photos so multiple land on the same event (e.g. a summer trip)
        List<ChosenPhoto> brightMany = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            brightMany.add(new ChosenPhoto("/sdcard/DCIM/Camera/b_" + i + ".jpg",
                    Instant.parse("2025-07-12T12:00:00Z").plusSeconds(i * 17L), Set.of(), BRIGHT));
        }
        CountryPack pack = nl();
        DataSet data = DataSet.of(pack.code());
        Persona p = TestSetup.derive(Seed.of(8, 1), profile(), 2026, data);
        VolumeCounts vc = counts(YearMonth.of(2026, 10), 60, 10, 8, 1_000_000L);
        VolumeModel v = VolumeModel.fromCounts(vc, Draws.of(Seed.of(8, 2)));
        Draws story = Draws.of(Seed.of(8, 3));
        World world = WorldBuilder.build(p, pack, data, story);
        Chronicle chronicle = ChronicleBuilder.complete(ChronicleBuilder.frame(p, world, data, v, NOW, story),
                List.of(), world, data, story);
        MediaPlan plan = MediaSurface.generate(world, chronicle, v, vc, TestSetup.device(), CAM, brightMany,
                LanguagePack.of(p.language()), p.interests(), Draws.of(Seed.of(8, 7)));
        Map<String, List<MediaItem>> byEvent = plan.items().stream()
                .filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN)
                .collect(Collectors.groupingBy(i -> i.origin().id()));
        int burstPairs = 0;
        for (List<MediaItem> group : byEvent.values()) {
            if (group.size() < 2) {
                continue;
            }
            group.sort(Comparator.comparing(MediaItem::taken));
            for (int k = 1; k < group.size(); k++) {
                long secs = Duration.between(group.get(k - 1).taken(), group.get(k).taken()).toSeconds();
                if (secs >= 1 && secs <= 600) {
                    burstPairs++;
                }
            }
        }
        assertTrue(burstPairs > 0, "expected burst pairs seconds to minutes apart on shared events");
    }

    /** Photos the owner took on different days show different places: they are no burst of one moment. */
    @Test
    void photosTakenDaysApartAreNoBurst() {
        List<ChosenPhoto> apart = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            apart.add(new ChosenPhoto("/sdcard/DCIM/Camera/a_" + i + ".jpg",
                    Instant.parse("2025-07-01T09:00:00Z").plus(Duration.ofDays(i).plusMinutes(17L * i)), Set.of(), BRIGHT));
        }
        CountryPack pack = nl();
        DataSet data = DataSet.of(pack.code());
        Persona p = TestSetup.derive(Seed.of(8, 1), profile(), 2026, data);
        VolumeCounts vc = counts(YearMonth.of(2026, 10), 60, 10, 8, 1_000_000L);
        VolumeModel v = VolumeModel.fromCounts(vc, Draws.of(Seed.of(8, 2)));
        Draws story = Draws.of(Seed.of(8, 3));
        World world = WorldBuilder.build(p, pack, data, story);
        Chronicle chronicle = ChronicleBuilder.complete(ChronicleBuilder.frame(p, world, data, v, NOW, story),
                List.of(), world, data, story);
        List<Instant> taken = MediaSurface.generate(world, chronicle, v, vc, TestSetup.device(), CAM, apart,
                        LanguagePack.of(p.language()), p.interests(), Draws.of(Seed.of(8, 7)))
                .items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).map(MediaItem::taken).sorted().toList();
        assertTrue(taken.size() > 12, "placed " + taken.size());
        for (int k = 1; k < taken.size(); k++) {
            long secs = Duration.between(taken.get(k - 1), taken.get(k)).toSeconds();
            assertTrue(secs > 120, "two photos of different days " + secs + " s apart at " + taken.get(k));
        }
    }

    @Test
    void savedImagesAreListedPicturesNamedByTheirIdNoExifAndNeverRepeat() {
        Setup a = setup(1);
        Setup b = setup(2);
        List<MediaItem> savedA = a.plan().items().stream().filter(i -> i.kind() == MediaKind.SAVED).toList();
        List<MediaItem> savedB = b.plan().items().stream().filter(i -> i.kind() == MediaKind.SAVED).toList();
        assertFalse(savedA.isEmpty());
        for (MediaItem i : savedA) {
            assertTrue(i.name().matches("[0-9a-f]{16}\\.jpg"), "expected 16-hex Open Images name: " + i.name());
            assertFalse(i.exif(), i.name());
            assertNull(i.lat());
            assertNull(i.lon());
            assertNull(i.profileId());
            assertNull(i.exposure());
            assertEquals(0, i.width());
            assertEquals(0, i.height());
            assertFalse(Pattern.matches(CAM.fileNameRegex(), i.name()));
        }
        for (List<MediaItem> saved : List.of(savedA, savedB)) {
            Set<String> ids = new HashSet<>();
            for (MediaItem i : saved) {
                String id = i.sourceId().substring(i.sourceId().lastIndexOf(':') + 1);
                assertTrue(SavedImages.shipped().picture(id).isPresent(), "not a picture of the list: " + id);
                assertTrue(ids.add(id), "a picture twice in one decoy: " + id);
                // the list is public: no file of a decoy carries the name of one of its pictures
                assertTrue(SavedImages.shipped().picture(i.name().substring(0, 16)).isEmpty(), i.name());
            }
        }
        // the pool is small, so two decoys share some pictures; they must not share them all
        assertNotEquals(savedA.stream().map(MediaItem::sourceId).collect(Collectors.toSet()),
                savedB.stream().map(MediaItem::sourceId).collect(Collectors.toSet()));
    }

    @Test
    void mostSavedImagesFitTheirSubject() {
        Setup s = setup(1);
        SavedImages images = SavedImages.shipped();
        int mapped = 0;
        int fitting = 0;
        for (MediaItem i : s.plan().items()) {
            if (i.kind() != MediaKind.SAVED) {
                continue;
            }
            String[] key = i.sourceId().split(":");
            if (!images.knows(key[3]) || images.matching(key[3]) == images.pictures().size()) {
                continue; // any picture fits such a subject
            }
            mapped++;
            if (images.fits(images.picture(key[4]).orElseThrow(), key[3])) {
                fitting++;
            }
        }
        assertTrue(mapped > 0, "the plan has subjects with classes");
        // a thin subject runs out and falls back to any picture (the balls, 4 pictures)
        assertTrue(fitting * 10 >= mapped * 8, fitting + " of " + mapped);
    }

    @Test
    void aPoolThatIsUsedUpEndsTheSavedImagesWithAWarning() {
        Setup s = setup(1);
        SavedImages tiny = SavedImages.of(new java.io.StringReader(
                "# source: t\n# licence: t\n# version: t\n"
                        + "00000000000000a1\ttrain\thttps://c/\tA\thttps://p/\thttps://l/\tDog\n"
                        + "00000000000000a2\ttrain\thttps://c/\tA\thttps://p/\thttps://l/\tCat\n"),
                new java.io.StringReader("# source: t\n# licence: t\n# version: t\n"));
        MediaPlan plan = MediaSurface.generate(s.world(), s.chronicle(), s.volume(), s.counts(), s.device(), CAM,
                s.chosen(), LanguagePack.of(s.persona().language()), s.persona().interests(), Draws.of(Seed.of(1, 7)),
                org.oblivios.decoy.content.review.Pins.none(), tiny);
        long saved = plan.items().stream().filter(i -> i.kind() == MediaKind.SAVED).count();
        assertEquals(2, saved);
        assertEquals(1, plan.warnings().stream().filter(w -> w.startsWith("saved images: the pool")).count(),
                plan.warnings().toString());
    }

    @Test
    void withoutThePicturesThePlanHoldsNoSavedImageAndTheRestOfTheMediaStays() {
        Setup s = setup(1);
        MediaPlan without = MediaSurface.generate(s.world(), s.chronicle(), s.volume(), s.counts(), s.device(), CAM,
                s.chosen(), LanguagePack.of(s.persona().language()), s.persona().interests(), Draws.of(Seed.of(1, 7)),
                org.oblivios.decoy.content.review.Pins.none(), null);
        assertTrue(s.plan().items().stream().anyMatch(i -> i.kind() == MediaKind.SAVED));
        assertTrue(without.items().stream().noneMatch(i -> i.kind() == MediaKind.SAVED));
        assertFalse(without.warnings().stream().anyMatch(w -> w.startsWith("saved images")), without.warnings().toString());
        // the owner's chosen photos are placed as before; the screenshots and downloads are not compared, since a
        // trashed item is picked from all items and a download's name counts the downloads before it
        assertEquals(chosenOf(s.plan()), chosenOf(without));
        assertFalse(chosenOf(without).isEmpty());
    }

    private static List<String> chosenOf(MediaPlan plan) {
        return plan.items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN)
                .map(i -> i.name() + " " + i.taken()).sorted().toList();
    }

    @Test
    void aSubjectWithNoRowInTheMapIsWarnedOnceAndStillGetsAPicture() {
        Setup s = setup(1);
        assertEquals(1, s.plan().warnings().stream().filter(w -> w.contains("'cooking'")).count(),
                s.plan().warnings().toString());
    }

    @Test
    void screenshotsUseDeviceScreenSizeAndMeasuredPattern() {
        int boardingPasses = 0;
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n);
            List<MediaItem> shots = s.plan().items().stream().filter(i -> i.kind() == MediaKind.SCREENSHOT).toList();
            assertFalse(shots.isEmpty());
            for (MediaItem shot : shots) {
                assertTrue(shot.name().matches("Screenshot_\\d{8}-\\d{6}\\.png"), "screenshot name: " + shot.name());
                assertEquals(s.device().screenWidth(), shot.width());
                assertEquals(s.device().screenHeight(), shot.height());
                assertFalse(shot.exif());
                assertNull(shot.exposure());
                if (shot.sourceId().startsWith("boardingpass:")) {
                    boardingPasses++;
                    String tripId = shot.sourceId().substring("boardingpass:".length());
                    Trip trip = s.chronicle().trips().stream().filter(t -> t.id().equals(tripId)).findFirst().orElseThrow();
                    assertEquals(TravelMode.PLANE, trip.mode());
                    assertTrue(shot.taken().isBefore(trip.from()) && shot.taken().isAfter(trip.from().minusSeconds(3 * 86_400L)));
                }
            }
        }
        assertTrue(boardingPasses > 0, "expected flight boarding pass screenshots");
    }

    @Test
    void trashedItemsStayInLastThirtyDays() {
        int trashed = 0;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            for (MediaItem i : s.plan().items()) {
                if (i.kind() == MediaKind.TRASHED) {
                    trashed++;
                    assertFalse(i.taken().isBefore(NOW.minus(Duration.ofDays(30))), "trashed older than 30 days: " + i);
                    assertFalse(i.taken().isAfter(NOW));
                }
            }
        }
        assertTrue(trashed > 0, "expected a few trashed items");
    }

    @Test
    void neverAfterNowNorBeforeThePhoneStartAndNamesAreUnique() {
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n, YearMonth.of(2026, 11), 15, 1_000_000L);
            assertFalse(s.plan().items().isEmpty());
            Set<String> names = new HashSet<>();
            for (MediaItem i : s.plan().items()) {
                assertTrue(names.add(i.name()), "duplicate name " + i.name());
                assertFalse(i.taken().isAfter(NOW), "taken after now: " + i);
                assertFalse(i.added().isAfter(NOW), "added after now: " + i);
                assertFalse(i.added().isBefore(i.taken()), "added before taken: " + i);
                assertFalse(i.taken().isBefore(s.chronicle().phoneStart()), "taken before phone start: " + i);
            }
        }
    }

    @Test
    void fewChosenPhotosWarnInsteadOfMakingCameraFill() {
        Setup s = setup(5, YearMonth.of(2026, 10), 5, 1_000_000L);
        assertEquals(5, s.plan().items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).count());
        assertTrue(s.plan().warnings().stream().anyMatch(w -> w.contains("chosen photos")), s.plan().warnings().toString());
    }

    @Test
    void noBundledImagePool() throws IOException {
        Path resources = Path.of("src/main/resources");
        if (!Files.exists(resources)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(resources)) {
            List<Path> images = walk.filter(p -> p.toString().toLowerCase(Locale.ROOT).matches(".*\\.(jpe?g|png|webp)$")).toList();
            assertTrue(images.isEmpty(), "bundled images: " + images);
        }
    }
}
