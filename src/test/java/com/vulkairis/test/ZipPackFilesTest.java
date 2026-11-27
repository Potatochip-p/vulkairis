package com.vulkairis.test;

import com.vulkairis.translation.ZipPackFiles;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The Convert action must read includes from the selected archive, not Iris's active pack. */
public class ZipPackFilesTest {

    @Test
    public void testSelectedArchiveProvidesConfinedReads() throws Exception {
        Path dir = Files.createTempDirectory("vulkairis-zip-pack");
        Path zip = dir.resolve("pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("shaders/program/a.glsl"));
            out.write("line one\nline two\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        ZipPackFiles files = ZipPackFiles.from(zip);
        Assertions.assertNotNull(files);
        Assertions.assertTrue(files.available());
        Assertions.assertTrue(files.describe().contains("pack.zip"));
        Assertions.assertEquals(List.of("line one", "line two"),
                files.readLines("/program/a.glsl"));
        Assertions.assertNull(files.readLines("../outside.glsl"),
                "paths escaping the shaders root must be a structured miss");
    }
}
