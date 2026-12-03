// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.DataPack;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.data.ServiceTexts;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.TravelMode;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.Habits;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPlace;

/** Service messages as traces of the chronicle. Every text and sender name made up here is a token, never wording. */
class ServiceMessagesTest {
    private static ContentPlan plan;

    @BeforeAll
    static void build() {
        plan = PlanHarness.plan(Profiles.full(), Seed.of(3, 907));
    }

    private static String bank() {
        return plan.world().choices().bank();
    }

    private static String operator() {
        return plan.world().choices().operator();
    }

    private static String key(String company) {
        return company.replace(' ', '_');
    }

    /** The pack of the country with a made-up sender id for each of these companies and no other. */
    private static CountryPack pack(String... withId) {
        Properties p = new Properties();
        try (InputStream in = ServiceMessagesTest.class.getResourceAsStream("/org/oblivios/decoy/content/data/country/NL.properties");
                Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        p.stringPropertyNames().stream().filter(k -> k.startsWith("sender.id.")).forEach(p::remove);
        for (String company : withId) {
            p.setProperty("sender.id." + company, "id-" + key(company));
        }
        return new DataPack(p);
    }

    private static CountryPack full() {
        return pack("PostNL", "DHL", bank(), operator());
    }

    private static Properties properties(String... pairs) {
        Properties p = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private static Properties allTexts() {
        return properties(
                "PostNL.parcel", "tok-parcel {ref}", "PostNL.parcel.origin", "template", "PostNL.parcel.ref", "QX####",
                "DHL.parcel", "tok-dhl", "DHL.parcel.origin", "published",
                key(bank()) + ".payment", "tok-paid", key(bank()) + ".payment.origin", "published",
                key(bank()) + ".code", "tok-code {code}", key(bank()) + ".code.origin", "published",
                key(bank()) + ".code.code", "######",
                key(operator()) + ".roaming", "tok-roaming", key(operator()) + ".roaming.origin", "template");
    }

    private static ServiceTexts texts(CountryPack pack) {
        return ServiceTexts.read(pack, allTexts());
    }

    private static Instant ago(int days) {
        return plan.chronicle().now().minus(Duration.ofDays(days)).minusMillis(1_234);
    }

    private static Event event(String id, EventKind kind, Instant at, String company, Origin origin, Trace... traces) {
        return new Event(id, kind, at, at, plan.chronicle().zone(), "", List.of(), Event.Layer.SMALL, Set.of(traces),
                company.isEmpty() ? Map.of() : Map.of("company", company), origin);
    }

    private static Chronicle chronicle(List<Trip> trips, Event... events) {
        Chronicle b = plan.chronicle();
        return new Chronicle(List.of(events), b.routine(), trips, b.phoneStart(), b.now(), b.zone());
    }

    private static Chronicle chronicle(Event... events) {
        return chronicle(List.of(), events);
    }

    private static World unreadShare(double share) {
        World w = plan.world();
        Habits h = w.habits();
        Habits next = new Habits(h.labels(), h.savesInternational(), h.calendarShare(), h.photoShare(), h.screenshots(),
                h.paymentTexts(), h.callBackShare(), share, h.dnd(), h.fontScale(), h.renamesDevice(),
                h.contactGroups(), h.favourites(), h.duplicateContact(), h.contactRingtone(), h.notes(), h.rhythm(), h.rankExponent(), h.activity(), h.tidiness(),
                h.origin());
        return new World(w.self(), w.people(), w.pets(), w.places(), w.choices(), next);
    }

    private static List<SmsThread> view(World w, Chronicle c, CountryPack pack, ServiceTexts texts) {
        return ServiceMessages.of(w, c, pack, texts, Draws.of(Seed.of(5, 6)));
    }

    private static List<SmsThread> view(Chronicle c) {
        return view(plan.world(), c, full(), texts(full()));
    }

    private static List<SmsMessage> messages(List<SmsThread> threads) {
        return threads.stream().flatMap(t -> t.messages().stream()).toList();
    }

    private static Event parcel(String id, String order, int days, String carrier) {
        return event(id, EventKind.DELIVERY, ago(days), carrier, Origin.event(order), Trace.PARCEL_SMS);
    }

    private static Event login(String id, int days, Trace... traces) {
        return event(id, EventKind.LOGIN, ago(days), bank(), Origin.world("self"), traces);
    }

    private static Event payment(String id, int days) {
        return event(id, EventKind.PAYMENT, ago(days), "bol", Origin.event("o1"), Trace.PAYMENT_SMS);
    }

    /** One of each kind of cause. */
    private static Chronicle everything() {
        return chronicle(parcel("d1", "o1", 40, "PostNL"), parcel("d2", "o2", 20, "DHL"), login("l1", 30, Trace.CODE_SMS),
                payment("p1", 10), event("d3", EventKind.DELIVERY, ago(5), "PostNL", Origin.event("o3"), Trace.MAIL));
    }

    @Test
    void everyServiceMessageHasItsCause() {
        Chronicle c = everything();
        List<SmsMessage> all = messages(view(c));
        assertEquals(Set.of("d1", "d2", "l1", "p1"), all.stream().map(m -> m.origin().id()).collect(Collectors.toSet()));
        assertEquals(4, all.size(), "a delivery without the text trace leaves none");
        for (SmsMessage m : all) {
            assertEquals(Origin.Kind.EVENT, m.origin().kind());
            Instant cause = c.event(m.origin().id()).orElseThrow().start();
            assertTrue(Duration.between(cause, m.at()).abs().compareTo(Duration.ofHours(4)) <= 0, m.toString());
            assertTrue(m.incoming() && m.status() == SmsMessage.MessageStatus.RECEIVED && m.mediaKey() == null, m.toString());
        }
    }

    @Test
    void allFromTheOneBankOperatorAndShops() {
        List<SmsThread> threads = view(everything());
        assertEquals(Set.of("id-PostNL", "id-DHL", "id-" + key(bank())),
                threads.stream().map(SmsThread::address).collect(Collectors.toSet()));
        assertEquals(1, threads.stream().filter(t -> t.senderKind() == SenderKind.BANK).count());
        SmsThread own = threads.stream().filter(t -> t.senderKind() == SenderKind.BANK).findFirst().orElseThrow();
        assertEquals(2, own.messages().size(), "the code and the payment are one thread");
        assertTrue(own.messages().get(0).at().isBefore(own.messages().get(1).at()));
        assertEquals(own.messages().get(0).origin(), own.origin());
        assertTrue(own.members().isEmpty());
    }

    @Test
    void codesFollowTheirLogin() {
        Chronicle c = chronicle(login("l1", 30, Trace.CODE_SMS), login("l2", 20, Trace.VISIT));
        List<SmsMessage> all = messages(view(c));
        assertEquals(1, all.size(), "only the log-in that leaves a code text");
        Duration after = Duration.between(ago(30), all.get(0).at());
        assertTrue(!after.isNegative() && !after.isZero() && after.compareTo(Duration.ofSeconds(30)) <= 0, after.toString());
        assertTrue(all.get(0).body().matches("tok-code \\d{6}"), all.get(0).body());
    }

    @Test
    void parcelsOfOneOrderShareTheirReference() {
        List<SmsMessage> all = messages(view(chronicle(parcel("d1", "o1", 40, "PostNL"), parcel("d2", "o1", 30, "PostNL"),
                parcel("d3", "o2", 20, "PostNL"))));
        all.forEach(m -> assertTrue(m.body().matches("tok-parcel QX\\d{4}"), m.body()));
        assertEquals(all.get(0).body(), all.get(1).body());
        assertNotEquals(all.get(0).body(), all.get(2).body());
        all.forEach(m -> assertTrue(m.at().isBefore(plan.chronicle().now()), m.toString()));
    }

    @Test
    void roamingWelcomeOnEveryTripAbroad() {
        Origin answered = Origin.answer("TRIPS");
        List<Trip> trips = new ArrayList<>();
        List<Event> events = new ArrayList<>();
        int[] daysAgo = {90, 60, 30};
        String[] municipality = {"", "0344", ""}; // a place abroad has no municipality of the country
        for (int i = 0; i < 3; i++) {
            WorldPlace to = new WorldPlace("t" + i + ".0", PlaceKind.TRAVEL, "tok-place", 50, 4, municipality[i], answered);
            trips.add(new Trip("t" + i, List.of(to), TravelMode.CAR, ago(daysAgo[i]), ago(daysAgo[i] - 3),
                    plan.chronicle().zone(), answered));
            events.add(new Event("t" + i + ".out", EventKind.TRAVEL_LEG, ago(daysAgo[i]), ago(daysAgo[i]).plusSeconds(7_200),
                    plan.chronicle().zone(), to.id(), List.of(), Event.Layer.LIFE, Set.of(), Map.of(), Origin.event("t" + i)));
            events.add(new Event("t" + i + ".back", EventKind.TRAVEL_LEG, ago(daysAgo[i] - 3).minusSeconds(7_200),
                    ago(daysAgo[i] - 3), plan.chronicle().zone(), "home", List.of(), Event.Layer.LIFE, Set.of(), Map.of(),
                    Origin.event("t" + i)));
        }
        List<SmsThread> threads = view(chronicle(trips, events.toArray(Event[]::new)));
        assertEquals(1, threads.size());
        assertEquals("id-" + key(operator()), threads.get(0).address());
        assertEquals(List.of("t0", "t2"), threads.get(0).messages().stream().map(m -> m.origin().id()).toList());
        for (SmsMessage m : threads.get(0).messages()) {
            Instant arrived = events.stream().filter(e -> e.id().equals(m.origin().id() + ".out")).findFirst().orElseThrow().end();
            Duration after = Duration.between(arrived, m.at());
            assertTrue(!after.isNegative() && after.compareTo(Duration.ofMinutes(15)) <= 0, after.toString());
        }
    }

    @Test
    void newestMayBeUnreadByHabit() {
        for (SmsThread t : view(unreadShare(1), everything(), full(), texts(full()))) {
            List<SmsMessage> m = t.messages();
            assertFalse(m.get(m.size() - 1).read(), t.address());
            assertTrue(m.subList(0, m.size() - 1).stream().allMatch(SmsMessage::read), t.address());
        }
        assertTrue(messages(view(unreadShare(0), everything(), full(), texts(full()))).stream().allMatch(SmsMessage::read));
    }

    @Test
    void sentPrecedesReceived() {
        for (SmsMessage m : messages(view(everything()))) {
            assertTrue(m.sent().isBefore(m.at()) && m.sent().isAfter(m.at().minusSeconds(60)), m.toString());
        }
    }

    @Test
    void noMarkupInAnyBody() {
        messages(view(everything())).forEach(m -> assertFalse(m.body().matches(".*[{}<>].*"), m.body()));
        for (String bad : List.of("tok <b>", "tok &amp; tok", "tok {name}", "tok {ref", "")) {
            refused(properties("DHL.parcel", bad, "DHL.parcel.origin", "published"));
        }
    }

    @Test
    void senderIdsAreTheCompaniesOwn() {
        Map<String, String> read = new java.util.TreeMap<>();
        CountryPack nl = org.oblivios.decoy.content.check.Checks.packOf(plan.persona());
        for (SenderKind kind : SenderKind.values()) {
            nl.senders(kind).stream().filter(s -> !s.id().isEmpty()).forEach(s -> read.put(s.name(), s.id()));
        }
        // each read on the company's own page (decoy-content-sources.md, the section on the service SMS of Task 15)
        assertEquals(Map.of("ABN AMRO", "ABN AMRO", "KPN", "KPN", "Odido", "Odido", "Simyo", "1210"), read);
        assertThrows(IllegalStateException.class, () -> pack("Mallory Post"), "an id of a sender the pack does not hold");
    }

    @Test
    void noBankGovernmentOrCodeTextWithoutAPublishedSource() {
        String bank = key(bank());
        refused(properties(bank + ".payment", "tok", bank + ".payment.origin", "template"));
        refused(properties("PostNL.code", "tok {code}", "PostNL.code.origin", "template", "PostNL.code.code", "######"));
        refused(properties("PostNL.parcel", "tok {code}", "PostNL.parcel.origin", "template", "PostNL.parcel.code", "######"));
        refused(properties("PostNL.parcel", "tok 123456", "PostNL.parcel.origin", "template"));
    }

    @Test
    void aFaultyTextFileIsRefused() {
        refused(properties("DHL.parcel", "tok"));
        refused(properties("DHL.parcel", "tok", "DHL.parcel.origin", "guessed"));
        refused(properties("DHL.parcel.origin", "published"));
        refused(properties("Mallory.parcel", "tok", "Mallory.parcel.origin", "published"));
        refused(properties("DHL.greeting", "tok", "DHL.greeting.origin", "published"));
        refused(properties("DHL.roaming", "tok", "DHL.roaming.origin", "published"));
        refused(properties("DHL.parcel", "tok {ref}", "DHL.parcel.origin", "published"));
        refused(properties("DHL.parcel", "tok", "DHL.parcel.origin", "published", "DHL.parcel.ref", "###"));
        refused(properties("DHL.parcel", "tok {ref}", "DHL.parcel.origin", "published", "DHL.parcel.ref", "AB"));
    }

    private static void refused(Properties p) {
        assertThrows(IllegalStateException.class, () -> ServiceTexts.read(full(), p), p.toString());
    }

    @Test
    void anEventWithoutATextLeavesNoMessage() {
        assertTrue(view(plan.world(), everything(), full(), ServiceTexts.read(full(), new Properties())).isEmpty());
        CountryPack noCarrierId = pack(bank(), operator());
        assertTrue(view(plan.world(), chronicle(parcel("d1", "o1", 40, "PostNL")), noCarrierId, texts(noCarrierId)).isEmpty(),
                "a sender without a read id sends nothing");
    }

    /** The file the owner's run writes (generate.py apply-templates) is read as a phone reads it; none is no fault. */
    @Test
    void theShippedServiceTextsRead() {
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> ServiceTexts.of(org.oblivios.decoy.content.data.DataSet.of("NL").pack(), "nl"));
    }

    @Test
    void sameSeedSameMessages() {
        assertEquals(view(everything()), view(everything()));
    }
}
