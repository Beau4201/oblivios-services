// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * The shape of real calls, read from {@code spreads/callshape.properties}: the share of each hour of the day, the share
 * of calls that were missed and of those that lasted 0 seconds, and every twentieth quantile of the seconds of the
 * others.
 */
public final class CallShape {
    private static volatile CallShape loaded;

    private final List<Double> hourShares;
    private final double shareMissed;
    private final double shareZero;
    private final List<Integer> secondsQuantiles;
    private final String version;

    private CallShape(Properties p) {
        List<Double> shares = new ArrayList<>();
        for (String share : p.getProperty("hour.shares", "").split(",")) {
            shares.add(Double.parseDouble(share));
        }
        List<Integer> quantiles = new ArrayList<>();
        for (String seconds : p.getProperty("seconds.quantiles", "").split(",")) {
            quantiles.add(Integer.parseInt(seconds));
        }
        if (shares.size() != 24 || quantiles.size() != 21 || p.getProperty("version") == null) {
            throw new IllegalStateException("spreads/callshape: not 24 hour shares, 21 quantiles and a version");
        }
        hourShares = List.copyOf(shares);
        shareMissed = Double.parseDouble(p.getProperty("share.missed"));
        shareZero = Double.parseDouble(p.getProperty("share.zero"));
        secondsQuantiles = List.copyOf(quantiles);
        version = p.getProperty("version");
    }

    public static CallShape load() {
        CallShape found = loaded;
        if (found == null) {
            found = read();
            loaded = found;
        }
        return found;
    }

    private static CallShape read() {
        Properties p = new Properties();
        try (Reader in = Tables.open("spreads/callshape.properties")) {
            p.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new CallShape(p);
    }

    /** The share of each hour from midnight. */
    public List<Double> hourShares() {
        return hourShares;
    }

    public double shareMissed() {
        return shareMissed;
    }

    public double shareZero() {
        return shareZero;
    }

    /** The seconds of the answered calls at 0, 5, 10 and so on up to 100 percent. */
    public List<Integer> secondsQuantiles() {
        return secondsQuantiles;
    }

    public String version() {
        return version;
    }
}
