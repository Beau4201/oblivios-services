// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.story;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;

/**
 * How many photos per month and category the decoy shows: the owner's counted volume times a factor of 0.85 to
 * 1.15, or the defaults of a typical used phone where the counts are too thin to follow (a warning says so). One
 * factor on every month and category keeps the planned bytes under {@link #GALLERY_CAP_BYTES}.
 */
public final class VolumeModel {
    private static final int MIN_MONTHS = 6;
    private static final int MIN_CAMERA_TOTAL = 200;
    private static final int DEFAULT_MONTHS = 24;
    /** The pool of gated saved images holds about 1,800 (content sources, 2026-12-06): a default decoy takes a small share. */
    private static final int DEFAULT_SAVED_PER_MONTH = 4;
    private static final double MONTH_SPREAD = 0.5;
    /** The size the decoy gallery may reach (owner, 2026-11-25, ADR-318 (5)); the media surface trims to the same bound. */
    public static final long GALLERY_CAP_BYTES = 2_000_000_000L;
    // shortcut: assumed file sizes of a 12 MP phone JPEG, a PNG screenshot and a saved web image [assumption], replace them
    // with the measured camera samples when the owner's photos arrive (plan Task 5, step 5). Used only without the owner's bytes.
    private static final long BYTES_CAMERA = 3_500_000L;
    private static final long BYTES_SCREENSHOT = 600_000L;
    private static final long BYTES_SAVED = 250_000L;

    private final Map<YearMonth, int[]> targets;
    private final List<String> warnings;
    private final double scale;
    private final long plannedBytes;

    private VolumeModel(Map<YearMonth, int[]> targets, List<String> warnings, double scale, long plannedBytes) {
        this.targets = targets;
        this.warnings = List.copyOf(warnings);
        this.scale = scale;
        this.plannedBytes = plannedBytes;
    }

    /** The factor the targets were scaled by to stay under the cap; 1 when the gallery was small enough. */
    public double scale() {
        return scale;
    }

    /** The bytes of the planned files, by the owner's average size per item or the assumed sizes. */
    public long plannedBytes() {
        return plannedBytes;
    }

    /** Deterministic convenience form with a fixed seed; the planner passes its own seed to the two-argument form. */
    public static VolumeModel fromCounts(VolumeCounts c) {
        return fromCounts(c, Draws.of(Seed.of(0, 0)));
    }

    public static VolumeModel fromCounts(VolumeCounts c, Draws seed) {
        return fromCounts(c, seed, null);
    }

