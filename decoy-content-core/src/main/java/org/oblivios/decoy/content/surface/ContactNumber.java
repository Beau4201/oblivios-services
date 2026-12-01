// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import org.oblivios.decoy.content.country.PhoneNumber.NumberType;

/** A number of a contact: in E.164 form, and as the phone stores it, with the country code or the national prefix. */
public record ContactNumber(String e164, String stored, NumberType type) {}
