// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.util.List;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.country.PhoneNumber;

/**
 * The phone numbers of a Tripwire decoy (ADR-469). A Duress decoy may hold the number of a real person (ADR-335); a
 * Tripwire decoy must never reach a stranger when an app uploads its contact book. The Netherlands has no range
 * reserved for fiction, but Article 4(1) of the Nummerplan telefoon- en ISDN-diensten (wetten.overheid.nl/BWBR0010198,
 * version 2025-10-03) makes a geographic number whose subscriber number begins with 0, 1 or 9 unavailable for
 * allocation or reservation, so no subscriber holds one. Only such fixed-line numbers are drawn; never a mobile one.
 */
public final class TripwireNumbers {
    private static final String COUNTRY = "NL";
    /** The first digits of a subscriber number that Article 4(1) leaves unassignable. */
    private static final String UNASSIGNABLE_START = "019";
    /** Of ten first digits three qualify, so a run of 1 000 draws without one is a fault of the data. */
    private static final int DRAWS = 1_000;

    private TripwireNumbers() {}

    /** Whether Tripwire has a number rule for the country (ADR-469: the Netherlands only). */
    public static boolean supports(String countryCode) {
        return COUNTRY.equals(countryCode);
    }

    /**
     * A fixed-line number of a municipality whose subscriber number begins with 0, 1 or 9.
     *
     * @throws IllegalArgumentException for a country without a rule or a municipality without an area code
     */
    public static PhoneNumber fixedLine(String countryCode, String municipality, RandomGenerator r) {
        if (!supports(countryCode)) {
            throw new IllegalArgumentException("no Tripwire number rule for country " + countryCode);
        }
        PhoneNumbers numbers = PhoneNumbers.of(COUNTRY);
        List<String> codes = numbers.areaCodes(municipality);
        for (int i = 0; i < DRAWS; i++) {
            String areaCode = codes.get(r.nextInt(codes.size()));
            PhoneNumber candidate = numbers.landlineIn(areaCode, r);
            // "+31" and the area code come first; the subscriber number is what follows.
            String national = candidate.e164().substring("+31".length());
            if (UNASSIGNABLE_START.indexOf(national.charAt(areaCode.length())) >= 0) {
                return candidate;
            }
        }
        throw new IllegalStateException("no unassignable fixed-line number for municipality " + municipality);
    }
}
