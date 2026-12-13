// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleRead;
import org.oblivios.decoy.content.bundle.BundleReader;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.PoolRead;
import org.oblivios.decoy.content.pool.PoolReader;

/**
 * The conversation pool and the writer bundles that are built into the library, one file of each per language. The
 * files are not in this repository: the build takes them from a private checkout (build.gradle.kts). A missing file or
 * a line the reader refuses is an error: a decoy is never built from part of a file.
 */
public final class ShippedContent {
    private ShippedContent() {}

    public static List<PoolConversation> pool(String language) {
        String path = Tables.DIR + "pool/" + language + ".pool";
        PoolRead read = read(path, PoolReader::read);
        refuse(path, read.errors());
        return read.conversations();
    }

    /** The exchanges a decoy's threads go on with after its set-up, with the words of time none of them may hold. */
    public static List<PoolConversation> later(String language) {
        Set<String> words = read(Tables.DIR + "later/time-words-" + language + ".txt", in -> new BufferedReader(in).lines()
                .map(String::strip).filter(w -> !w.isEmpty()).collect(Collectors.toSet()));
        String path = Tables.DIR + "later/" + language + ".pool";
        PoolRead read = read(path, in -> PoolReader.readLater(in, words));
        refuse(path, read.errors());
        return read.conversations();
    }

    public static List<Bundle> bundles(String language) {
        String path = Tables.DIR + "bundle/" + language + ".bundle";
        BundleRead read = read(path, BundleReader::read);
        refuse(path, read.errors());
        return read.bundles();
    }

    private static <T> T read(String path, Function<Reader, T> reader) {
        InputStream in = ShippedContent.class.getResourceAsStream(path);
        if (in == null) {
            throw new IllegalStateException("not shipped: " + path);
        }
        try (Reader text = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return reader.apply(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void refuse(String path, List<String> errors) {
        if (!errors.isEmpty()) {
            throw new IllegalStateException(path + ": " + errors.get(0));
        }
    }
}
