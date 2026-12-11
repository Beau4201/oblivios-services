// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The sites a person of one country visits, from {@code sites/<CC>.properties}: per site its kind, the address forms
 * the site shows, the page title of the home page and of a search, and the cookies it publishes with their lifetimes.
 * Only a form with a title is {@linkplain Site#titled() titled}: a page whose title was not read is not visited, so
 * no history shows a title that was made up. A site that publishes no cookie list has no cookies.
 */
public final class SiteData {
    public enum Kind { SEARCH, NEWS, WEATHER, TRANSPORT, SHOP, SUPERMARKET, MARKETPLACE, PROPERTY, TECH, GOVERNMENT, BANK, PARCEL, OPERATOR, FEDERATION }

    /** A cookie a site publishes: its name and how many days it lives. */
    public record CookieSpec(String name, int days) {}

    /** One address form: the path with the slot {@code {q}} (the words of a search), the title of its page, or null. */
    public record Form(String path, String title) {
        public boolean search() {
            return path.contains("{q}");
        }
    }

    /**
     * {@code host} is the host the pages are served at: {@code www.} and the domain, unless the file names another.
     * {@code interests} are the names of the pack's interests (the topic titles of its interest table) that the site
     * serves: the national federation of a sport, the umbrella of an amateur art.
     */
    public record Site(String domain, Kind kind, String company, String host, List<Form> forms, List<CookieSpec> cookies,
            Set<String> interests) {
        public Site {
            forms = List.copyOf(forms);
            cookies = List.copyOf(cookies);
            interests = Set.copyOf(interests);
        }

        /** The address of a form with its slot filled. */
        public String url(Form form, String words) {
            return "https://" + host + (form.search() ? form.path().replace("{q}", words) : form.path());
        }

        /** The forms whose page title was read. */
        public List<Form> titled() {
            return forms.stream().filter(f -> f.title() != null).toList();
        }

        /** The home page: the first form. */
        public Form home() {
            return forms.get(0);
        }

        public Optional<Form> search() {
            return forms.stream().filter(f -> f.search() && f.title() != null).findFirst();
        }
    }

    private static final Map<String, SiteData> LOADED = new ConcurrentHashMap<>();
    private static final Pattern SLOTS = Pattern.compile("\\{(\\w+)\\}");
    private static final List<String> SUFFIXES = List.of("kind", "forms", "title.search", "title", "cookies", "company", "host", "interests");

    private final String version;
    private final Map<String, Site> sites;

    private SiteData(String version, Map<String, Site> sites) {
        this.version = version;
        this.sites = sites;
    }

    /** The sites of a country; none for a country without the file. */
    public static SiteData load(String country) {
        return LOADED.computeIfAbsent(country, c -> {
            String path = Tables.DIR + "sites/" + c + ".properties";
            try (InputStream in = SiteData.class.getResourceAsStream(path)) {
                if (in == null || !c.matches("[A-Z]{2}")) {
                    return new SiteData("none", Map.of());
                }
                return parse(path, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Throws {@link IllegalStateException} naming the file and the key for a file that breaks the form. */
    public static SiteData parse(String name, String text) {
        String version = null;
        try (BufferedReader r = new BufferedReader(new StringReader(text))) {
            for (String line = r.readLine(); line != null && line.startsWith("#"); line = r.readLine()) {
                if (line.startsWith("# version: ")) {
                    version = line.substring("# version: ".length());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        check(version != null, name, "the line '# version: ...' is missing");
        Properties p = new Properties();
        try {
            p.load(new StringReader(text));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, Map<String, String>> parts = new LinkedHashMap<>();
        for (String key : p.stringPropertyNames().stream().sorted().toList()) {
            check(key.startsWith("site."), key, "a key starts with site.");
            String rest = key.substring("site.".length());
            String suffix = SUFFIXES.stream().filter(s -> rest.endsWith("." + s)).findFirst().orElse(null);
            check(suffix != null, key, "the key ends in one of " + SUFFIXES);
            parts.computeIfAbsent(rest.substring(0, rest.length() - suffix.length() - 1), d -> new LinkedHashMap<>())
                    .put(suffix, p.getProperty(key));
        }
        Map<String, Site> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> e : parts.entrySet()) {
            String domain = e.getKey();
            Map<String, String> has = e.getValue();
            check(has.containsKey("kind") && has.containsKey("forms") && (has.containsKey("title") || has.containsKey("title.search")),
                    domain, "a site has a kind, forms and a title");
            Kind kind;
            try {
                kind = Kind.valueOf(has.get("kind"));
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException(name + ": " + domain + ": unknown kind " + has.get("kind"), ex);
            }
            List<Form> forms = new ArrayList<>();
            for (String path : has.get("forms").split("\\|")) {
                check(path.startsWith("/") && !path.contains(" "), domain, "a form starts with / and holds no space: " + path);
                SLOTS.matcher(path).results().forEach(m -> check(m.group(1).equals("q") || m.group(1).equals("place")
                        || m.group(1).equals("geoname"), domain, "unknown slot in " + path));
                boolean search = path.contains("{q}");
                // the first form is the home page, or the search page of a site that is only a search
                String title = search ? has.get("title.search") : forms.isEmpty() ? has.get("title") : null;
                forms.add(new Form(path, title));
            }
            List<CookieSpec> cookies = new ArrayList<>();
            if (has.containsKey("cookies")) {
                for (String c : has.get("cookies").split("\\|")) {
                    String[] nd = c.split(":");
                    check(nd.length == 2 && nd[1].matches("[1-9]\\d{0,3}"), domain, "a cookie is name:days, days at least 1: " + c);
                    cookies.add(new CookieSpec(nd[0], Integer.parseInt(nd[1])));
                }
            }
            Set<String> interests = new LinkedHashSet<>();
            if (has.containsKey("interests")) {
                for (String i : has.get("interests").split("\\|", -1)) {
                    check(!i.isBlank() && interests.add(i), domain, "an interest is named once and is not empty: '" + i + "'");
                }
            }
            out.put(domain, new Site(domain, kind, has.getOrDefault("company", ""), has.getOrDefault("host", "www." + domain),
                    forms, cookies, interests));
        }
        return new SiteData(version, Map.copyOf(out));
    }

    public String version() {
        return version;
    }

    public List<Site> all() {
        return sites.values().stream().sorted(java.util.Comparator.comparing(Site::domain)).toList();
    }

    public Optional<Site> site(String domain) {
        return Optional.ofNullable(sites.get(domain.toLowerCase(Locale.ROOT)));
    }

    /** The site of a company by the name the senders of the pack give it. */
    public Optional<Site> ofCompany(String company) {
        return all().stream().filter(s -> s.company().equalsIgnoreCase(company)).findFirst();
    }

    /** The sites that serve an interest, by the interest's name. */
    public List<Site> ofInterest(String interest) {
        return all().stream().filter(s -> s.interests().stream().anyMatch(i -> i.equalsIgnoreCase(interest))).toList();
    }

    public List<Site> ofKind(Kind kind) {
        return all().stream().filter(s -> s.kind() == kind).toList();
    }

    private static void check(boolean holds, String where, String why) {
        if (!holds) {
            throw new IllegalStateException("sites: " + where + ": " + why);
        }
    }
}
