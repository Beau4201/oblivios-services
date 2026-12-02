// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.surface.Call;

/**
 * {@code C-VOLUME}: the minutes called a month leave the range {@code calls.minutes.perMonth} of the spreads, over a
 * log of {@value #MIN_DAYS} days or more.
 * shortcut: only the calls are judged; the range of the message volume has no source yet (decoy-messenger-history.md),
 * upgrade when one is read.
 */
public final class CVolume implements ExaminerRule {
    static final int MIN_DAYS = 60;

    @Override
    public String id() {
        return "C-VOLUME";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        List<Call> calls = v.people().calls();
        Instant first = calls.stream().map(Call::at).min(Instant::compareTo).orElse(now);
        long days = Duration.between(first, now).toDays();
        if (days < MIN_DAYS) {
            return;
        }
        double minutes = calls.stream().mapToLong(Call::durationSeconds).sum() / 60.0 / (days / 30.0);
        Spreads spreads = Spreads.load(pack.code());
        double low = spreads.value("calls.minutes.perMonth.low");
        double high = spreads.value("calls.minutes.perMonth.high");
        if (minutes < low || minutes > high) {
            out.add(new Violation(id(), String.format(Locale.ROOT, "%.1f minutes called a month, outside %.0f to %.0f", minutes, low,
                    high)));
        }
    }
}
