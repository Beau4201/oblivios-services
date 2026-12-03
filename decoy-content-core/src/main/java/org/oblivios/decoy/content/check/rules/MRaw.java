// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.MailMessage;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.Note;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * {@code M-RAW}: a text a store shows, a message body, a calendar title, place or description, an alarm label, a note,
 * a mail, a file name, a contact's label, company, title, note or group, a page or bookmark title, a network or an
 * accessory name, holds a media marker of the pool ({@code [photo]}, {@code [video]}, {@code [link]},
 * {@code [sticker]}, {@code [voice ...]}) or a slot brace. The strings of the image (notification titles, ringtone,
 * device name) are not judged: the platform words them. One violation per text.
 */
public final class MRaw implements ExaminerRule {
    private static final Pattern RAW = Pattern.compile("\\[(?:photo|video|link|sticker|voice[^\\]]*)]|[{}]");

    @Override
    public String id() {
        return "M-RAW";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        List<String> texts = new ArrayList<>();
        for (SmsThread t : v.people().threads()) {
            t.messages().forEach(m -> texts.add(m.body()));
        }
        for (CalEvent e : v.calendar().events()) {
            texts.add(e.title());
            texts.add(e.place());
            texts.add(e.description());
        }
        v.calendar().alarms().forEach(a -> texts.add(a.label()));
        v.calendar().notes().stream().map(Note::text).forEach(texts::add);
        for (Contact c : v.people().contacts()) {
            texts.add(c.label());
            texts.add(c.company());
            texts.add(c.title());
            texts.add(c.note());
            texts.add(c.group());
        }
        v.browser().history().forEach(h -> texts.add(h.title()));
        v.browser().bookmarks().forEach(b -> texts.add(b.title()));
        v.network().wifi().forEach(w -> texts.add(w.ssid()));
        v.network().bluetooth().forEach(b -> texts.add(b.name()));
        for (MailMessage m : v.mail().messages()) {
            texts.add(m.subject());
            texts.add(m.body());
        }
        v.media().items().stream().map(MediaItem::name).forEach(texts::add);
        for (String text : texts) {
            if (text != null && RAW.matcher(text).find()) {
                out.add(new Violation(id(), "raw pool text: " + Checks.shown(text)));
            }
        }
    }
}
