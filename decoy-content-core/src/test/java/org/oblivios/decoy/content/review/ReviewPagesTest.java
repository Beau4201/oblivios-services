// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.review.ReviewPages.CompanyCard;
import org.oblivios.decoy.content.review.ReviewPages.MonthView;
import org.oblivios.decoy.content.review.ReviewPages.PersonCard;
import org.oblivios.decoy.content.review.ReviewPages.PhotoPlacement;
import org.oblivios.decoy.content.surface.ChosenPhoto;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;

class ReviewPagesTest {
    private static ContentPlan plan() {
        return PlanHarness.plan(PersonaProfile.open(PlanHarness.inputs("nl", "NL")), Seed.of(3, 40), ReviewEdits.none());
    }

    @Test
    void peopleClosestFirst() {
        ContentPlan p = plan();
        List<PersonCard> people = ReviewPages.of(p).people();
        assertFalse(people.isEmpty());
        assertEquals(p.world().closest().stream().map(w -> "person:" + w.id()).toList(), people.stream().map(PersonCard::id).toList());
        for (int i = 1; i < people.size(); i++) {
            assertTrue(people.get(i - 1).closeness() <= people.get(i).closeness(), people.toString());
        }
    }

    @Test
    void weekShowsTheRoutine() {
        ContentPlan p = plan();
        assertEquals(p.chronicle().routine().weeks().get(0), ReviewPages.of(p).week().days());
        assertFalse(ReviewPages.of(p).week().days().isEmpty());
    }

    @Test
    void monthsShowTheirEvents() {
        ContentPlan p = plan();
        List<MonthView> months = ReviewPages.of(p).months();
        int shown = 0;
        for (MonthView m : months) {
            for (Event e : m.events()) {
                assertEquals(m.month(), YearMonth.from(e.start().atZone(p.chronicle().zone())), e.id());
                shown++;
            }
        }
        assertEquals(p.chronicle().events().size(), shown, "every event of the chronicle is on a month");
        for (int i = 1; i < months.size(); i++) {
            assertTrue(months.get(i - 1).month().isBefore(months.get(i).month()));
        }
    }

    @Test
    void companiesAreTheStandingChoices() {
        ContentPlan p = plan();
        List<CompanyCard> companies = ReviewPages.of(p).companies();
        assertTrue(companies.contains(new CompanyCard(SenderKind.BANK, p.world().choices().bank())), companies.toString());
        assertTrue(companies.contains(new CompanyCard(SenderKind.OPERATOR, p.world().choices().operator())));
        assertTrue(companies.contains(new CompanyCard(SenderKind.SHOP, p.world().choices().supermarket())));
        assertTrue(companies.stream().noneMatch(c -> c.name().isBlank()));
    }

    @Test
    void photosShowWhereTheyLand() {
        List<ChosenPhoto> chosen = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            chosen.add(new ChosenPhoto("/sdcard/DCIM/Camera/own_" + i + ".jpg",
                    Instant.parse("2025-05-01T10:00:00Z").plus(Duration.ofDays(40L * i)), Set.of()));
        }
        ContentPlan p = PlanHarness.plan(PersonaProfile.open(PlanHarness.inputs("nl", "NL")), Seed.of(3, 40), ReviewEdits.none(), chosen);
        List<PhotoPlacement> photos = ReviewPages.of(p).photos();
        List<MediaItem> items = p.media().items().stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).toList();
        assertFalse(items.isEmpty());
        assertEquals(items.size(), photos.size());
        for (MediaItem item : items) {
            Event e = p.chronicle().event(item.origin().id()).orElseThrow();
            PhotoPlacement shown = new PhotoPlacement("photo:" + item.sourceId(), e.id(),
                    LocalDate.ofInstant(item.taken(), e.zone()), e.placeId());
            assertTrue(photos.contains(shown), shown + " in " + photos);
        }
        assertTrue(ReviewPages.of(PlanHarness.plan(PersonaProfile.open(PlanHarness.inputs("nl", "NL")), Seed.of(3, 40),
                ReviewEdits.none())).photos().isEmpty(), "no chosen photo, no placement");
    }

    @Test
    void chatsAreNamedByTheirItemId() {
        ContentPlan p = plan();
        assertEquals(p.conversations().stream().map(c -> "chat:" + c.poolId()).toList(),
                ReviewPages.of(p).chats().stream().map(ReviewPages.ChatSample::id).toList());
    }
}
