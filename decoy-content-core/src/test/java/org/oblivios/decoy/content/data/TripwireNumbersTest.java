// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.country.PhoneNumber;
import org.oblivios.decoy.content.country.PhoneNumber.NumberType;

/** ADR-469: a Tripwire decoy number is a fixed-line number whose subscriber number begins with 0, 1 or 9. */
class TripwireNumbersTest {
    private static final PhoneNumbers NL = PhoneNumbers.of("NL");
    private static final int DRAWS_PER_MUNICIPALITY = 20;

    @Test
    void supportsOnlyNl() {
        assertTrue(TripwireNumbers.supports("NL"));
        for (String other : new String[] {"GB", "US", "DE", "XX", "nl", "", null}) {
            assertFalse(TripwireNumbers.supports(other), String.valueOf(other));
        }
    }

    @Test
    void subscriberStartsWithZeroOneOrNine() {
        SplittableRandom r = new SplittableRandom(1);
        for (CityRef city : PlaceData.load("NL").municipalities()) {
            List<String> codes = NL.areaCodes(city.municipality());
            for (int i = 0; i < DRAWS_PER_MUNICIPALITY; i++) {
                String e164 = TripwireNumbers.fixedLine("NL", city.municipality(), r).e164();
                String national = e164.substring("+31".length());
                assertTrue(codes.stream().anyMatch(c -> national.startsWith(c)
                                && "019".indexOf(national.charAt(c.length())) >= 0),
                        city.municipality() + ": " + e164);
            }
        }
    }

    @Test
    void fixedLineOfTheRightShapeAndNeverAMobile() {
        SplittableRandom r = new SplittableRandom(2);
        for (CityRef city : PlaceData.load("NL").municipalities()) {
            PhoneNumber p = TripwireNumbers.fixedLine("NL", city.municipality(), r);
            assertEquals(NumberType.FIXED, p.type());
            assertTrue(NL.valid(p), p.e164());
            assertFalse(NL.never(p.e164()), p.e164());
            assertFalse(p.e164().startsWith("+316"), p.e164());
            assertEquals(12, p.e164().length(), p.e164());
        }
    }

    @Test
    void sameSeedSameNumber() {
        String m = PlaceData.load("NL").city("Utrecht").orElseThrow().municipality();
        for (long seed = 0; seed < 50; seed++) {
            assertEquals(TripwireNumbers.fixedLine("NL", m, new SplittableRandom(seed)),
                    TripwireNumbers.fixedLine("NL", m, new SplittableRandom(seed)));
        }
    }

    @Test
    void refusesOtherCountriesAndUnknownMunicipalities() {
        String m = PlaceData.load("NL").city("Utrecht").orElseThrow().municipality();
        for (String other : new String[] {"GB", "XX", "", null}) {
            assertThrows(IllegalArgumentException.class,
                    () -> TripwireNumbers.fixedLine(other, m, new SplittableRandom(3)), String.valueOf(other));
        }
        assertThrows(IllegalArgumentException.class,
                () -> TripwireNumbers.fixedLine("NL", "No Such Municipality", new SplittableRandom(3)));
    }
}
