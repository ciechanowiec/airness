package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The copyright lines a sources archive states at the head of its source files, as ASM and protobuf state theirs.
 */
class SourceCopyrightsTest {

    private static final String INRIA = "Copyright (c) 2000-2011 INRIA, France Telecom";
    private static final int MANY = 60;
    private static final int LONG_CODE = 20_000;

    @TempDir
    private Path directory;

    @Test
    void readsTheCopyrightLinesOfEveryLeadingCommentWithoutTheirMarkers() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(
            "org/objectweb/asm/ClassReader.java", """
                /*
                 * ASM: a very small and fast Java bytecode manipulation framework
                 * %s
                 * All rights reserved.
                 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
                 */
                package org.objectweb.asm;
                """.formatted(INRIA)
        );
        files.put("org/objectweb/asm/Label.java", "/* " + INRIA + " */\npackage org.objectweb.asm;\n");
        files.put(
            "com/google/protobuf/Message.java", """
                // Protocol Buffers - Google's data interchange format
                // Copyright 2008 Google Inc.  All rights reserved.

                package com.google.protobuf;
                """
        );
        files.put("org/sample/Signed.kt", "/* Copyright © Sample Holder **/\npackage org.sample\n");
        assertEquals(
            List.of(INRIA, "Copyright 2008 Google Inc. All rights reserved.", "Copyright © Sample Holder"),
            SourceCopyrights.lines(this.sources(files))
        );
    }

    @Test
    void readsNoLineAfterTheFirstCodeNoUndatedMentionAndNoOtherFile() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("org/sample/Late.java", "package org.sample;\n/* Copyright 2020 Late Holder */\n");
        files.put("org/sample/Plain.java", "/* Retain the above copyright notice. */\nclass Plain {}\n");
        files.put("META-INF/NOTICE.txt", "Copyright 2010 Notice Holder\n");
        files.put("org/sample/Script.rb", "# Copyright 2011 Ruby Holder\n");
        assertEquals(List.of(), SourceCopyrights.lines(this.sources(files)));
    }

    @Test
    void readsAPackageWhoseNameHoldsAPrivateWordButNoFileNamedForPrivateMaterial() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(
            "com/twelvemonkeys/net/HTTPUtil.java", "/*\n * Copyright (c) 2013, Harald Kuhr\n */\npackage net;\n"
        );
        files.put("org/sample/PrivateKey.java", "// Copyright 2014 Key Holder\npackage org.sample;\n");
        assertEquals(List.of("Copyright (c) 2013, Harald Kuhr"), SourceCopyrights.lines(this.sources(files)));
    }

    @Test
    void readsTheHeadOfALongFile() {
        String code = "/* Copyright 2001 Long Holder */\n" + "int value;\n".repeat(LONG_CODE);
        assertEquals(
            List.of("Copyright 2001 Long Holder"), SourceCopyrights.lines(this.sources(Map.of("Long.java", code)))
        );
    }

    @Test
    void capsTheLinesAndNamesHowManyMoreThereAre() {
        Map<String, String> files = new LinkedHashMap<>();
        IntStream.range(0, MANY).mapToObj("%02d"::formatted).forEach(
            number -> files.put("Holder" + number + ".java", "// Copyright 2001 Holder " + number + '\n')
        );
        List<String> lines = SourceCopyrights.lines(this.sources(files));
        assertEquals(List.of("Copyright 2001 Holder 00", "and 10 more"), List.of(lines.getFirst(), lines.getLast()));
        assertEquals(51, lines.size());
    }

    @Test
    @SneakyThrows
    void readsNothingFromAnArchiveItCannotOpen() {
        Path broken = Files.writeString(this.directory.resolve("broken-sources.jar"), "not an archive");
        assertEquals(List.of(), SourceCopyrights.lines(broken));
    }

    @Test
    void saysWhatItReadOrWhyItReadNothing() {
        String coordinate = "org.sample:library:jar:sources:1.0";
        assertEquals(
            "Stated in the leading comments of the source files in " + coordinate + ":\n\nCopyright 2001 Holder",
            SourceCopyrights.text(coordinate, true, List.of("Copyright 2001 Holder"))
        );
        assertEquals(
            "The leading comments of the source files in " + coordinate + " state no copyright line.",
            SourceCopyrights.text(coordinate, true, List.of())
        );
        assertEquals(
            "The sources artifact " + coordinate + " could not be resolved, so no copyright line of the component"
                + " was read.",
            SourceCopyrights.text(coordinate, false, List.of())
        );
    }

    @SneakyThrows
    private Path sources(Map<String, String> files) {
        Path file = this.directory.resolve("library-sources.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                write(zip, entry);
            }
        }
        return file;
    }

    @SneakyThrows
    private static void write(ZipOutputStream zip, Map.Entry<String, String> entry) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
