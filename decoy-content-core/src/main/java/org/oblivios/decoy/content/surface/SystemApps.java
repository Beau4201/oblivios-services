// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.util.Map;
import java.util.Optional;
import org.oblivios.decoy.content.chronicle.Trace;

/**
 * The packages of the image behind what a person does: the app that is open while a call, a photo or a page happens,
 * and the app that notifies for what arrives. A trace that no app of the image shows (a note, a mail, a Wi-Fi network)
 * has no entry: no platform writer is known for it.
 */
public final class SystemApps {
    public static final String DIALER = "com.android.dialer";
    public static final String MESSAGING = "com.android.messaging";
    public static final String CAMERA = "app.grapheneos.camera";
    public static final String BROWSER = "app.vanadium.browser";
    public static final String CALENDAR = "com.android.calendar";

    private static final Map<Trace, String> OPENS = Map.of(Trace.CALL, DIALER, Trace.MESSAGE, MESSAGING,
            Trace.MMS, MESSAGING, Trace.PHOTO, CAMERA, Trace.VIDEO, CAMERA, Trace.CALENDAR, CALENDAR, Trace.VISIT, BROWSER,
            Trace.SEARCH, BROWSER, Trace.DOWNLOAD, BROWSER);
    /** Only what always arrives from outside: a message of a person may be one the persona sent. */
    private static final Map<Trace, String> NOTIFIES = Map.of(Trace.PARCEL_SMS, MESSAGING, Trace.CODE_SMS, MESSAGING,
            Trace.REMINDER_SMS, MESSAGING, Trace.PAYMENT_SMS, MESSAGING, Trace.CALENDAR, CALENDAR);

    private SystemApps() {}

    /** The app that is open while an event of this trace happens. */
    public static Optional<String> opens(Trace trace) {
        return Optional.ofNullable(OPENS.get(trace));
    }

    /** The app that notifies when an event of this trace arrives. */
    public static Optional<String> notifies(Trace trace) {
        return Optional.ofNullable(NOTIFIES.get(trace));
    }
}
