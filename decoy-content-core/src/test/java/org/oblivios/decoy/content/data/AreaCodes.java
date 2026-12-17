// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.util.Set;
import java.util.stream.Collectors;

/** Lets a test of another package read every area code of a country's municipalities. */
public final class AreaCodes {
    private AreaCodes() {}

    public static Set<String> of(String country) {
        PhoneNumbers numbers = PhoneNumbers.of(country);
        return PlaceData.load(country).municipalities().stream()
                .flatMap(c -> numbers.areaCodes(c.municipality()).stream())
                .collect(Collectors.toSet());
    }
}
