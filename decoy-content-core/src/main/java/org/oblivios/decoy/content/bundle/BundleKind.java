// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.bundle;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.FriendGroup;

/**
 * The closed list of the kinds of line a writer bundle holds (ADR-340): where the line is shown, the slots it may hold
 * and the facts the kind itself presumes. {@code tools/decoy-pool/bundle-kinds.tsv} holds the same list with the
 * instruction to the writer; a test keeps the two equal.
 */
public enum BundleKind {
    CALENDAR_TEAM_SPORT(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_GYM(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_RUNNING(Store.CALENDAR, "PERSON,PET,PLACE,TIME", ""),
    CALENDAR_SWIMMING(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_MUSIC(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_CHOIR(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_FAITH(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_CLASS(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_VOLUNTEERING(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_GAMING(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_CLUB(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_BIRTHDAY(Store.CALENDAR, "PERSON", ""),
    CALENDAR_TRIP(Store.CALENDAR, "PERSON,PLACE", ""),
    CALENDAR_TRAVEL(Store.CALENDAR, "PLACE,TIME", ""),
    /** The way back: a line of its own kind, so that no leg home is named as the way out (hostile reading 2026-12-02). */
    CALENDAR_TRAVEL_BACK(Store.CALENDAR, "PLACE,TIME", ""),
    CALENDAR_MEETUP(Store.CALENDAR, "PERSON,PLACE,TIME", ""),
    CALENDAR_DOCTOR(Store.CALENDAR, "CHILD,PLACE,TIME", ""),
    CALENDAR_DENTIST(Store.CALENDAR, "CHILD,PLACE,TIME", ""),
    CALENDAR_SHIFT(Store.CALENDAR, "PERSON,PLACE,TIME", "SHIFT_WORK"),
    CALENDAR_LEAVE(Store.CALENDAR, "", "WORKS"),
    CALENDAR_BRING_CHILD(Store.CALENDAR, "PERSON,CHILD,PLACE,TIME", "CHILDREN"),
    CALENDAR_FETCH_CHILD(Store.CALENDAR, "PERSON,CHILD,PLACE,TIME", "CHILDREN"),
    CALENDAR_INVITE_WORK(Store.CALENDAR, "PERSON,PLACE,TIME", "WORKS"),
    CALENDAR_INVITE_SCHOOL(Store.CALENDAR, "CHILD,PLACE,TIME", "SCHOOL_CHILDREN"),
    ALARM_WORK(Store.ALARM, "PET", "WORKS"),
    ALARM_SCHOOL(Store.ALARM, "", ""),
    ALARM_CHILD(Store.ALARM, "CHILD", "CHILDREN"),
    ALARM_TRAVEL(Store.ALARM, "PLACE", ""),
    NOTE_SHOPPING(Store.NOTE, "PERSON,CHILD,PET,PLACE,AMOUNT", ""),
    NOTE_PACKING(Store.NOTE, "PERSON,CHILD,PET,PLACE", ""),
    NOTE_GIFT(Store.NOTE, "PERSON,CHILD,AMOUNT", ""),
    NOTE_TODO(Store.NOTE, "PERSON,CHILD,PET,PLACE,DAY,TIME,AMOUNT", ""),
    SEARCH_TRIP(Store.SEARCH, "PLACE", ""),
    SEARCH_GIFT(Store.SEARCH, "", ""),
    SEARCH_ACTIVITY(Store.SEARCH, "PLACE", ""),
    SEARCH_ERRAND(Store.SEARCH, "PLACE", ""),
    MAIL_ACTIVITY(Store.MAIL, "PERSON,CHILD,PLACE,DAY,TIME", ""),
    MAIL_APPOINTMENT(Store.MAIL, "PERSON,CHILD,PET,DAY,TIME", ""),
    MAIL_WORK(Store.MAIL, "PERSON,DAY,TIME", "WORKS"),
    CONTACT_GROUP_FAMILY(Store.CONTACT, "", ""),
    CONTACT_GROUP_FRIENDS(Store.CONTACT, "", ""),
    CONTACT_GROUP_WORK(Store.CONTACT, "", "WORKS"),
    CONTACT_CONTEXT_SCHOOL(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_STUDY(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_WORK(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_SPORT(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_GAMING(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_MUSIC(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_FAITH(Store.CONTACT, "", ""),
    CONTACT_CONTEXT_NEIGHBOURHOOD(Store.CONTACT, "", "");

    /** The store of the phone that shows a line. */
    public enum Store { CALENDAR, ALARM, NOTE, SEARCH, MAIL, CONTACT }

    /** A value the script fills; a bundle line never holds the value itself. */
    public enum Slot { PERSON, CHILD, PET, PLACE, DAY, TIME, AMOUNT }

    private final Store store;
    private final Set<Slot> slots;
    private final Set<Fact> requires;

    BundleKind(Store store, String slots, String requires) {
        this.store = store;
        this.slots = set(Slot.class, slots);
        this.requires = set(Fact.class, requires);
    }

    private static <E extends Enum<E>> Set<E> set(Class<E> type, String names) {
        EnumSet<E> out = EnumSet.noneOf(type);
        if (!names.isEmpty()) {
            for (String name : names.split(",")) {
                out.add(Enum.valueOf(type, name));
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** The kind that holds the word behind the name of a friend of this group. */
    public static BundleKind contextOf(FriendGroup group) {
        return valueOf("CONTACT_CONTEXT_" + group.name());
    }

    public Store store() {
        return store;
    }

    public Set<Slot> slots() {
        return slots;
    }

    public Set<Fact> requires() {
        return requires;
    }
}
