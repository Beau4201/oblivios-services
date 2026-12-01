// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.DataSet;
import org.oblivios.decoy.content.persona.ChildAnswer;
import org.oblivios.decoy.content.persona.ParentAnswer;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.surface.AppSpec;
import org.oblivios.decoy.content.surface.ChosenPhoto;
import org.oblivios.decoy.content.surface.DeviceCameraProfile;
import org.oblivios.decoy.content.surface.ServerProbe;

/** What the tests give the library beside the profile. */
public final class TestSetup {
    private TestSetup() {}

    /** A persona of {@code p} on 26 November of {@code year}, with the pack of its inputs. */
    public static Persona derive(Seed seed, PersonaProfile p, int year) {
        return derive(seed, p, year, DataSet.of(pack(p).code()));
    }

    /** As {@link #derive(Seed, PersonaProfile, int)}, with the data set the test reads versions from. */
    public static Persona derive(Seed seed, PersonaProfile p, int year, DataSet data) {
        return Persona.derive(Draws.of(seed), p, LocalDate.of(year, 11, 26), pack(p), data);
    }

    private static CountryPack pack(PersonaProfile p) {
        PersonaInputs in = p.inputs();
        return Packs.forDevice(in.countryCode(), in.zone(), in.locale()).pack();
    }

    /** A device as a test sees it; no value of it was read on a phone. */
    /** The timeline and the people of one world and one chronicle. */
    public record Told(org.oblivios.decoy.content.story.Timeline timeline, org.oblivios.decoy.content.surface.People people,
            org.oblivios.decoy.content.world.World world, org.oblivios.decoy.content.chronicle.Chronicle chronicle) {}

    /** What the planner does up to the people view, with the story drawn from {@code story}. */
    public static Told tell(Persona p, org.oblivios.decoy.content.story.VolumeModel volume, CountryPack c, java.time.Instant now,
            Draws story, Draws view) {
        DataSet data = DataSet.of(c.code());
        var world = org.oblivios.decoy.content.world.WorldBuilder.build(p, c, data, story);
        var chronicle = org.oblivios.decoy.content.chronicle.ChronicleBuilder.complete(
                org.oblivios.decoy.content.chronicle.ChronicleBuilder.frame(p, world, data, volume, now, story),
                java.util.List.of(), world, data, story);
        var timeline = org.oblivios.decoy.content.story.Timeline.of(chronicle, world,
                org.oblivios.decoy.content.lang.LanguagePack.of(p.language()));
        return new Told(timeline,
                org.oblivios.decoy.content.surface.PeopleSurface.generate(p, world, chronicle, c, device(), view), world, chronicle);
    }

    public static DeviceFacts device() {
        return new DeviceFacts("Test Phone", "Test Phone", Map.of(), List.of("Tone", "Chime"), "Tone", Map.of(),
                Map.of("nl", "Layout nl", "en-US", "Layout en-US"), 1080, 2400);
    }

    public static SetupInputs inputs(VolumeCounts counts, List<ChosenPhoto> chosen, List<AppSpec> apps, String currentSsid,
            DeviceCameraProfile cam, ServerProbe probe, Instant now) {
        return new SetupInputs(counts, chosen, apps, currentSsid, cam, probe, now, "", "", device());
    }

    /** Children of these ages, everything else open. */
    public static List<ChildAnswer> aged(Integer... ages) {
        return Arrays.stream(ages).map(a -> new ChildAnswer(a, null, null, null, null)).toList();
    }

    /** A mother and a father, both alive or both dead. */
    public static List<ParentAnswer> parents(boolean alive) {
        return List.of(new ParentAnswer(Gender.FEMALE, alive, null), new ParentAnswer(Gender.MALE, alive, null));
    }
}
