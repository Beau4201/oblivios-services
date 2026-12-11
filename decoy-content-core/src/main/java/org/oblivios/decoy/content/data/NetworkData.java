// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.story.PlaceKind;

/**
 * The names of Wi-Fi networks and the accessories of a country, read from {@code network/<CC>.properties}. Every key
 * stands under a {@code # source:} line; what no source gives is marked {@code [assumption]} there, and a name that no
 * source gave is absent, so the plan has none (ADR-336). A form has {@code #} for one decimal digit, {@code ^} for one
 * upper-case hexadecimal digit and {@code {slot}} for a word of the persona or the place. Keys:
 * {@code ssid.operator.<name>} (forms of the default name of the operator's router, split by {@code |}),
 * {@code ssid.operator.weight.<name>} (how many such networks were counted), {@code ssid.venue.<KIND>} (forms with a
 * weight, {@code form:weight}), {@code ssid.venue.saved.percent}, {@code ssid.renamed.forms} and
 * {@code ssid.renamed.percent} (the names a household gives its own router), {@code accessory.<KIND>} (products,
 * {@code name:prefix:class:released}). A country without the file has none of them.
 */
public final class NetworkData {
    private static final String SOURCE = "# source: ";
    private static final Map<String, NetworkData> LOADED = new ConcurrentHashMap<>();
    private static final NetworkData NONE = new NetworkData("-", new StringReader(
            "# source: none\n# licence: none\n# version: none\n"));

    /**
     * A paired accessory product: its name, one Bluetooth prefix of its maker (six hex digits), its device class and the
     * first day it was sold, before which nobody has one paired.
     */
    public record Accessory(String name, String prefix, int deviceClass, java.time.LocalDate released) {}

    private final String country;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final String version;