    /** {@code endIfEmpty} is the month the story ends in when no month was counted; the clock is never read here. */
    public static VolumeModel fromCounts(VolumeCounts c, Draws seed, YearMonth endIfEmpty) {
        List<String> warnings = new ArrayList<>();
        List<MonthCount> counted = new ArrayList<>(c.months());
        counted.sort(Comparator.comparing(MonthCount::month));
        if (counted.isEmpty() && endIfEmpty == null) {
            throw new IllegalArgumentException("no counted month: name the month the story ends in");
        }
        YearMonth end = counted.isEmpty() ? endIfEmpty : counted.get(counted.size() - 1).month();
        RandomGenerator r = seed.stream("volume");

        boolean thin = counted.size() < MIN_MONTHS;
        if (counted.isEmpty()) {
            warnings.add("no media counts: the defaults of a typical used phone are used");
        } else if (thin) {
            warnings.add("fewer than " + MIN_MONTHS + " months of counts: the defaults of a typical used phone are used");
        }

        List<YearMonth> axis = new ArrayList<>();
        if (thin) {
            for (int i = DEFAULT_MONTHS - 1; i >= 0; i--) {
                axis.add(end.minusMonths(i));
            }
        } else {
            counted.forEach(m -> axis.add(m.month()));
        }

        long cameraTotal = counted.stream().mapToLong(MonthCount::camera).sum();
        long shotsTotal = counted.stream().mapToLong(MonthCount::screenshots).sum();
        long savedTotal = counted.stream().mapToLong(MonthCount::saved).sum();
        boolean defCamera = thin || cameraTotal < MIN_CAMERA_TOTAL;
        boolean defShots = thin || shotsTotal == 0;
        boolean defSaved = thin || savedTotal == 0;
        if (!thin && defCamera) {
            warnings.add("camera counts total " + cameraTotal + ", below " + MIN_CAMERA_TOTAL + ": the camera default is used");
        }
        if (!thin && defShots) {
            warnings.add("no screenshots counted: the screenshot default is used");
        }
        if (!thin && defSaved) {
            warnings.add("no saved images counted: the saved-image default is used");
        }

        RandomGenerator d = seed.stream("volume-default");
        double phase = d.nextDouble() * 2 * Math.PI;
        Map<YearMonth, MonthCount> byMonth = new TreeMap<>();
        counted.forEach(m -> byMonth.put(m.month(), m));

        Map<YearMonth, int[]> out = new TreeMap<>();
        for (int i = 0; i < axis.size(); i++) {
            YearMonth m = axis.get(i);
            MonthCount mc = byMonth.get(m);
            // busy and quiet months around the wave, of mean 1: a flat count a month is a tell [assumption]
            double season = (1 + 0.4 * Math.sin(2 * Math.PI * i / 12.0 + phase))
                    * Math.exp(MONTH_SPREAD * d.nextGaussian() - MONTH_SPREAD * MONTH_SPREAD / 2);
            int camera = defCamera ? (int) Math.round(70 * season) : target(mc.camera(), r);
            int shots = defShots ? (int) Math.round(14 * season) : target(mc.screenshots(), r);
            int saved = defSaved ? (int) Math.round(DEFAULT_SAVED_PER_MONTH * season) : target(mc.saved(), r);
            out.put(m, new int[] {camera, shots, saved});
        }

        // The gallery cap (ADR-318 (5)). The size of a camera photo is the owner's: the counted bytes less the assumed small
        // categories, over the camera photos; without usable counts it is the assumed size.
        final long camPer = cameraSize(counted, thin);
        long planned = plannedBytes(out, camPer);
        double scale = 1.0;
        if (planned > GALLERY_CAP_BYTES) {
            // Only the camera target is scaled: it is the ceiling on the owner's chosen photos that the surface places (there is no
            // fill, ADR-379), and by far the largest files. Screenshots and saved images are real items of small size and keep their
            // counts (the saved default of 4 a month is the owner's, 2026-12-06).
            // shortcut: their bytes are not scaled, add their share to the factor if a count of them ever nears the cap
            long cameraBytes = out.values().stream().mapToLong(t -> t[0] * camPer).sum();
            scale = Math.max(0.0, (double) (GALLERY_CAP_BYTES - (planned - cameraBytes)) / cameraBytes);
            for (int[] t : out.values()) {
                t[0] = (int) Math.floor(t[0] * scale);
            }
            warnings.add(String.format(java.util.Locale.ROOT, "camera volume scaled to %d%% to keep the gallery under 2 GB",
                    Math.round(scale * 100)));
        }
        return new VolumeModel(out, warnings, scale, plannedBytes(out, camPer));
    }

    private static long cameraSize(List<MonthCount> counted, boolean thin) {
        long ownerCamera = counted.stream().mapToLong(MonthCount::camera).sum();
        long ownerItems = counted.stream().mapToLong(x -> (long) x.camera() + x.screenshots() + x.saved()).sum();
        long ownerBytes = counted.stream().mapToLong(MonthCount::bytes).sum();
        if (thin || ownerCamera <= 0 || ownerItems <= 0 || ownerBytes <= 0) {
            return BYTES_CAMERA;
        }
        long rest = counted.stream().mapToLong(x -> x.screenshots() * BYTES_SCREENSHOT + x.saved() * BYTES_SAVED).sum();
        // the owner's average over every item, or what is left for the camera photos once the small files are taken: the larger
        return Math.max(Math.max(1L, ownerBytes / ownerItems), ownerBytes > rest ? (ownerBytes - rest) / ownerCamera : 0L);
    }

    /** Bytes of the planned files: the camera photos at {@code cameraPer} each, the other categories at their assumed sizes. */
    private static long plannedBytes(Map<YearMonth, int[]> targets, long cameraPer) {
        long sum = 0;
        for (int[] t : targets.values()) {
            sum += t[0] * cameraPer + t[1] * BYTES_SCREENSHOT + t[2] * BYTES_SAVED;
        }
        return sum;
    }

    private static int target(int counted, RandomGenerator r) {
        double factor = 0.85 + 0.30 * r.nextDouble();
        return (int) Math.round(counted * factor);
    }

    public List<YearMonth> months() {
        return List.copyOf(targets.keySet());
    }

    public int targetCamera(YearMonth m) {
        int[] t = targets.get(m);
        return t == null ? 0 : t[0];
    }

    public int targetScreenshots(YearMonth m) {
        int[] t = targets.get(m);
        return t == null ? 0 : t[1];
    }

    public int targetSaved(YearMonth m) {
        int[] t = targets.get(m);
        return t == null ? 0 : t[2];
    }

    public List<String> warnings() {
        return warnings;
    }
}
