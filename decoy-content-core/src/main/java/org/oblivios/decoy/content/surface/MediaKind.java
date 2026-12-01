// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

/**
 * What a gallery or file item is (ADR-379: no {@code CAMERA_FILL}; camera photos are the owner's chosen photos only).
 */
public enum MediaKind {
    CAMERA_CHOSEN,
    VIDEO,
    SAVED,
    SCREENSHOT,
    DOCUMENT,
    DOWNLOAD,
    AUDIO,
    VOICE_RECORDING,
    COPY,
    TRASHED
}
