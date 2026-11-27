package com.vulkairis.translation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * {@link IncludeResolver.PackFiles} over a selected pack archive on disk.
 *
 * <p>Used by the browser's "Convert to Spir-V" action, where the pack being converted is not the
 * one Iris currently has mounted. Reads are confined to {@code shaders/} and bounded, so a
 * malformed archive misses cleanly instead of throwing into the conversion worker.
 */
public final class ZipPackFiles implements IncludeResolver.PackFiles {

    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_LINES = 100_000;
    private static final String ROOT = "shaders/";

    private final Path archive;
    private final String description;
    private final Set<String> knownPaths;

    private ZipPackFiles(Path archive, Set<String> knownPaths) {
        this.archive = archive;
        this.knownPaths = knownPaths;
        this.description = "selected-pack(" + archive.getFileName() + ")";
    }

    /** @return a provider for {@code archive}, or {@code null} when it cannot be inspected */
    public static ZipPackFiles from(Path archive) {
        if (archive == null || !Files.isRegularFile(archive)) {
            return null;
        }
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<String> paths = new ArrayList<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && name.startsWith(ROOT)) {
                    paths.add(name.substring(ROOT.length()));
                }
            }
            return new ZipPackFiles(archive, Set.copyOf(paths));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public boolean available() {
        return Files.isRegularFile(archive);
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public List<String> readLines(String shadersRelativePath) {
        String path = normalize(shadersRelativePath);
        if (path == null) {
            return null;
        }
        String resolved = path;
        if (!knownPaths.contains(resolved)) {
            resolved = knownPaths.stream()
                    .filter(candidate -> candidate.toLowerCase(Locale.ROOT)
                            .equals(path.toLowerCase(Locale.ROOT)))
                    .findFirst().orElse(null);
        }
        if (resolved == null) {
            return null;
        }
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry entry = zip.getEntry(ROOT + resolved);
            if (entry == null || entry.getSize() > MAX_BYTES) {
                return null;
            }
            byte[] bytes;
            try (InputStream in = zip.getInputStream(entry)) {
                bytes = in.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length > MAX_BYTES) {
                return null;
            }
            List<String> lines = new String(bytes, StandardCharsets.UTF_8).lines().toList();
            return lines.size() <= MAX_LINES ? lines : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public Set<String> knownPaths() {
        return knownPaths;
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        List<String> parts = new ArrayList<>();
        for (String part : value.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null; // escaping the shaders root is a structured miss
                }
                parts.remove(parts.size() - 1);
            } else {
                parts.add(part);
            }
        }
        return parts.isEmpty() ? null : String.join("/", parts);
    }
}
