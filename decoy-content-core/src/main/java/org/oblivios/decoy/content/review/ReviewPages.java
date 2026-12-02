// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.oblivios.decoy.content.chronicle.Block;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.world.StandingChoices;
import org.oblivios.decoy.content.world.WorldPerson;

/**
 * What the owner reads in the review: the closest people, a week of the routine, the events by month, a sample of
 * each conversation and the standing companies, each with the id that an edit names it by ({@code person:<id>},
 * {@code event:<id>}, {@code chat:<pool id>}, {@code photo:<path>}). The pages only read the plan; they change nothing
 * in it.
 */
public record ReviewPages(List<PersonCard> people, WeekView week, List<MonthView> months, List<ChatSample> chats,
        List<CompanyCard> companies, List<PhotoPlacement> photos) {

    /** Where a chosen photo lands: its item id ({@code photo:<path>}), its event, the day and the event's place. */
    public record PhotoPlacement(String id, String eventId, LocalDate day, String placeId) {}

    /** A person with the id of the item that an edit names; {@code closeness} 0 is the closest. */
    public record PersonCard(String id, String label, Relation relation, LocalDate birthDate, String addressedAs, int closeness) {}

    /** The first week of the routine, by day; a routine of several weeks shows the first. */
    public record WeekView(Map<DayOfWeek, List<Block>> days) {
        public WeekView {
            days = Map.copyOf(days);
        }
    }

    /** The events that start in a month, the earliest first. */
    public record MonthView(YearMonth month, List<Event> events) {
        public MonthView {
            events = List.copyOf(events);
        }
    }

    /** A conversation as the review shows it: its item id and its messages. It is made again or removed, never typed. */
    public record ChatSample(String id, List<SmsMessage> messages) {
        public ChatSample {
            messages = List.copyOf(messages);
        }
    }

    /** One of the standing companies of the life. */
    public record CompanyCard(SenderKind kind, String name) {}

    public ReviewPages {
        people = List.copyOf(people);
        months = List.copyOf(months);
        chats = List.copyOf(chats);
        companies = List.copyOf(companies);
        photos = List.copyOf(photos);
    }

    public static ReviewPages of(ContentPlan p) {
        List<PersonCard> people = new ArrayList<>();
        for (WorldPerson w : p.world().closest()) {
            people.add(new PersonCard("person:" + w.id(), w.label(), w.relation(), w.birthDate(), w.addressedAs(), w.closeness()));
        }
        List<Map<DayOfWeek, List<Block>>> weeks = p.chronicle().routine().weeks();
        WeekView week = new WeekView(weeks.isEmpty() ? Map.of() : weeks.get(0));
        Map<YearMonth, List<Event>> byMonth = new TreeMap<>();
        for (Event e : p.chronicle().events()) {
            byMonth.computeIfAbsent(YearMonth.from(e.start().atZone(p.chronicle().zone())), m -> new ArrayList<>()).add(e);
        }
        List<MonthView> months = new ArrayList<>();
        byMonth.forEach((month, events) -> months.add(new MonthView(month, events.stream()
                .sorted(java.util.Comparator.comparing(Event::start)).toList())));
        List<ChatSample> chats = p.conversations().stream()
                .map(c -> new ChatSample("chat:" + c.poolId(), c.messages())).toList();
        List<PhotoPlacement> photos = new ArrayList<>();
        for (MediaItem item : p.media().items()) {
            if (item.kind() == MediaKind.CAMERA_CHOSEN) {
                Event e = p.chronicle().event(item.origin().id()).orElseThrow();
                photos.add(new PhotoPlacement("photo:" + item.sourceId(), e.id(), LocalDate.ofInstant(item.taken(), e.zone()), e.placeId()));
            }
        }
        return new ReviewPages(people, week, months, chats, companies(p.world().choices()), photos);
    }

    private static List<CompanyCard> companies(StandingChoices c) {
        List<CompanyCard> out = new ArrayList<>();
        add(out, SenderKind.BANK, c.bank());
        add(out, SenderKind.OPERATOR, c.operator());
        add(out, SenderKind.SHOP, c.supermarket());
        add(out, SenderKind.ENERGY, c.energy());
        add(out, SenderKind.INSURANCE, c.insurer());
        return out;
    }

    private static void add(List<CompanyCard> out, SenderKind kind, String name) {
        if (name != null && !name.isBlank()) {
            out.add(new CompanyCard(kind, name));
        }
    }
}
