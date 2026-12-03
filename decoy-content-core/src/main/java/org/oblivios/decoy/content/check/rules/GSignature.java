// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PopulationRule;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.surface.Alarm;
import org.oblivios.decoy.content.surface.BluetoothPair;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.MailMessage;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.NotificationRecord;
import org.oblivios.decoy.content.surface.Visit;

/**
 * {@code G-SIGNATURE}: a value of a kind of text that more plans share than that kind can explain, which marks a decoy as
 * made by this generator. The kinds are the sets of visited sites and of number prefixes (each as one value), notes,
 * calendar titles, alarm labels, subjects and bodies of mail from no sender of the country, Bluetooth names and notification titles. Contact labels and
 * saved network names are not kinds yet (their threshold needs the frequency of a value in its source). A value counts when it is in more than {@code signature.<kind>.max} percent of the plans of
 * the spreads of the persona's country and in at least {@value #MIN_PLANS} plans, so a chance repeat among few plans is no
 * report: the rule is weak under about 300 plans, which is its own limit. A value that every real phone shows is no
 * signature: the notification strings of the image and the name of a public holiday on its day. Judged only over
 * {@value #MIN_PLANS} plans or more. File names are not a kind until the media view is one (Task 17); conversation text is
 * {@code S-OVERLAP}'s.
 */
public final class GSignature implements PopulationRule {
    static final int MIN_PLANS = 3;
    /** The country code and the start of the national number, as {@code +316257}. */
    static final int PREFIX = 7;

    /** A kind reads the values of one plan; it is given the persona of the plan, whose language names the real values. */
    private final Map<String, BiFunction<PhoneViews, Persona, Set<String>>> kinds = new LinkedHashMap<>();

    public GSignature() {
        kinds.put("sites", (v, p) -> one(new TreeSet<>(v.browser().history().stream().map(Visit::domain).toList())));
        kinds.put("notes", (v, p) -> new HashSet<>(v.calendar().notes().stream().map(Note::text).toList()));
        // the name of a public holiday on its day is the calendar of the country: every real phone with it shows the name
        kinds.put("titles", (v, p) -> {
            CountryPack pack = Checks.packOf(p);
            LanguagePack names = LanguagePack.forService(pack, p.languages().get(0));
            Set<String> out = new HashSet<>();
            v.calendar().events().stream().filter(e -> !holiday(pack, names, e)).forEach(e -> out.add(e.title()));
            return out;
        });
        kinds.put("alarms", (v, p) -> new HashSet<>(v.calendar().alarms().stream().map(Alarm::label).filter(l -> !l.isBlank()).toList()));
        // a real company sends every customer the same mail (owner, 2026-12-03): only mail of no sender of the country counts
        kinds.put("mail", (v, p) -> {
            CountryPack pack = Checks.packOf(p);
            Set<String> senders = Arrays.stream(SenderKind.values()).flatMap(k -> pack.senders(k).stream()).map(Sender::name)
                    .collect(Collectors.toSet());
            Set<String> out = new HashSet<>();
            v.mail().messages().stream().filter(m -> !senders.contains(m.from())).forEach(m -> add(out, m));
            return out;
        });
        kinds.put("prefixes", (v, p) -> one(new TreeSet<>(v.people().savedNumbers().stream()
                .filter(n -> n != null && n.length() >= PREFIX).map(n -> n.substring(0, PREFIX)).toList())));
        // not yet a kind: contact labels (names of the read lists, each as common as its name) and saved network names (venues
        // of the persona's city); a threshold for either needs the frequency of a value in its source, which is not derived yet
        kinds.put("bluetooth", (v, p) -> new HashSet<>(v.network().bluetooth().stream().map(BluetoothPair::name).toList()));
        // the strings of the apps are the image's: every real phone with the app shows them
        kinds.put("notifications", (v, p) -> new HashSet<>(v.traces().notifications().stream().map(NotificationRecord::title)
                .filter(t -> !platform(v.facts(), t)).toList()));
    }

    @Override
    public String id() {
        return "G-SIGNATURE";
    }

    /** The kinds judged, as the keys {@code signature.<kind>.max} of the spreads name them. */
    public java.util.Set<String> kinds() {
        return kinds.keySet();
    }

    @Override
    public void check(List<PhoneViews> plans, List<Persona> personas, List<Violation> out) {
        if (plans.size() < MIN_PLANS) {
            return;
        }
        Spreads spreads = DataSet.of(Checks.packOf(personas.get(0)).code()).spreads();
        kinds.forEach((kind, values) -> {
            double max = spreads.value("signature." + kind + ".max");
            Map<String, Integer> plansWith = new LinkedHashMap<>();
            for (int i = 0; i < plans.size(); i++) {
                values.apply(plans.get(i), personas.get(i)).forEach(value -> plansWith.merge(value, 1, Integer::sum));
            }
            plansWith.forEach((value, n) -> {
                if (n >= MIN_PLANS && 100.0 * n > max * plans.size()) {
                    out.add(new Violation(id(), kind + " '" + value + "' in " + n + " of " + plans.size() + " plans, over "
                            + max + " percent"));
                }
            });
        });
    }

    private static void add(Set<String> into, MailMessage m) {
        into.add(m.subject());
        into.add(m.body());
    }

    /** An all-day entry is stored at midnight UTC of its day, so its day is read there, whatever the zone of the persona. */
    private static boolean holiday(CountryPack pack, LanguagePack names, CalEvent e) {
        return e.allDay() && pack.holidayKey(e.start().atOffset(ZoneOffset.UTC).toLocalDate()).filter(names::has).map(names::text)
                .filter(e.title()::equals).isPresent();
    }

    private static boolean platform(DeviceFacts facts, String title) {
        return facts.notificationStrings().values().stream().anyMatch(s -> s.contains(title));
    }

    /** A whole set as one value, its members joined by a comma and a space; an empty set is no value. */
    private static Set<String> one(TreeSet<String> set) {
        return set.isEmpty() ? Set.of() : Set.of(String.join(", ", set));
    }
}
