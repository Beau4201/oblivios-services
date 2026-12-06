// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Bursts;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.SunPosition;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.chronicle.YearFrame;
import org.oblivios.decoy.content.data.SavedImages;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.TravelMode;
import org.oblivios.decoy.content.review.Pins;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPet;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The gallery and downloads store of the decoy as a view of the world and the chronicle.
 *
 * <p>Camera photos are the owner's chosen photos only (ADR-379; no {@code CAMERA_FILL} and no faked metadata): each is
 * placed at a fitting event of the chronicle (matching season, time of day and solar altitude for its real
 * {@link Exposure}, grouped in bursts when several share an event), carries no GPS, and lists {@link #ALWAYS_STRIP}
 * beside the owner's own marks. Saved images carry Open Images selection keys (ADR-380) naming season, light and
 * subject (driven by the world's pets, interests and events) and the id of a picture of the list that fits the subject
 * ({@link SavedImages}), with no EXIF; no picture is given twice. The file has a random 16-hex name, never the id: the
 * list is public, and names from it would show a decoy to anyone who holds it.
 * Screenshots use the device screen size and the measured {@code PRIV-002} pattern from {@code files.properties}.
 * Downloads follow Chromium's fallback rule ({@code download.pdf}, {@code download (1).pdf}); no sender-named
 * {@code DOCUMENT} and no {@code COPY} are made (ADR-336). A few recent items are marked {@code TRASHED}. The gallery
 * stays under {@link #GALLERY_CAP_BYTES} by the owner's bytes per item.
 */
public final class MediaSurface {
    public static final long GALLERY_CAP_BYTES = VolumeModel.GALLERY_CAP_BYTES;
    public static final Set<String> ALWAYS_STRIP = Set.of("gps", "camera-serial", "face-tags", "comments");
    private static final int USAGE_WINDOW_DAYS = 28;
    private static final Duration USAGE_MAX_EVENT = Duration.ofHours(2);
    private static final int TRASH_RETENTION_DAYS = 30;
    private static final double BOOKING_DOWNLOAD_SHARE = 0.5;
    private static final double ORDER_DOWNLOAD_SHARE = 0.25;
    private static final int BOARDING_PASS_PERCENT = 70;
    /** How far a chosen photo's time of day may move to fit an event; {@code [assumption]}. */
    private static final long CLOCK_LIMIT_SECONDS = 3 * 3600L;
    private static final int BURST_MIN_SECONDS = 8;
    private static final int BURST_MAX_SECONDS = 180;
    /** Photos the owner took this close to each other may be one burst in the story [assumption]. */
    private static final Duration ONE_MOMENT = Duration.ofMinutes(10);
    /** How far from its moment an item with a taken name looks for a free one [assumption]. */
    private static final int NAME_SEARCH_SECONDS = 600;
    private static final int ADDED_AFTER_LEAST_MILLIS = 1_000;
    private static final int ADDED_AFTER_SPREAD_MILLIS = 4_000;
    private static final int[] DAY_CANDIDATE_HOURS = {12, 14, 10, 16, 15, 11};
    private static final int[] DARK_CANDIDATE_HOURS = {21, 22, 20, 19, 23, 6};

    private MediaSurface() {}

    public static MediaPlan generate(World world, Chronicle chronicle, VolumeModel volume, VolumeCounts counts,
            DeviceFacts device, DeviceCameraProfile cam, List<ChosenPhoto> chosen, LanguagePack lang,
            Set<String> interests, Draws draws) {
        return generate(world, chronicle, volume, counts, device, cam, chosen, lang, interests, draws, Pins.none());
    }

    /** As above, with the events the owner pinned chosen photos to ({@code photo:<path>.event}). */
    public static MediaPlan generate(World world, Chronicle chronicle, VolumeModel volume, VolumeCounts counts,
            DeviceFacts device, DeviceCameraProfile cam, List<ChosenPhoto> chosen, LanguagePack lang,
            Set<String> interests, Draws draws, Pins pins) {
        return generate(world, chronicle, volume, counts, device, cam, chosen, lang, interests, draws, pins,
                SavedImages.shipped());
    }

    /**
     * As above, with the pictures a decoy may save given (the list that is built into the library by default).
     * {@code images} is null when the owner did not agree to the download: the plan then holds no saved image (ADR-430).
     */
    public static MediaPlan generate(World world, Chronicle chronicle, VolumeModel volume, VolumeCounts counts,
            DeviceFacts device, DeviceCameraProfile cam, List<ChosenPhoto> chosen, LanguagePack lang,
            Set<String> interests, Draws draws, Pins pins, SavedImages images) {
        return new Builder(world, chronicle, volume, counts, device, cam, lang, interests, draws, images)
                .build(chosen, pins.photoEvents());
    }

    /** The slug of an interest as the subject of a saved image: the key of {@code data/saved/subjects.tsv}. */
    static String slug(String interest) {
        return interest.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    private static final class Builder {
        private final World world;
        private final Chronicle chronicle;
        private final VolumeModel volume;
        private final VolumeCounts counts;
        private final DeviceFacts device;
        private final DeviceCameraProfile cam;
        private final Set<String> winterSubjects;
        private final LanguagePack lang;
        private final Set<String> interests;
        private final Draws draws;
        private final ZoneId zone;
        private final Instant phoneStart;
        private final Instant now;
        private final Availability availability;
        private final List<Event> sleeps;
        private final WorldPlace home;
        private final Map<String, WorldPlace> placesById = new HashMap<>();
        private final Map<String, Trip> tripsById = new HashMap<>();
        private final List<MediaItem> items = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private final Set<String> names = new HashSet<>();
        private final Map<YearMonth, Instant[]> windows = new TreeMap<>();
        private final RandomGenerator addedStream;
        private final DateTimeFormatter shotFormat;
        private final String downloadFallback;
        private final Origin selfOrigin;
        private final SavedImages images;
        /** The pictures this plan has taken: none is given twice to one decoy. */
        private final Set<String> usedPictures = new HashSet<>();
        private final Set<String> unmappedSubjects = new TreeSet<>();
        private boolean poolUsedUp;

        Builder(World world, Chronicle chronicle, VolumeModel volume, VolumeCounts counts, DeviceFacts device,
                DeviceCameraProfile cam, LanguagePack lang, Set<String> interests, Draws draws, SavedImages images) {
            this.images = images;
            this.world = world;
            this.chronicle = chronicle;
            this.volume = volume;
            this.counts = counts;
            this.device = device;
            this.cam = cam;
            this.winterSubjects = Arrays.stream(lang.text("media.winterSubjects").split("\\|")).map(MediaSurface::slug)
                    .collect(Collectors.toSet());
            this.lang = lang;
            this.interests = interests;
            this.draws = draws;
            this.zone = chronicle.zone();
            this.phoneStart = chronicle.phoneStart();
            this.now = chronicle.now();
            this.availability = chronicle.availability();
            this.sleeps = chronicle.events().stream().filter(e -> e.kind() == EventKind.SLEEP).toList();
            this.home = world.places().stream().filter(p -> p.kind() == PlaceKind.HOME).findFirst()
                    .orElse(world.places().get(0));
            world.places().forEach(p -> placesById.put(p.id(), p));
            for (Trip trip : chronicle.trips()) {
                tripsById.put(trip.id(), trip);
                trip.places().forEach(p -> placesById.put(p.id(), p));
            }
            this.addedStream = draws.stream("media.added");
            this.shotFormat = DateTimeFormatter.ofPattern(lang.text("file.screenshot.pattern"), Locale.ROOT);
            this.downloadFallback = lang.text("file.download.fallback");
            this.selfOrigin = Origin.world(world.self().id());
        }

        MediaPlan build(List<ChosenPhoto> chosen, Map<String, String> pinned) {
            for (YearMonth m : volume.months()) {
                Instant start = Instant.ofEpochMilli(Math.max(m.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                        phoneStart.toEpochMilli()));
                Instant end = Instant.ofEpochMilli(Math.min(m.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                        now.toEpochMilli()));
                if (start.isBefore(end)) {
                    windows.put(m, new Instant[] {start, end});
                } else {
                    warnings.add(String.format(java.util.Locale.ROOT, "month %s lies outside the story: no media for it", m));
                }
            }
            int cameraTarget = 0;
            for (YearMonth m : windows.keySet()) {
                cameraTarget += volume.targetCamera(m);
            }
            Map<YearMonth, Integer> shotCap = new TreeMap<>();
            Map<YearMonth, Integer> savedTarget = new TreeMap<>();
            uncounted();
            for (YearMonth m : windows.keySet()) {
                shotCap.put(m, target(m, volume::targetScreenshots));
                savedTarget.put(m, target(m, volume::targetSaved));
            }

            placeChosen(chosen, cameraTarget, pinned);
            if (images != null) {
                saved(savedTarget);
            }
            screenshots(shotCap);
            downloads();
            markTrashed();
            enforceGalleryCap();

            items.sort(Comparator.comparing(MediaItem::taken).thenComparing(MediaItem::name));
            return new MediaPlan(items, warnings);
        }

        /**
         * The months of the phone before the first counted month and after the last get a window too: a gallery that
         * starts after the phone and stops before it is a tell.
         */
        private void uncounted() {
            YearMonth first = volume.months().get(0);
            YearMonth last = volume.months().get(volume.months().size() - 1);
            for (YearMonth m = YearMonth.from(phoneStart.atZone(zone)); !m.isAfter(YearMonth.from(now.atZone(zone)));
                    m = m.plusMonths(1)) {
                if (m.isBefore(first) || m.isAfter(last)) {
                    Instant start = maxInstant(m.atDay(1).atStartOfDay(zone).toInstant(), phoneStart);
                    Instant end = minInstant(m.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant(), now);
                    if (start.isBefore(end)) {
                        windows.put(m, new Instant[] {start, end});
                    }
                }
            }
        }

        /**
         * The count of a month of the phone: a counted month's own, and for an uncounted one that of the nearest counted
         * month, for the part of the month that the phone has [assumption].
         */
        private int target(YearMonth m, ToIntFunction<YearMonth> counted) {
            YearMonth first = volume.months().get(0);
            YearMonth last = volume.months().get(volume.months().size() - 1);
            YearMonth nearest = m.isBefore(first) ? first : m.isAfter(last) ? last : m;
            if (nearest.equals(m)) {
                return counted.applyAsInt(m);
            }
            Instant[] w = windows.get(m);
            double share = (double) Duration.between(w[0], w[1]).toMinutes() / (m.lengthOfMonth() * 24 * 60);
            return (int) Math.ceil(counted.applyAsInt(nearest) * Math.min(1, share));
        }

        // ---- chosen camera photos (ADR-379) -------------------------------------------------------------

        private void placeChosen(List<ChosenPhoto> chosen, int cameraTarget, Map<String, String> pinned) {
            for (String path : pinned.keySet()) {
                if (chosen.stream().noneMatch(c -> c.path().equals(path))) {
                    throw Pins.noChosenPhoto(path);
                }
            }
            RandomGenerator pinStream = draws.stream("media.chosen.pin");
            RandomGenerator r = draws.stream("media.chosen");
            List<ChosenPhoto> order = new ArrayList<>(chosen);
            Shuffle.inPlace(order, r);

            List<Event> primary = new ArrayList<>();
            List<Event> secondary = new ArrayList<>();
            Instant usageCutoff = now.minus(Duration.ofDays(USAGE_WINDOW_DAYS));
            for (Event e : chronicle.events()) {
                if (!e.end().isAfter(phoneStart) || !e.start().isBefore(now)) {
                    continue;
                }
                if (e.traces().contains(Trace.PHOTO)) {
                    primary.add(e);
                } else if (isPhotoFriendly(e) && (e.start().isBefore(usageCutoff)
                        || Duration.between(e.start(), e.end()).compareTo(USAGE_MAX_EVENT) > 0)) {
                    secondary.add(e);
                }
            }
            Shuffle.inPlace(primary, r);
            Shuffle.inPlace(secondary, r);

            int burstLimit = Math.max(2, (int) Math.round(1.0 + world.habits().activity().photoBurst() * 2.0));
            Map<String, Instant> lastOnEvent = new HashMap<>();
            Map<String, Integer> countOnEvent = new HashMap<>();
            // when the owner took the last photo placed on an event: only photos of one moment make a burst
            Map<String, Instant> takenOnEvent = new HashMap<>();

            int placed = 0;
            int dropped = 0;
            int outOfSeason = 0;
            for (ChosenPhoto photo : order) {
                String pin = pinned.get(photo.path());
                Placement p = null;
                if (placed < cameraTarget) {
                    // drawn for a pinned photo too, so that the other photos keep the draws they had
                    p = pickEvent(photo, primary, secondary, ofOneMoment(photo, lastOnEvent, takenOnEvent), countOnEvent,
                            burstLimit, r);
                }
                if (pin != null) {
                    p = onPinnedEvent(photo, pin, ofOneMoment(photo, lastOnEvent, takenOnEvent), countOnEvent, burstLimit,
                            pinStream);
                } else if (p == null) {
                    dropped++;
                    continue;
                }
                Event on = p.event();
                Instant until = minInstant(on.end(), now);
                WorldPlace there = placeOf(on);
                Named named = unused(withMillis(p.at(), r, until), maxInstant(on.start(), phoneStart), until,
                        t -> awake(t) && fits(photo.exposure(), there, t), t -> cam.fileName(t, on.zone()));
                if (named == null) {
                    if (pin != null) {
                        throw Pins.eventCannotHoldPhoto(photo.path(), pin);
                    }
                    dropped++;
                    continue;
                }
                if (seasonOf(LocalDate.ofInstant(named.at(), p.event().zone()), placeOf(p.event()).lat())
                        != seasonOf(LocalDate.ofInstant(photo.taken(), zone), home.lat())) {
                    outOfSeason++;
                }
                lastOnEvent.put(p.event().id(), named.at());
                takenOnEvent.put(p.event().id(), photo.taken());
                int count = countOnEvent.merge(p.event().id(), 1, Integer::sum);
                if (count >= burstLimit * 2) {
                    primary.remove(p.event());
                    secondary.remove(p.event());
                }

                Set<String> strip = new HashSet<>(photo.stripFields());
                strip.addAll(ALWAYS_STRIP);
                items.add(new MediaItem(MediaKind.CAMERA_CHOSEN, named.name(), named.at(), addedFor(named.at()),
                        photo.path(), null, 0, 0, true, cam.id(), null, null, strip, albumFor(p.event()),
                        photo.exposure(), Origin.event(p.event().id())));
                placed++;
            }
            if (dropped > 0) {
                warnings.add(String.format(java.util.Locale.ROOT, "%d chosen photos could not be placed within the story and are not used", dropped));
            }
            if (outOfSeason > 0) {
                warnings.add(String.format(java.util.Locale.ROOT, "%d chosen photos are placed outside their season: no event of it could host them",
                        outOfSeason));
            }
            if (placed < cameraTarget) {
                warnings.add(String.format(java.util.Locale.ROOT, "only %d chosen photos for camera volume %d: no fill photos are made",
                        placed, cameraTarget));
            }
        }

        private record Placement(Event event, Instant at) {}

        /**
         * The events where {@code photo} can follow the last photo seconds later: the owner took both within
         * {@link #ONE_MOMENT}. Photos taken further apart show other places, so they make no burst.
         */
        private static Map<String, Instant> ofOneMoment(ChosenPhoto photo, Map<String, Instant> lastOnEvent,
                Map<String, Instant> takenOnEvent) {
            Map<String, Instant> out = new HashMap<>(lastOnEvent);
            out.keySet().removeIf(id -> Duration.between(takenOnEvent.get(id), photo.taken()).abs().compareTo(ONE_MOMENT) > 0);
            return out;
        }

        /** The photo on the event the owner pinned it to, at a moment that is in the story, awake and fits its light. */
        private Placement onPinnedEvent(ChosenPhoto photo, String eventId, Map<String, Instant> lastOnEvent,
                Map<String, Integer> countOnEvent, int burstLimit, RandomGenerator r) {
            Event e = chronicle.event(eventId).orElseThrow(() -> Pins.noEventForPhoto(photo.path(), eventId));
            YearFrame.Season season = seasonOf(LocalDate.ofInstant(photo.taken(), zone), home.lat());
            LocalTime time = photo.taken().atZone(zone).toLocalTime().withNano(0);
            Placement p = findCandidate(List.of(e), season, time, 0, photo.exposure(), lastOnEvent, countOnEvent,
                    burstLimit, false, false, r);
            if (p == null) {
                throw Pins.eventCannotHoldPhoto(photo.path(), eventId);
            }
            return p;
        }

        private boolean isPhotoFriendly(Event e) {
            return e.kind() == EventKind.TRIP || e.kind() == EventKind.ACTIVITY || e.kind() == EventKind.MEETUP
                    || e.kind() == EventKind.BIRTHDAY || e.kind() == EventKind.SHOP_VISIT;
        }

        private Placement pickEvent(ChosenPhoto photo, List<Event> primary, List<Event> secondary,
                Map<String, Instant> lastOnEvent, Map<String, Integer> countOnEvent, int burstLimit, RandomGenerator r) {
            YearFrame.Season wantedSeason = seasonOf(LocalDate.ofInstant(photo.taken(), zone), home.lat());
            LocalTime wantedTime = photo.taken().atZone(zone).toLocalTime().withNano(0);
            Exposure exp = photo.exposure();

            // 1) Try to continue a burst on an already-used event of the matching season and fitting exposure
            Placement burst = findCandidate(primary, wantedSeason, wantedTime, 0, exp, lastOnEvent, countOnEvent, burstLimit, true, true, r);
            if (burst != null) {
                return burst;
            }
            // 2) Primary events matching season, then primary any season, then secondary matching season, then any; each
            //    first with the photo's time of day kept within CLOCK_LIMIT_SECONDS, then at any time of day
            for (List<Event> pool : List.of(primary, secondary)) {
                for (boolean season : new boolean[] {true, false}) {
                    for (long clock : new long[] {CLOCK_LIMIT_SECONDS, 0}) {
                        Placement p = findCandidate(pool, wantedSeason, wantedTime, clock, exp, lastOnEvent, countOnEvent,
                                burstLimit, season, false, r);
                        if (p != null) {
                            return p;
                        }
                    }
                }
            }
            return null;
        }

        private Placement findCandidate(List<Event> events, YearFrame.Season wantedSeason, LocalTime wantedTime,
                long clockLimitSeconds, Exposure exp, Map<String, Instant> lastOnEvent, Map<String, Integer> countOnEvent,
                int burstLimit, boolean requireSeason, boolean burstOnly, RandomGenerator r) {
            for (Event e : events) {
                int used = countOnEvent.getOrDefault(e.id(), 0);
                if (burstOnly && (!lastOnEvent.containsKey(e.id()) || used >= burstLimit)) {
                    continue;
                }
                if (!burstOnly && used >= burstLimit * 2) {
                    continue;
                }
                WorldPlace place = placeOf(e);
                Instant lo = maxInstant(e.start(), phoneStart);
                Instant hi = minInstant(e.end(), now);
                if (!lo.isBefore(hi)) {
                    continue;
                }
                if (requireSeason) {
                    YearFrame.Season s = seasonOf(LocalDate.ofInstant(lo, e.zone()), place.lat());
                    if (s != wantedSeason) {
                        continue;
                    }
                }
                Instant at = candidateInstant(e, lo, hi, place, wantedTime, exp, lastOnEvent.get(e.id()), burstOnly, r);
                if (at != null && (clockLimitSeconds == 0 || clockDistance(wantedTime, at, e.zone()) <= clockLimitSeconds)) {
                    return new Placement(e, at);
                }
            }
            return null;
        }

        private Instant candidateInstant(Event e, Instant lo, Instant hi, WorldPlace place, LocalTime wantedTime,
                Exposure exp, Instant lastAt, boolean burstOnly, RandomGenerator r) {
            if (lastAt != null) {
                double burstFactor = Math.max(0.5, world.habits().activity().photoBurst());
                int maxGap = Math.max(BURST_MIN_SECONDS + 1, (int) Math.round(BURST_MAX_SECONDS / burstFactor));
                Instant next = lastAt.plusSeconds(BURST_MIN_SECONDS + r.nextInt(maxGap - BURST_MIN_SECONDS + 1));
                if (!next.isBefore(lo) && next.isBefore(hi) && awake(next) && fits(exp, place, next)) {
                    return next;
                }
                if (burstOnly) {
                    return null;
                }
            }
            ZoneId ez = e.zone();
            LocalDate first = LocalDate.ofInstant(lo, ez);
            LocalDate last = LocalDate.ofInstant(hi.minusMillis(1), ez);
            long days = ChronoUnit.DAYS.between(first, last) + 1;

            // Try keeping the photo's original local time of day on a day inside the event
            for (int t = 0; t < Math.min(days, 5); t++) {
                LocalDate day = first.plusDays(r.nextLong(days));
                Instant at = day.atTime(wantedTime).atZone(ez).toInstant();
                if (!at.isBefore(lo) && at.isBefore(hi) && awake(at) && fits(exp, place, at)) {
                    return at;
                }
            }
            // For timed events (<= 6 h), sample points across the event span
            long spanSeconds = Duration.between(lo, hi).toSeconds();
            if (spanSeconds <= 6 * 3600) {
                for (int t = 0; t < 8; t++) {
                    Instant at = lo.plusSeconds(spanSeconds == 0 ? 0 : r.nextLong(spanSeconds));
                    if (awake(at) && fits(exp, place, at)) {
                        return at;
                    }
                }
                return null;
            }
            // For day-marking events (TRIP, BIRTHDAY), pick a candidate hour fitting the exposure's light class
            int[] hours = exp != null && exp.light() == Exposure.Light.DARK ? DARK_CANDIDATE_HOURS : DAY_CANDIDATE_HOURS;
            for (int h : hours) {
                LocalDate day = first.plusDays(r.nextLong(days));
                Instant at = day.atTime(h, r.nextInt(60), r.nextInt(60)).atZone(ez).toInstant();
                if (!at.isBefore(lo) && at.isBefore(hi) && awake(at) && fits(exp, place, at)) {
                    return at;
                }
            }
            return null;
        }

        /** Seconds between the clock times of {@code wanted} and {@code at}, the short way round midnight. */
        private static long clockDistance(LocalTime wanted, Instant at, ZoneId z) {
            long d = Math.abs(wanted.toSecondOfDay() - at.atZone(z).toLocalTime().toSecondOfDay());
            return Math.min(d, 86_400 - d);
        }

        private boolean fits(Exposure exp, WorldPlace place, Instant at) {
            return exp == null || exp.fitsSun(SunPosition.altitude(place.lat(), place.lon(), at));
        }

        private boolean awake(Instant at) {
            int lo = 0;
            int hi = sleeps.size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                Event sleep = sleeps.get(mid);
                if (at.isBefore(sleep.start())) {
                    hi = mid - 1;
                } else if (at.isAfter(sleep.end())) {
                    lo = mid + 1;
                } else {
                    return false;
                }
            }
            return true;
        }

        // ---- saved images (ADR-380: a picture of the list for each, named by its Open Images id) ----------

        private void saved(Map<YearMonth, Integer> targets) {
            RandomGenerator r = draws.stream("media.saved");
            List<String> subjects = subjectPool();
            Map<YearMonth, List<Event>> eventsByMonth = new TreeMap<>();
            for (Event e : chronicle.events()) {
                if (e.kind() == EventKind.TRIP || e.kind() == EventKind.ACTIVITY || e.kind() == EventKind.BIRTHDAY
                        || e.kind() == EventKind.MEETUP) {
                    if (!e.start().isBefore(phoneStart) && e.start().isBefore(now)) {
                        eventsByMonth.computeIfAbsent(YearMonth.from(e.start().atZone(zone)), k -> new ArrayList<>()).add(e);
                    }
                }
            }

            for (Map.Entry<YearMonth, Instant[]> entry : windows.entrySet()) {
                YearMonth m = entry.getKey();
                Instant[] w = entry.getValue();
                int target = targets.get(m);
                List<Event> monthEvents = eventsByMonth.getOrDefault(m, List.of());
                int placed = 0;

                // Tie up to a third of saved images to real events of the month (so trips, activities, birthdays drive media)
                int eventQuota = Math.min(monthEvents.size(), Math.max(1, target / 3));
                for (int i = 0; i < eventQuota && placed < target; i++) {
                    Event e = monthEvents.get(i);
                    Instant lo = maxInstant(e.start(), w[0]);
                    Instant hi = minInstant(e.end(), w[1]);
                    if (!lo.isBefore(hi)) {
                        continue;
                    }
                    Instant at = eventAwakeInstant(e, lo, hi, r);
                    if (at == null) {
                        continue;
                    }
                    WorldPlace place = placeOf(e);
                    String subject = subjectFor(e, subjects, r);
                    if (addSaved(at, e.zone(), place, subject, albumFor(e), Origin.event(e.id()), r)) {
                        placed++;
                    }
                }

                // Place the remainder via Bursts in free awake time of the month
                LocalDate first = LocalDate.ofInstant(w[0], zone);
                LocalDate last = LocalDate.ofInstant(w[1].minusMillis(1), zone);
                long days = ChronoUnit.DAYS.between(first, last) + 1;
                int remaining = target - placed;
                int guard = remaining * 12;
                while (placed < target && guard-- > 0) {
                    LocalDate day = first.plusDays(r.nextLong(days));
                    int want = Math.min(target - placed, 1 + r.nextInt(3));
                    List<Instant> times = Bursts.times(want, day, zone, world.habits().rhythm(), availability, r);
                    // one subject a burst: pictures of different places saved seconds apart are a tell
                    String subject = subjects.get(r.nextInt(subjects.size()));
                    for (Instant at : times) {
                        if (placed >= target) {
                            break;
                        }
                        if (!at.isBefore(w[0]) && at.isBefore(w[1]) && awake(at)) {
                            if (addSaved(at, zone, home, subject, "", selfOrigin, r)) {
                                placed++;
                            }
                        }
                    }
                }
            }
        }

        private List<String> subjectPool() {
            Set<String> pool = new LinkedHashSet<>();
            for (WorldPet pet : world.pets()) {
                pool.add(pet.kind().name().toLowerCase(Locale.ROOT));
            }
            for (String interest : new TreeSet<>(interests)) {
                String slug = slug(interest);
                if (!slug.isEmpty()) {
                    pool.add(slug);
                }
            }
            for (WorldPlace p : world.places()) {
                // nobody saves a picture of the doctor or the dentist [assumption]
                if (p.kind() != PlaceKind.DOCTOR && p.kind() != PlaceKind.DENTIST) {
                    pool.add(p.kind().name().toLowerCase(Locale.ROOT));
                }
            }
            return List.copyOf(pool);
        }

        private String subjectFor(Event e, List<String> pool, RandomGenerator r) {
            if (!pool.isEmpty() && r.nextBoolean()) {
                return pool.get(r.nextInt(pool.size()));
            }
            return e.kind().name().toLowerCase(Locale.ROOT);
        }

        /** False when the pool has no unused picture left: the plan then holds fewer saved images than it asked. */
        private boolean addSaved(Instant at, ZoneId in, WorldPlace place, String subject, String album, Origin origin,
                RandomGenerator r) {
            YearFrame.Season season = seasonOf(LocalDate.ofInstant(at, in), place.lat());
            // winter sport is saved in winter; any other time the picture is of something else
            while (season != YearFrame.Season.WINTER && winterSubjects.contains(subject)) {
                List<String> pool = subjectPool();
                subject = pool.get(r.nextInt(pool.size()));
            }
            double alt = SunPosition.altitude(place.lat(), place.lon(), at);
            Exposure.Light light = alt > Exposure.DAY_ALTITUDE_DEGREES ? Exposure.Light.DAYLIGHT
                    : alt < Exposure.NIGHT_ALTITUDE_DEGREES ? Exposure.Light.DARK : Exposure.Light.DIM;
            if (!images.knows(subject) && unmappedSubjects.add(subject)) {
                warnings.add("saved images: no class row for the subject '" + subject + "', so any picture serves it");
            }
            Optional<SavedImages.Picture> picked = images.pick(subject, usedPictures, r);
            if (picked.isEmpty()) {
                if (!poolUsedUp) {
                    poolUsedUp = true;
                    warnings.add("saved images: the pool of " + images.pictures().size()
                            + " pictures is used up, so the gallery holds fewer saved images than the plan asked");
                }
                return false;
            }
            String id = picked.get().id();
            // The file is not named by the picture's id: the list is public, so names from it would mark a decoy.
            String name;
            do {
                name = String.format(Locale.ROOT, "%016x", r.nextLong()) + ".jpg";
            } while (!names.add(name) || images.picture(name.substring(0, 16)).isPresent());
            usedPictures.add(id);
            String sourceId = "saved:" + season.name().toLowerCase(Locale.ROOT) + ":"
                    + light.name().toLowerCase(Locale.ROOT) + ":" + subject + ":" + id;
            items.add(new MediaItem(MediaKind.SAVED, name, at, addedFor(at), sourceId, null, 0, 0, false, null, null,
                    null, Set.of(), album, null, origin));
            return true;
        }

        private Instant eventAwakeInstant(Event e, Instant lo, Instant hi, RandomGenerator r) {
            long span = Duration.between(lo, hi).toSeconds();
            for (int t = 0; t < 12; t++) {
                Instant at = lo.plusSeconds(span == 0 ? 0 : r.nextLong(span)).plusMillis(r.nextInt(1000));
                if (!at.isBefore(lo) && at.isBefore(hi) && awake(at)) {
                    return at;
                }
            }
            return null;
        }

        // ---- screenshots (PRIV-002 pattern, device screen size) -----------------------------------------

        private void screenshots(Map<YearMonth, Integer> cap) {
            RandomGenerator r = draws.stream("media.shots");
            // 1) Boarding passes the evening before flights (70%)
            for (Trip trip : chronicle.trips()) {
                if (trip.mode() != TravelMode.PLANE
                        || draws.stream("media.boardingpass." + trip.id()).nextInt(100) >= BOARDING_PASS_PERCENT) {
                    continue;
                }
                LocalDate day = LocalDate.ofInstant(trip.from(), zone).minusDays(1);
                Instant at = day.atTime(19 + r.nextInt(4), r.nextInt(60), r.nextInt(60)).atZone(zone).toInstant()
                        .plusMillis(r.nextInt(1000));
                YearMonth month = YearMonth.from(day);
                if (!windows.containsKey(month) || cap.getOrDefault(month, 0) <= 0
                        || at.isBefore(phoneStart) || !at.isBefore(now) || !awake(at)) {
                    continue;
                }
                Named named = screenshot(at, phoneStart, now, zone);
                if (named == null) {
                    continue;
                }
                cap.merge(month, -1, Integer::sum);
                items.add(shot(named, "boardingpass:" + trip.id(), Origin.event(trip.id())));
            }
            // 2) Order and booking confirmations that carry Trace.SCREENSHOT
            for (Event e : chronicle.events()) {
                if (!e.traces().contains(Trace.SCREENSHOT)) {
                    continue;
                }
                Instant at = e.start().plusSeconds(5 + r.nextInt(86)).plusMillis(r.nextInt(1000));
                if (at.isBefore(phoneStart) || !at.isBefore(now) || !awake(at)) {
                    continue;
                }
                YearMonth month = YearMonth.from(at.atZone(zone));
                if (cap.getOrDefault(month, 0) <= 0) {
                    continue;
                }
                Named named = screenshot(at, maxInstant(e.start(), phoneStart), now, e.zone());
                if (named == null) {
                    continue;
                }
                cap.merge(month, -1, Integer::sum);
                items.add(shot(named, "confirmation:" + e.id(), Origin.event(e.id())));
            }
            // 3) Remaining monthly screenshots in free awake time via Bursts
            for (Map.Entry<YearMonth, Integer> e : cap.entrySet()) {
                int left = e.getValue();
                if (left <= 0) {
                    continue;
                }
                Instant[] w = windows.get(e.getKey());
                LocalDate first = LocalDate.ofInstant(w[0], zone);
                LocalDate last = LocalDate.ofInstant(w[1].minusMillis(1), zone);
                long days = ChronoUnit.DAYS.between(first, last) + 1;
                int guard = left * 12;
                while (left > 0 && guard-- > 0) {
                    LocalDate day = first.plusDays(r.nextLong(days));
                    List<Instant> times = Bursts.times(Math.min(left, 2), day, zone, world.habits().rhythm(), availability, r);
                    for (Instant at : times) {
                        if (left <= 0) {
                            break;
                        }
                        Named named = !at.isBefore(w[0]) && at.isBefore(w[1]) && awake(at) ? screenshot(at, w[0], w[1], zone) : null;
                        if (named != null) {
                            items.add(shot(named, "appstate:" + String.format(java.util.Locale.ROOT, "%016x", r.nextLong()), selfOrigin));
                            left--;
                        }
                    }
                }
            }
        }

        private MediaItem shot(Named named, String sourceId, Origin origin) {
            return new MediaItem(MediaKind.SCREENSHOT, named.name(), named.at(), addedFor(named.at()), sourceId, null,
                    device.screenWidth(), device.screenHeight(), false, null, null, null, Set.of(), "", null, origin);
        }

        // ---- downloads (Chromium fallback rule; no sender-named DOCUMENT and no COPY, ADR-336) ----------

        private void downloads() {
            RandomGenerator r = draws.stream("media.downloads");
            for (Event e : chronicle.events()) {
                double share = e.kind() == EventKind.BOOKING ? BOOKING_DOWNLOAD_SHARE
                        : e.kind() == EventKind.ORDER ? ORDER_DOWNLOAD_SHARE : 0.0;
                if (share <= 0.0 || r.nextDouble() >= share) {
                    continue;
                }
                Instant at = e.start().plusSeconds(10 + r.nextInt(111)).plusMillis(r.nextInt(1000));
                if (at.isBefore(phoneStart) || !at.isBefore(now) || !awake(at)) {
                    continue;
                }
                String name = unique(downloadFallback, ".pdf");
                items.add(new MediaItem(MediaKind.DOWNLOAD, name, at, addedFor(at), "download:" + e.id(), null,
                        0, 0, false, null, null, null, Set.of(), "", null, Origin.event(e.id())));
            }
        }

        // ---- trashed (a few recent items, last 30 days) -------------------------------------------------

        private void markTrashed() {
            RandomGenerator r = draws.stream("media.trashed");
            Instant cutoff = now.minus(Duration.ofDays(TRASH_RETENTION_DAYS));
            List<Integer> recent = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                MediaItem it = items.get(i);
                if ((it.kind() == MediaKind.SAVED || it.kind() == MediaKind.SCREENSHOT)
                        && !it.taken().isBefore(cutoff)) {
                    recent.add(i);
                }
            }
            if (recent.isEmpty()) {
                return;
            }
            Shuffle.inPlace(recent, r);
            int count = Math.min(recent.size(), 1 + r.nextInt(3));
            for (int k = 0; k < count; k++) {
                int idx = recent.get(k);
                MediaItem it = items.get(idx);
                items.set(idx, new MediaItem(MediaKind.TRASHED, it.name(), it.taken(), it.added(), it.sourceId(),
                        it.copyOf(), it.width(), it.height(), it.exif(), it.profileId(), it.lat(), it.lon(),
                        it.stripFields(), it.album(), it.exposure(), it.origin()));
            }
        }

        // ---- 2 GB gallery cap ---------------------------------------------------------------------------

        private void enforceGalleryCap() {
            long totalItems = 0;
            long totalBytes = 0;
            for (MonthCount mc : counts.months()) {
                totalItems += mc.camera() + mc.screenshots() + mc.saved();
                totalBytes += mc.bytes();
            }
            if (totalItems <= 0 || totalBytes <= 0) {
                return;
            }
            long bytesPerItem = Math.max(1L, totalBytes / totalItems);
            long maxItems = GALLERY_CAP_BYTES / bytesPerItem;
            if (items.size() <= maxItems) {
                return;
            }
            int before = items.size();
            List<MediaKind> dropOrder = List.of(MediaKind.TRASHED, MediaKind.SAVED, MediaKind.SCREENSHOT,
                    MediaKind.DOWNLOAD, MediaKind.CAMERA_CHOSEN);
            for (MediaKind kind : dropOrder) {
                if (items.size() <= maxItems) {
                    break;
                }
                List<MediaItem> keep = new ArrayList<>(items.size());
                int excess = (int) (items.size() - maxItems);
                for (MediaItem it : items) {
                    if (excess > 0 && it.kind() == kind) {
                        excess--;
                    } else {
                        keep.add(it);
                    }
                }
                items.clear();
                items.addAll(keep);
            }
            warnings.add(String.format(java.util.Locale.ROOT, "gallery trimmed from %d to %d items to stay under 2 GB", before, items.size()));
        }

        // ---- helpers ------------------------------------------------------------------------------------

        private record Named(Instant at, String name) {}

        private WorldPlace placeOf(Event e) {
            if (!e.placeId().isEmpty()) {
                WorldPlace wp = placesById.get(e.placeId());
                if (wp != null) {
                    return wp;
                }
            }
            Trip trip = tripsById.get(e.id());
            if (trip != null && !trip.places().isEmpty()) {
                return trip.places().get(0);
            }
            return home;
        }

        private String albumFor(Event e) {
            Trip trip = tripsById.get(e.id());
            if (trip != null && !trip.places().isEmpty()) {
                return trip.places().get(0).name();
            }
            return "";
        }

        private static YearFrame.Season seasonOf(LocalDate d, double latitude) {
            int north = d.getMonthValue() % 12 / 3;
            return YearFrame.Season.values()[latitude < 0 ? (north + 2) % 4 : north];
        }

        private static Instant maxInstant(Instant a, Instant b) {
            return a.isAfter(b) ? a : b;
        }

        private static Instant minInstant(Instant a, Instant b) {
            return a.isBefore(b) ? a : b;
        }

        private Instant withMillis(Instant at, RandomGenerator r, Instant limit) {
            Instant moved = at.truncatedTo(ChronoUnit.SECONDS).plusMillis(1 + r.nextInt(999));
            return moved.isBefore(limit) ? moved : at;
        }

        /**
         * The name {@code pattern} gives at {@code at}, or at the nearest second to either side whose name is free, within
         * {@code [lo, hi)} and where {@code may} allows; null where there is none, and the item is then left out.
         */
        private Named unused(Instant at, Instant lo, Instant hi, Predicate<Instant> may, Function<Instant, String> pattern) {
            for (long seconds = 0; seconds <= NAME_SEARCH_SECONDS; seconds++) {
                for (Instant t : seconds == 0 ? List.of(at) : List.of(at.plusSeconds(seconds), at.minusSeconds(seconds))) {
                    if (!t.isBefore(lo) && t.isBefore(hi) && may.test(t)) {
                        String name = pattern.apply(t);
                        if (names.add(name)) {
                            return new Named(t, name);
                        }
                    }
                }
            }
            return null;
        }

        private Named screenshot(Instant at, Instant lo, Instant hi, ZoneId in) {
            return unused(at, lo, hi, this::awake, shotFormat.withZone(in)::format);
        }

        /**
         * A file is added to the gallery a few seconds after it was taken or saved {@code [assumption]}, one older than the
         * phone after the phone was set up; never after now, and never on an exact minute (G-CLOCK).
         */
        private Instant addedFor(Instant taken) {
            Instant from = maxInstant(taken, phoneStart);
            Instant added = from.plusMillis(ADDED_AFTER_LEAST_MILLIS + addedStream.nextInt(ADDED_AFTER_SPREAD_MILLIS));
            if (added.isAfter(now)) {
                added = from.plusMillis(addedStream.nextLong(Math.max(1, Duration.between(from, now).toMillis())));
            }
            return added.getNano() == 0 && added.getEpochSecond() % 60 == 0 && added.isBefore(now) ? added.plusMillis(1) : added;
        }

        /** {@code base.ext}, then {@code base (1).ext}, {@code base (2).ext} as Chromium names repeated downloads. */
        private String unique(String base, String extension) {
            String name = base + extension;
            for (int n = 1; !names.add(name); n++) {
                name = base + " (" + n + ")" + extension;
            }
            return name;
        }
    }
}