    private NetworkData(String country, Reader reader) {
        this.country = country;
        try (BufferedReader in = new BufferedReader(reader)) {
            String header = null;
            for (String start : List.of(SOURCE, "# licence: ", "# version: ")) {
                String line = in.readLine();
                if (line == null || !line.startsWith(start)) {
                    throw broken("the line '" + start + "...' is missing");
                }
                header = line.substring(start.length());
            }
            version = header;
            String source = null;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.startsWith(SOURCE)) {
                    source = line.substring(SOURCE.length()).trim();
                } else if (!line.startsWith("#") && !line.isBlank()) {
                    int at = line.indexOf('=');
                    if (at < 1) {
                        throw broken("not a key and a value: '" + line + "'");
                    }
                    String key = line.substring(0, at);
                    if (source == null || source.isEmpty()) {
                        throw broken("the key " + key + " has no source");
                    }
                    if (values.put(key, line.substring(at + 1)) != null) {
                        throw broken("the key " + key + " twice");
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private IllegalStateException broken(String what) {
        return new IllegalStateException("network/" + country + ": " + what);
    }

    /** The data of a country; a country without the file has none (no name is invented for it). */
    public static NetworkData load(String country) {
        if (!Tables.has(country, "network", "{cc}.properties")) {
            return NONE;
        }
        return LOADED.computeIfAbsent(country, c -> new NetworkData(c, Tables.open("network/" + c + ".properties")));
    }

    /** The data of a text in the file's format, for the tests of the views that need data the file does not hold. */
    public static NetworkData parse(String country, String text) {
        return new NetworkData(country, new StringReader(text));
    }

    public String version() {
        return version;
    }

    private List<String> list(String key) {
        String found = values.get(key);
        return found == null || found.isEmpty() ? List.of() : List.of(found.split("\\|", -1));
    }

    private int number(String key, int otherwise) {
        String found = values.get(key);
        try {
            return found == null ? otherwise : Integer.parseInt(found.trim());
        } catch (NumberFormatException e) {
            throw broken("the key " + key + " is no number: " + found);
        }
    }

    /** A form with its weight, {@code form:weight}; a form without one counts once. */
    private static String[] weighted(String entry) {
        int at = entry.lastIndexOf(':');
        if (at > 0 && entry.substring(at + 1).matches("[0-9]+")) {
            return new String[] {entry.substring(0, at), entry.substring(at + 1)};
        }
        return new String[] {entry, "1"};
    }

    private static Optional<String> pick(List<String> entries, RandomGenerator r) {
        long total = 0;
        for (String e : entries) {
            total += Long.parseLong(weighted(e)[1]);
        }
        if (total == 0) {
            return Optional.empty();
        }
        long roll = (long) (r.nextDouble() * total);
        for (String e : entries) {
            roll -= Long.parseLong(weighted(e)[1]);
            if (roll < 0) {
                return Optional.of(weighted(e)[0]);
            }
        }
        return Optional.of(weighted(entries.get(entries.size() - 1))[0]);
    }

    // ---- home networks ---------------------------------------------------------------------------------------

    /** The forms of the default name of this operator's router; empty for an operator that sells none. */
    public List<String> operatorForms(String operator) {
        return list("ssid.operator." + operator);
    }

    /**
     * The form of a home network for a persona whose mobile operator is {@code operator}: the operator's own router
     * where it sells one, else the router of an operator that does, weighted by how many networks were counted.
     */
    public Optional<String> homeForm(String operator, RandomGenerator r) {
        List<String> own = operatorForms(operator);
        if (!own.isEmpty()) {
            return pick(own, r);
        }
        List<String> operators = new ArrayList<>();
        for (String key : values.keySet()) {
            if (key.startsWith("ssid.operator.") && !key.startsWith("ssid.operator.weight.")) {
                String name = key.substring("ssid.operator.".length());
                operators.add(name + ":" + number("ssid.operator.weight." + name, 1));
            }
        }
        return pick(operators, r).flatMap(name -> pick(operatorForms(name), r));
    }

    /** True when the households of the country are read to rename their router, so that renamed networks exist. */
    public boolean hasRenamed() {
        return !list("ssid.renamed.forms").isEmpty() && number("ssid.renamed.percent", 0) > 0;
    }

    /** The share of households that renamed the router, in percent. */
    public int renamedPercent() {
        return hasRenamed() ? number("ssid.renamed.percent", 0) : 0;
    }

    /** A name of a renamed router, its slots ({@code {surname}}, {@code {given}}) filled from {@code slots}. */
    public Optional<String> renamed(Map<String, String> slots, RandomGenerator r) {
        List<String> usable = new ArrayList<>();
        for (String entry : list("ssid.renamed.forms")) {
            String form = weighted(entry)[0];
            if (fillable(form, slots)) {
                usable.add(entry);
            }
        }
        return pick(usable, r).map(form -> fill(form, slots, r));
    }

    // ---- networks of places ----------------------------------------------------------------------------------

    /** The forms a venue of this kind names its network with; empty for a kind no source gave a form for. */
    public Optional<String> venueForm(PlaceKind kind, RandomGenerator r) {
        return pick(list("ssid.venue." + kind), r);
    }

    /**
     * The share of the venues of this kind that publish a network whose name follows one of its forms, in percent; the
     * other venues name the network with something no form describes, so no network is made for them. A kind without the
     * key counts all of its venues.
     */
    public int venueFormShare(PlaceKind kind) {
        return number("ssid.venue.formShare." + kind, 100);
    }

    /** The share of venues of the persona's visits whose network the phone saved, in percent. */
    public int venueSavedPercent() {
        return number("ssid.venue.saved.percent", 0);
    }

    /** The same for one kind of place: its own key {@code ssid.venue.saved.percent.<KIND>}, else the general one. */
    public int venueSavedPercent(PlaceKind kind) {
        return number("ssid.venue.saved.percent." + kind, venueSavedPercent());
    }

    // ---- accessories -----------------------------------------------------------------------------------------

    /** The kinds of accessory the data holds products of, in file order. */
    public List<String> accessoryKinds() {
        List<String> out = new ArrayList<>();
        for (String key : values.keySet()) {
            if (key.startsWith("accessory.") && !key.startsWith("accessory.percent.")) {
                out.add(key.substring("accessory.".length()));
            }
        }
        return out;
    }

    /** The share of personas that own an accessory of this kind, in percent; zero where no source gave one. */
    public int accessoryPercent(String kind) {
        return number("accessory.percent." + kind, 0);
    }

    public List<Accessory> accessories(String kind) {
        List<Accessory> out = new ArrayList<>();
        for (String entry : list("accessory." + kind)) {
            String[] cells = entry.split(":", -1);
            if (cells.length != 4 || !cells[1].matches("[0-9A-F]{6}") || !cells[2].matches("[0-9]+")
                    || !cells[3].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw broken("accessory." + kind + " needs name:prefix:class:released (yyyy-mm-dd), not '" + entry + "'");
            }
            out.add(new Accessory(cells[0], cells[1], Integer.parseInt(cells[2]), java.time.LocalDate.parse(cells[3])));
        }
        return out;
    }

    // ---- forms -----------------------------------------------------------------------------------------------

    private static boolean fillable(String form, Map<String, String> slots) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([a-z]+)\\}").matcher(form);
        while (m.find()) {
            if (slots.getOrDefault(m.group(1), "").isBlank()) {
                return false;
            }
        }
        return true;
    }

    /** A name of a form: digits for {@code #}, upper-case hexadecimal digits for {@code ^}, and the slots. */
    public static String fill(String form, Map<String, String> slots, RandomGenerator r) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < form.length(); i++) {
            char c = form.charAt(i);
            if (c == '#') {
                out.append(Character.forDigit(r.nextInt(10), 10));
            } else if (c == '^') {
                out.append(Character.toUpperCase(Character.forDigit(r.nextInt(16), 16)));
            } else if (c == '{') {
                int end = form.indexOf('}', i);
                if (end < 0) {
                    throw new IllegalArgumentException("form without its closing brace: " + form);
                }
                String value = slots.get(form.substring(i + 1, end));
                if (value == null) {
                    throw new IllegalArgumentException("form " + form + " has no slot " + form.substring(i + 1, end));
                }
                out.append(value);
                i = end;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
