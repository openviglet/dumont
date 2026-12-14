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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DumExportFolderTest {

    @Test
    void aMissingFolderImportsNothingAndDoesNotFail(@TempDir Path dir) {
        List<File> seen = new ArrayList<>();
        assertEquals(0, DumExportFolder.importEach(dir.resolve("export"), "test", seen::add));
        assertTrue(seen.isEmpty());
    }

    @Test
    void aFolderHandsOverItsJsonFilesInNameOrder(@TempDir Path dir) throws Exception {
        Path export = Files.createDirectories(dir.resolve("export"));
        Files.writeString(export.resolve("b.json"), "[]");
        Files.writeString(export.resolve("a.json"), "[]");
        Files.writeString(export.resolve("notes.txt"), "x");
        Files.createDirectories(export.resolve("dir.json"));

        List<File> seen = new ArrayList<>();
        assertEquals(2, DumExportFolder.importEach(export, "test", seen::add));
        assertEquals(List.of("a.json", "b.json"), seen.stream().map(File::getName).toList());
    }

    @Test
    void aFileWhereTheFolderShouldBeImportsNothing(@TempDir Path dir) throws Exception {
        Path notAFolder = Files.writeString(dir.resolve("export"), "x");
        assertTrue(DumExportFolder.exportFiles(notAFolder, "test").isEmpty());
    }

    @Test
    void theDefaultFolderIsUnderTheWorkingDirectory() {
        assertEquals(Path.of(System.getProperty("user.dir"), "export"), DumExportFolder.defaultFolder());
    }
}
