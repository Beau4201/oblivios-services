// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.SplittableRandom;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PopulationRule;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;

/**
 * {@code N-CALLSHAPE}: over the personas of {@value #YOUNGEST} to {@value #OLDEST}, the share of missed calls or the
 * lengths of the answered ones differ from those of the held-out half of the Copenhagen users by more than two random
 * halves of those users differ in 95 percent of {@value #HALVES} splits (ADR-342; generation design). The lengths are
 * compared by the largest distance between the two cumulative shares. The held-out half is read by this rule only: the
 * calls are drawn from the other half.
 */
public final class NCallShape implements PopulationRule {
    static final int YOUNGEST = 18;
    static final int OLDEST = 29;
    static final int MIN_PLANS = 3;
    static final int MIN_CALLS = 500;
    static final int HALVES = 200;
    private static final String HELD_OUT = "/org/oblivios/decoy/content/data/check/callshape-heldout.properties";
    /** The seconds at which the shares are compared, a tenth of a power of ten apart. */
    private static final int[] AT = java.util.stream.IntStream.rangeClosed(0, 37)
            .map(i -> (int) Math.round(Math.pow(10, i / 10.0))).distinct().toArray();

    private record User(double calls, double missed, double answered, double[] upTo) {}

    private record Shape(double missed, double[] upTo) {}

    @Override
    public String id() {
        return "N-CALLSHAPE";
    }

    @Override
    public void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out) {
        List<Call> calls = new ArrayList<>();
        int young = 0;
        for (int i = 0; i < plans.size(); i++) {
            List<Call> log = plans.get(i).people().calls();
            if (log.isEmpty()) {
                continue;
            }
            int age = log.get(log.size() - 1).at().atZone(ZoneOffset.UTC).getYear() - personas.get(i).birthYear();
            if (age >= YOUNGEST && age <= OLDEST) {
                calls.addAll(log);
                young++;
            }
        }
        if (young < MIN_PLANS || calls.size() < MIN_CALLS) {
            return;
        }
        int[] seconds = calls.stream().mapToInt(Call::durationSeconds).filter(s -> s > 0).sorted().toArray();
        double[] upTo = new double[AT.length];
        for (int k = 0, i = 0; k < AT.length; k++) {
            while (i < seconds.length && seconds[i] <= AT[k]) {
                i++;
            }
            upTo[k] = seconds.length == 0 ? 0 : (double) i / seconds.length;
        }
        double missed = (double) calls.stream().filter(c -> c.type() == CallType.MISSED).count() / calls.size();
        List<User> held = heldOut();
        Shape real = pooled(held);
        double[] missedApart = new double[HALVES];
        double[] lengthsApart = new double[HALVES];
        SplittableRandom r = new SplittableRandom(HALVES);
        for (int h = 0; h < HALVES; h++) {
            List<User> mixed = new ArrayList<>(held);
            for (int i = mixed.size() - 1; i > 0; i--) {
                java.util.Collections.swap(mixed, i, r.nextInt(i + 1));
            }
            Shape one = pooled(mixed.subList(0, mixed.size() / 2));
            Shape other = pooled(mixed.subList(mixed.size() / 2, mixed.size()));
            missedApart[h] = Math.abs(one.missed() - other.missed());
            lengthsApart[h] = apart(one.upTo(), other.upTo());
        }
        judge("the share of missed calls", Math.abs(missed - real.missed()), CallStats.percentile(missedApart, 0.95), out);
        judge("the lengths of the calls", apart(upTo, real.upTo()), CallStats.percentile(lengthsApart, 0.95), out);
    }

    private void judge(String what, double found, double limit, List<Violation> out) {
        if (found > limit) {
            out.add(new Violation(id(), String.format(Locale.ROOT,
                    "%s of the young personas differ by %.3f from the held-out users, whose halves differ by %.3f", what, found,
                    limit)));
        }
    }

    private static double apart(double[] a, double[] b) {
        double most = 0;
        for (int i = 0; i < a.length; i++) {
            most = Math.max(most, Math.abs(a[i] - b[i]));
        }
        return most;
    }

    private static Shape pooled(List<User> users) {
        double calls = users.stream().mapToDouble(User::calls).sum();
        double missed = users.stream().mapToDouble(u -> u.calls() * u.missed()).sum() / calls;
        double answered = users.stream().mapToDouble(User::answered).sum();
        double[] upTo = new double[AT.length];
        for (User u : users) {
            for (int k = 0; k < upTo.length; k++) {
                upTo[k] += u.answered() * u.upTo()[k] / answered;
            }
        }
        return new Shape(missed, upTo);
    }

    private static List<User> heldOut() {
        Properties p = new Properties();
        try (InputStream in = NCallShape.class.getResourceAsStream(HELD_OUT)) {
            if (in == null) {
                throw new IllegalStateException("the held-out calls are missing: " + HELD_OUT);
            }
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<User> users = new ArrayList<>();
        for (int i = 0; i < Integer.parseInt(p.getProperty("users")); i++) {
            String key = "user." + i + ".";
            double calls = Double.parseDouble(p.getProperty(key + "calls"));
            double missed = Double.parseDouble(p.getProperty(key + "share.missed"));
            double zero = Double.parseDouble(p.getProperty(key + "share.zero"));
            String quantiles = p.getProperty(key + "seconds.quantiles");
            if (quantiles == null) {
                // a user of whom no call was answered has no lengths
                users.add(new User(calls, missed, 0, new double[AT.length]));
                continue;
            }
            int[] q = Arrays.stream(quantiles.split(",")).mapToInt(Integer::parseInt).toArray();
            double[] upTo = new double[AT.length];
            for (int k = 0; k < upTo.length; k++) {
                upTo[k] = below(q, AT[k]);
            }
            users.add(new User(calls, missed, calls * (1 - missed - zero), upTo));
        }
        return users;
    }

    /** The share of a user's lengths up to {@code seconds}, read between the quantiles. */
    private static double below(int[] q, int seconds) {
        if (seconds < q[0]) {
            return 0;
        }
        int k = q.length - 1;
        while (q[k] > seconds) {
            k--;
        }
        if (k == q.length - 1) {
            return 1;
        }
        return (k + (double) (seconds - q[k]) / (q[k + 1] - q[k])) / (q.length - 1);
    }
}
