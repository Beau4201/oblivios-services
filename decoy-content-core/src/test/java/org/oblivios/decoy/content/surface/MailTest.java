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
import java.util.HashSet;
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
import org.oblivios.decoy.content.data.MailTexts;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.world.Habits;
import org.oblivios.decoy.content.world.World;

/** Mail as traces of the chronicle. Every text and sender name made up here is a token, never wording. */
class MailTest {
    private static final String RAIL = "tok-rail";
    private static final String BUS = "tok-bus";

    private static ContentPlan plan;

    @BeforeAll
    static void build() {
        plan = PlanHarness.plan(Profiles.full(), Seed.of(3, 907));
    }

    private static String key(String company) {
        return company.replace(' ', '_');
    }

    /** The pack of the country with two made-up senders of transport, which the pack of this country has none of. */
    private static CountryPack pack() {
        Properties p = new Properties();
        try (InputStream in = MailTest.class.getResourceAsStream("/org/oblivios/decoy/content/data/country/NL.properties");
                Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        p.setProperty("senders.TRANSPORT", RAIL + "|" + BUS);
        return new DataPack(p);
    }

    private static void text(Properties p, String company, String what, int n, String subject, String body, String origin, String ref) {
        String key = key(company) + "." + what + "." + n;
        p.setProperty(key + ".subject", subject);
        p.setProperty(key + ".body", body);
        p.setProperty(key + ".origin", origin);
        if (ref != null) {
            p.setProperty(key + ".ref", ref);
        }
    }

    private static Properties allTexts() {
        Properties p = new Properties();
        text(p, "bol", "order", 1, "tok-order {ref}", "tok-hello {name}, tok-order {ref}", "template", "QX####");
        text(p, "Coolblue", "order", 1, "tok-order {ref}", "tok-hello {name}, tok-order {ref}", "template", "CB####");
        text(p, "PostNL", "delivery", 1, "tok-parcel {ref}", "tok-hello {name}, tok-parcel {ref}", "template", "PN####");
        text(p, "bol", "newsletter", 1, "tok-news-A", "tok-hello {name}, tok-offers", "template", null);
        text(p, "bol", "newsletter", 2, "tok-news-B", "tok-hello {name}, tok-offers", "template", null);
        text(p, "Coolblue", "newsletter", 1, "tok-news-C", "tok-hello {name}, tok-offers", "template", null);
        text(p, RAIL, "booking", 1, "tok-booking {ref}", "tok-hello {name}, tok-booking {ref}", "template", "RB####");
        text(p, BUS, "booking", 1, "tok-booking {ref}", "tok-hello {name}, tok-booking {ref}", "template", "BB####");
        return p;
    }

    private static MailTexts texts() {
        return MailTexts.read(pack(), allTexts());
    }

    private static Instant ago(int days) {
        return plan.chronicle().now().minus(Duration.ofDays(days)).minusMillis(1_234);
    }

    private static Event event(String id, EventKind kind, Instant at, String company, Origin origin, Trace... traces) {
        return new Event(id, kind, at, at, plan.chronicle().zone(), "", List.of(), Event.Layer.SMALL, Set.of(traces),
                company.isEmpty() ? Map.of() : Map.of("company", company), origin);
    }

    private static Event order(String id, String shop, int days) {
        return event(id, EventKind.ORDER, ago(days), shop, Origin.world("self"), Trace.MAIL);
    }

    private static Event delivery(String id, String order, String carrier, int days, Trace... traces) {
        return event(id, EventKind.DELIVERY, ago(days), carrier, Origin.event(order), traces);
    }

    private static Event booking(String id, int days) {
        return event(id, EventKind.BOOKING, ago(days), "", Origin.event("trip"), Trace.MAIL);
    }

    private static Chronicle chronicle(Event... events) {
        Chronicle b = plan.chronicle();
        return new Chronicle(List.of(events), b.routine(), List.of(), b.phoneStart(), b.now(), b.zone());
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

    private static MailPlan view(World w, Chronicle c, MailTexts texts, ServerProbe probe, long seed) {
        return MailSurface.generate(w, c, pack(), texts, probe, Draws.of(Seed.of(5, seed)));
    }

    private static MailPlan view(Chronicle c) {
        return view(plan.world(), c, texts(), ServerProbe.HONOURED, 6);
    }

    private static List<MailMessage> mail(Chronicle c) {
        return view(c).messages();
    }

    private static boolean news(MailMessage m) {
        return m.subject().startsWith("tok-news");
    }

    private static Chronicle everything() {
        return chronicle(order("o1", "bol", 60), order("o2", "Coolblue", 30), delivery("d1", "o1", "PostNL", 50, Trace.MAIL),
                delivery("d2", "o2", "PostNL", 20, Trace.PARCEL_SMS), booking("b1", 40));
    }

    @Test
    void mailFollowsItsEvent() {
        Chronicle c = everything();
        String name = plan.persona().inputs().givenName().split(" ")[0];
        List<MailMessage> own = mail(c).stream().filter(m -> !news(m)).toList();
        assertEquals(Set.of("o1", "o2", "d1", "b1"), own.stream().map(m -> m.origin().id()).collect(Collectors.toSet()),
                "a delivery without the mail trace leaves none");
        assertEquals(4, own.size());
        for (MailMessage m : own) {
            assertEquals(Origin.Kind.EVENT, m.origin().kind());
            Event cause = c.event(m.origin().id()).orElseThrow();
            Duration after = Duration.between(cause.start(), m.date());
            if (cause.kind() == EventKind.DELIVERY) {
                // before the door, never before the order it belongs to
                assertTrue(after.compareTo(Duration.ofHours(-4)) >= 0 && after.compareTo(Duration.ZERO) <= 0, m.toString());
                assertFalse(m.date().isBefore(c.event(cause.origin().id()).orElseThrow().start()), m.toString());
            } else {
                assertTrue(!after.isNegative() && !after.isZero() && after.compareTo(Duration.ofMinutes(5)) <= 0, m.toString());
            }
            assertEquals(MailMessage.MailFolder.INBOX, m.folder());
            assertTrue(m.attachmentKeys().isEmpty());
            assertTrue(m.body().contains("tok-hello " + name), m.body());
            assertFalse(m.date().isAfter(c.now()) || m.date().isBefore(c.phoneStart()), m.toString());
        }
    }

    @Test
    void oneCompanyPerKind() {
        List<MailMessage> mail = mail(chronicle(booking("b1", 80), booking("b2", 50), booking("b3", 20)));
        assertEquals(3, mail.size());
        assertEquals(1, mail.stream().map(MailMessage::from).distinct().count(), mail.toString());
        assertTrue(Set.of(RAIL, BUS).contains(mail.get(0).from()));
        for (long seed = 1; seed < 40; seed++) {
            Set<String> companies = view(plan.world(), chronicle(booking("b1", 80), booking("b2", 50)), texts(), ServerProbe.HONOURED, seed)
                    .messages().stream().map(MailMessage::from).collect(Collectors.toSet());
            assertEquals(1, companies.size(), "seed " + seed + ": " + companies);
        }
    }

    @Test
    void mailReachesNow() {
        for (long seed = 0; seed < 30; seed++) {
            List<MailMessage> mail = view(plan.world(), chronicle(order("o1", "bol", 90), order("o2", "Coolblue", 70), order("o3", "bol", 20)),
                    texts(), ServerProbe.HONOURED, seed).messages();
            Instant last = mail.get(mail.size() - 1).date();
            assertTrue(Duration.between(last, plan.chronicle().now()).compareTo(Duration.ofDays(30)) < 0, "seed " + seed + ": last " + last);
        }
    }

    @Test
    void newslettersFollowAnOrderOfTheShop() {
        Chronicle c = chronicle(order("o1", "bol", 90), order("o2", "bol", 40));
        List<MailMessage> news = mail(c).stream().filter(MailTest::news).toList();
        assertTrue(news.size() >= 3, "newsletters " + news.size());
        for (MailMessage m : news) {
            assertEquals("bol", m.from(), "no newsletter of a shop never ordered from");
            Event cause = c.event(m.origin().id()).orElseThrow();
            assertTrue(cause.kind() == EventKind.ORDER && cause.company().equals(m.from()) && cause.start().isBefore(m.date()), m.toString());
        }
        assertTrue(news.stream().map(MailMessage::subject).distinct().count() >= 2, "one newsletter text for all of them");
        for (int i = 1; i < news.size(); i++) {
            Duration gap = Duration.between(news.get(i - 1).date(), news.get(i).date());
            assertTrue(gap.compareTo(Duration.ofDays(1)) > 0 && gap.compareTo(Duration.ofDays(31)) <= 0, gap.toString());
        }
    }

    @Test
    void subjectsVaryAndCarryTheEvent() {
        List<MailMessage> mail = mail(chronicle(order("o1", "bol", 60), order("o2", "bol", 50), order("o3", "bol", 40))).stream()
                .filter(m -> !news(m)).toList();
        assertEquals(3, mail.size());
        for (MailMessage m : mail) {
            assertTrue(m.subject().matches("tok-order QX\\d{4}"), m.subject());
            assertTrue(m.body().endsWith(m.subject()), "the body shows the reference of the subject: " + m.body());
        }
        assertEquals(3, mail.stream().map(MailMessage::subject).distinct().count());
    }

    @Test
    void mailIsOrderedAndInsideThePhone() {
        for (long seed = 0; seed < 10; seed++) {
            List<MailMessage> mail = view(plan.world(), everything(), texts(), ServerProbe.HONOURED, seed).messages();
            assertFalse(mail.isEmpty());
            for (int i = 1; i < mail.size(); i++) {
                assertFalse(mail.get(i).date().isBefore(mail.get(i - 1).date()));
            }
            Set<String> seen = new HashSet<>();
            for (MailMessage m : mail) {
                assertTrue(seen.add(m.from() + "|" + m.subject() + "|" + m.date()), "duplicate " + m);
            }
        }
    }

    @Test
    void refusedWhenTheServerIgnoresDates() {
        MailPlan refused = view(plan.world(), everything(), texts(), ServerProbe.IGNORED, 6);
        assertTrue(refused.messages().isEmpty());
        assertTrue(refused.refusedNotice().isPresent() && !refused.refusedNotice().get().isBlank());
        MailPlan honoured = view(everything());
        assertFalse(honoured.messages().isEmpty());
        assertTrue(honoured.refusedNotice().isEmpty());
    }

    @Test
    void newestMayBeUnreadByHabit() {
        List<MailMessage> unread = view(unreadShare(1), everything(), texts(), ServerProbe.HONOURED, 6).messages();
        assertFalse(unread.get(unread.size() - 1).read());
        assertTrue(unread.subList(0, unread.size() - 1).stream().allMatch(MailMessage::read));
        assertTrue(view(unreadShare(0), everything(), texts(), ServerProbe.HONOURED, 6).messages().stream()
                .allMatch(MailMessage::read));
    }

    @Test
    void noMarkupInAnyBody() {
        mail(everything()).forEach(m -> assertFalse((m.subject() + m.body()).matches("(?s).*[{}<>].*"), m.toString()));
        for (String bad : List.of("tok <b>", "tok &amp; tok", "tok {other}", "tok {ref", "")) {
            Properties p = allTexts();
            p.setProperty("bol.order.1.body", bad);
            refused(p);
        }
    }

    @Test
    void noBankGovernmentOrCodeTextWithoutAPublishedSource() {
        Properties bank = new Properties();
        text(bank, "ING", "order", 1, "tok", "tok", "template", null);
        refused(bank);
        Properties published = new Properties();
        text(published, "ING", "order", 1, "tok", "tok", "published", null);
        refused(published); // a bank sends no mail of a shop's kind
        Properties code = allTexts();
        code.setProperty("bol.order.1.body", "tok 123456");
        refused(code);
        code.setProperty("bol.order.1.origin", "published");
        assertTrue(MailTexts.read(pack(), code).texts("bol", MailTexts.What.ORDER).size() == 1);
    }

    @Test
    void aFaultyTextFileIsRefused() {
        for (String drop : List.of("subject", "body", "origin")) {
            Properties p = allTexts();
            p.remove("bol.order.1." + drop);
            refused(p);
        }
        Properties guessed = allTexts();
        guessed.setProperty("bol.order.1.origin", "guessed");
        refused(guessed);
        Properties noForm = allTexts();
        noForm.remove("bol.order.1.ref");
        refused(noForm);
        Properties noSlot = allTexts();
        noSlot.setProperty("bol.newsletter.1.ref", "###");
        refused(noSlot);
        Properties shortForm = allTexts();
        shortForm.setProperty("bol.order.1.ref", "AB");
        refused(shortForm);
        for (String stray : List.of("Mallory.order.1.subject", "bol.greeting.1.subject", "bol.delivery.1.subject", "bol.order.x.subject",
                "bol.order.1.extra", "bol.order.0.subject")) {
            Properties p = allTexts();
            p.setProperty(stray, "tok");
            refused(p);
        }
        Properties gap = allTexts();
        gap.remove("bol.newsletter.1.subject");
        gap.remove("bol.newsletter.1.body");
        gap.remove("bol.newsletter.1.origin");
        refused(gap); // numbers run from 1 without a gap
    }

    private static void refused(Properties p) {
        assertThrows(IllegalStateException.class, () -> MailTexts.read(pack(), p), p.toString());
    }

    @Test
    void anEventWithoutATextLeavesNoMail() {
        assertTrue(view(plan.world(), everything(), MailTexts.read(pack(), new Properties()), ServerProbe.HONOURED, 6).messages().isEmpty());
        assertTrue(mail(chronicle(order("o1", "Mallory Shop", 60))).isEmpty(), "a company the pack does not hold sends nothing");
        assertTrue(mail(chronicle(delivery("d1", "o1", "DHL", 50, Trace.MAIL))).isEmpty(), "a carrier without a text sends nothing");
        assertTrue(plan.mail().refusedNotice().isEmpty());
    }

    /** The file the owner's run writes (generate.py apply-templates) is read as a phone reads it; none is no fault. */
    @Test
    void theShippedMailTextsRead() {
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> MailTexts.of(org.oblivios.decoy.content.data.DataSet.of("NL").pack(), "nl"));
    }

    @Test
    void sameSeedSameMail() {
        assertEquals(mail(everything()), mail(everything()));
        assertNotEquals(mail(everything()), view(plan.world(), everything(), texts(), ServerProbe.HONOURED, 7).messages());
    }
}
