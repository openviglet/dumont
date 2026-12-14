/*
 *
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If
 * not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.commons.exchange;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import lombok.extern.slf4j.Slf4j;

/**
 * The {@code <user.dir>/export} folder a plugin imports its sources from on first start (D387).
 *
 * <p>The folder is optional: a fresh install, the Docker image included, has none, so its absence is
 * logged at INFO and is not an error. A folder that exists and cannot be read still is.
 *
 * @author Alexandre Oliveira
 * @since 2026.3
 */
@Slf4j
public final class DumExportFolder {

    private DumExportFolder() {
    }

    /** The folder under the working directory, where a plugin's first start looks. */
    public static Path defaultFolder() {
        return Paths.get(System.getProperty("user.dir"), "export");
    }

    /**
     * Hands each {@code *.json} file of the default folder to {@code importer}, in name order.
     *
     * @param what the plugin's sources, for the log, e.g. "AEM"
     * @return how many files were handed over
     */
    public static int importEach(String what, Consumer<File> importer) {
        return importEach(defaultFolder(), what, importer);
    }

    static int importEach(Path folder, String what, Consumer<File> importer) {
        List<File> files = exportFiles(folder, what);
        files.forEach(importer);
        return files.size();
    }

    /** The folder's {@code *.json} files, in name order; none when it is absent or unreadable. */
    static List<File> exportFiles(Path folder, String what) {
        if (!Files.exists(folder)) {
            log.info("No export folder at {}; no {} sources to import", folder, what);
            return List.of();
        }
        List<File> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.json")) {
            for (Path file : stream) {
                if (Files.isRegularFile(file)) {
                    files.add(file.toFile());
                }
            }
        } catch (IOException e) {
            log.error("Cannot read the export folder {} to import {} sources: {}", folder, what,
                    e.getMessage(), e);
            return List.of();
        }
        files.sort(Comparator.comparing(File::getName));
        log.info("Importing {} {} source export(s) from {}", files.size(), what, folder);
        return files;
    }
}
