// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;

/**
 * The settings of the decoy as a view of its story. {@code deviceName} is the platform's own name unless the persona
 * renamed the phone, {@code ringtone} a ringtone of the build, and {@code dndFrom} and {@code dndTo} are {@code null}
 * for a persona that does not use Do Not Disturb. Theme, display, sound, time and location settings, and the default
 * apps, stay the platform's (read from the device by the writer).
 */
public record DevicePlan(String deviceName, List<String> languages, List<String> keyboardLayouts, List<String> learnedWords,
        String ringtone, LocalTime dndFrom, LocalTime dndTo, Map<String, String> accessibility, String backupState,
        Origin origin) implements Sourced {
    public DevicePlan {
        Objects.requireNonNull(origin, "origin");
        languages = List.copyOf(languages);
        keyboardLayouts = List.copyOf(keyboardLayouts);
        learnedWords = List.copyOf(learnedWords);
        accessibility = Map.copyOf(accessibility);
    }
}
