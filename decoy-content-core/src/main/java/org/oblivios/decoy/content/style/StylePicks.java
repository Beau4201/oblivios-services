// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.style;

import org.oblivios.decoy.content.style.StyleVector.Caps;
import org.oblivios.decoy.content.style.StyleVector.Length;
import org.oblivios.decoy.content.style.StyleVector.Punctuation;
import org.oblivios.decoy.content.style.StyleVector.Register;

/** What the setup says about the persona's style (ADR-415); a {@code null} field comes from the age band. */
public record StylePicks(Register register, Caps caps, Punctuation punctuation, Double emojiRate, Integer burst, Length length,
        Double typoRate, Double voiceRate) {

    /** Nothing picked. */
    public static final StylePicks NONE = new StylePicks(null, null, null, null, null, null, null, null);

    /** A whole style, every field picked. */
    public static StylePicks of(StyleVector v) {
        return new StylePicks(v.register(), v.caps(), v.punctuation(), v.emojiRate(), v.burst(), v.length(), v.typoRate(),
                v.voiceRate());
    }

    /** These picks with those of {@code other} on top. */
    public StylePicks and(StylePicks other) {
        return new StylePicks(or(other.register, register), or(other.caps, caps), or(other.punctuation, punctuation),
                or(other.emojiRate, emojiRate), or(other.burst, burst), or(other.length, length),
                or(other.typoRate, typoRate), or(other.voiceRate, voiceRate));
    }

    /** The style of {@code band} with every picked field in its place. */
    public StyleVector on(StyleVector band) {
        return new StyleVector(or(register, band.register()), or(caps, band.caps()), or(punctuation, band.punctuation()),
                or(emojiRate, band.emojiRate()), or(burst, band.burst()), or(length, band.length()),
                or(typoRate, band.typoRate()), or(voiceRate, band.voiceRate()));
    }

    private static <T> T or(T first, T second) {
        return first != null ? first : second;
    }
}
