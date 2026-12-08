/*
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

package com.viglet.dumont.connector.plugin.assets.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.web.multipart.MultipartFile;

import com.viglet.dumont.commons.utils.DumCommonsUtils;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportException;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportMode;
import com.viglet.dumont.connector.plugin.assets.export.bean.DumAssetsExchange;
import com.viglet.dumont.connector.plugin.assets.export.bean.DumAssetsSourceExchange;
import com.viglet.dumont.connector.plugin.assets.persistence.model.DumAssetsSource;
import com.viglet.dumont.connector.plugin.assets.persistence.repository.DumAssetsSourceRepository;

import jakarta.persistence.Column;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class DumAssetsExchangeProcessTest {

    @Mock
    private DumAssetsSourceRepository repository;

    private DumAssetsExchangeProcess process;

    @BeforeEach
    void setUp() {
        process = new DumAssetsExchangeProcess(repository);
    }

    @Test
    void importFromFilePersistsFreshSource(@TempDir Path tempDir) throws Exception {
        DumAssetsSourceExchange entry = fullExchange().toBuilder().id(null).build();
        Path exportFile = tempDir.resolve("export.json");
        Files.writeString(exportFile,
                JsonMapper.builder().build().writeValueAsString(
                        new DumAssetsExchange(List.of(entry))),
                StandardCharsets.UTF_8);

        ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);

        process.importFromFile(exportFile.toFile());

        verify(repository).save(saved.capture());
        DumAssetsSource value = saved.getValue();
        assertThat(value.getName()).isEqualTo("Docs");
        assertThat(value.getSourceDir()).isEqualTo("/data/docs");
        assertThat(value.getChunk()).isEqualTo(50);
        assertThat(value.getTurSNSites()).containsExactly("Docs");
    }

    @Test
    void anAddImportSkipsASourceWhoseNameHasWhitespace() {
        ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);

        process.importAssetsSources(new DumAssetsExchange(List.of(
                DumAssetsSourceExchange.builder().name("my source").build(),
                DumAssetsSourceExchange.builder().name("plain").build())));

        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("plain");
    }

    @Test
    void importSkipsExistingSourceById() {
        DumAssetsSourceExchange existing =
                DumAssetsSourceExchange.builder().id("here").name("x").build();
        when(repository.findById("here")).thenReturn(Optional.of(new DumAssetsSource()));

        DumAssetsExchange exchange = new DumAssetsExchange(List.of(existing));
        // exercise via importFromFile by serializing
        // (importSource is private; the id guard is the branch under test)
        process.importFromFile(writeJson(exchange));

        verify(repository, never()).save(any());
    }

    @Test
    void importMissingFileLogsErrorWithoutThrowing(@TempDir Path tempDir) {
        process.importFromFile(tempDir.resolve("nope.json").toFile());

        verify(repository, never()).save(any());
    }

    @Test
    void exportObjectWritesZipAndStreamsBytes(@TempDir Path tempDir) throws Exception {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try (AutoCloseable restore = () -> System.setProperty("user.dir", previousUserDir)) {
            when(repository.findAll()).thenReturn(List.of(sourceEntity()));
            HttpServletResponse response = mock(HttpServletResponse.class);

            var body = process.exportObject(response);

            assertThat(body).isNotNull();
            verify(response).addHeader(eq("Content-disposition"), contains(".zip"));
            verify(response).setStatus(HttpServletResponse.SC_OK);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            body.writeTo(out);
            assertThat(out.size()).isPositive();
        }
    }

    @Test
    void ocrSettingsSurviveExportThenImport(@TempDir Path tempDir) throws Exception {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try (AutoCloseable restore = () -> System.setProperty("user.dir", previousUserDir)) {
            DumAssetsSource source = sourceEntity().toBuilder().ocrInlineImages(true).ocrLanguage("por+eng")
                    .ocrDpi(300).ocrMinCharsPerPage(40).ocrMaxUnmappedCharsPerPage(5f).build();
            when(repository.findAll()).thenReturn(List.of(source));
            ByteArrayOutputStream zip = new ByteArrayOutputStream();
            process.exportObject(mock(HttpServletResponse.class)).writeTo(zip);

            ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
            process.importFromMultipartFile(new InMemoryMultipartFile(zip.toByteArray()));

            verify(repository).save(saved.capture());
            DumAssetsSource imported = saved.getValue();
            assertThat(imported.getOcrInlineImages()).isTrue();
            assertThat(imported.getOcrLanguage()).isEqualTo("por+eng");
            assertThat(imported.getOcrDpi()).isEqualTo(300);
            assertThat(imported.getOcrMinCharsPerPage()).isEqualTo(40);
            assertThat(imported.getOcrMaxUnmappedCharsPerPage()).isEqualTo(5f);
        }
    }

    @Test
    void theContentFieldSurvivesExportThenImport(@TempDir Path tempDir) throws Exception {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try (AutoCloseable restore = () -> System.setProperty("user.dir", previousUserDir)) {
            when(repository.findAll()).thenReturn(List.of(sourceEntity()));
            ByteArrayOutputStream zip = new ByteArrayOutputStream();
            process.exportObject(mock(HttpServletResponse.class)).writeTo(zip);

            ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
            process.importFromMultipartFile(new InMemoryMultipartFile(zip.toByteArray()));

            verify(repository).save(saved.capture());
            assertThat(saved.getValue().getContentField()).isEqualTo("body");
        }
    }

    @Test
    void everyEntityColumnHasAnExchangeField() {
        Set<String> exchangeFields = Arrays.stream(DumAssetsSourceExchange.class.getDeclaredFields())
                .map(Field::getName).collect(Collectors.toSet());
        List<String> missing = Arrays.stream(DumAssetsSource.class.getDeclaredFields())
                .filter(f -> f.isAnnotationPresent(Column.class))
                .map(Field::getName).filter(name -> !exchangeFields.contains(name)).toList();
        assertThat(missing).as("entity columns an export would drop").isEmpty();
    }

    @Test
    void anImportedSourceWithABadOcrValueKeepsTheDefaults() {
        DumAssetsSourceExchange entry = fullExchange().toBuilder().id(null).ocrLanguage("por;eng").ocrDpi(300).build();

        process.importFromFile(writeJson(new DumAssetsExchange(List.of(entry))));

        ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getOcrLanguage()).isNull();
        assertThat(saved.getValue().getOcrDpi()).isNull();
        assertThat(saved.getValue().getName()).isEqualTo("Docs");
    }

    @Test
    void replaceDeletesEverySourceThenCreatesTheFilesWithGeneratedIds() {
        DumAssetsSource legacy = sourceEntity().toBuilder().name("Legacy").build();
        when(repository.findAll()).thenReturn(List.of(legacy));
        ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);

        var plan = process.replaceSources(new DumAssetsExchange(List.of(fullExchange())));

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(repository);
        order.verify(repository).deleteAll();
        order.verify(repository).flush();
        order.verify(repository).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Docs");
        assertThat(saved.getValue().getId()).isNull();
        assertThat(plan.create()).containsExactly("Docs");
        assertThat(plan.remove()).containsExactly("Legacy");
    }

    @Test
    void replaceRefusesAFileWithAnInvalidNameBeforeDeletingAnything() {
        DumAssetsExchange exchange = new DumAssetsExchange(
                List.of(fullExchange().toBuilder().name("My Docs").build()));

        org.junit.jupiter.api.Assertions.assertThrows(DumSourceImportException.class,
                () -> process.replaceSources(exchange));

        verify(repository, never()).deleteAll();
        verify(repository, never()).save(any());
    }

    @Test
    void aDryRunNamesWhatAReplaceWouldDoAndWritesNothing() {
        when(repository.findAll()).thenReturn(List.of(sourceEntity(), sourceEntity().toBuilder().name("Legacy").build()));
        DumAssetsSourceExchange spaced = fullExchange().toBuilder().name("My Docs").build();
        DumAssetsSourceExchange fresh = fullExchange().toBuilder().name("Manuals").build();

        var plan = process.planFromFile(writeJson(new DumAssetsExchange(List.of(fullExchange(), fresh, spaced))));

        assertThat(plan.overwrite()).containsExactly("Docs");
        assertThat(plan.create()).containsExactly("Manuals");
        assertThat(plan.remove()).containsExactly("Legacy");
        assertThat(plan.invalid()).containsExactly("My Docs");
        verify(repository, never()).deleteAll();
        verify(repository, never()).save(any());
    }

    @Test
    void mergeRecreatesTheSourcesTheFileNamesAndKeepsTheOthers() {
        DumAssetsSource docs = sourceEntity();
        DumAssetsSource legacy = sourceEntity().toBuilder().id("a2").name("Legacy").build();
        when(repository.findAll()).thenReturn(List.of(docs, legacy));
        DumAssetsSourceExchange fresh = fullExchange().toBuilder().name("Manuals").build();

        var plan = process.mergeSources(new DumAssetsExchange(List.of(fullExchange(), fresh)));

        verify(repository).deleteAll(List.of(docs));
        verify(repository, never()).deleteAll();
        ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
        verify(repository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(DumAssetsSource::getName).containsExactly("Docs", "Manuals");
        assertThat(plan.overwrite()).containsExactly("Docs");
        assertThat(plan.create()).containsExactly("Manuals");
        assertThat(plan.remove()).isEmpty();
    }

    @Test
    void aMergeDryRunNeverRemoves() {
        when(repository.findAll()).thenReturn(List.of(sourceEntity().toBuilder().name("Legacy").build()));

        var plan = process.planFromFile(writeJson(new DumAssetsExchange(List.of(fullExchange()))),
                DumSourceImportMode.MERGE);

        assertThat(plan.create()).containsExactly("Docs");
        assertThat(plan.remove()).isEmpty();
    }

    @Test
    void aDryRunOfAnUnreadableFileIsRefused(@TempDir Path tempDir) throws Exception {
        Path broken = tempDir.resolve("export.json");
        Files.writeString(broken, "{ not json");
        File file = broken.toFile();

        org.junit.jupiter.api.Assertions.assertThrows(DumSourceImportException.class, () -> process.planFromFile(file));
    }

    @Test
    void replaceRefusesAnUnreadableFileInsteadOfSkippingIt(@TempDir Path tempDir) throws Exception {
        Path broken = tempDir.resolve("export.json");
        Files.writeString(broken, "{ not json");
        File file = broken.toFile();

        org.junit.jupiter.api.Assertions.assertThrows(DumSourceImportException.class,
                () -> process.importFromFile(file, DumSourceImportMode.REPLACE));

        verify(repository, never()).deleteAll();
    }

    @Test
    void aPlainExportJsonUploadImportsLikeItsZip(@TempDir Path tempDir) throws Exception {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try (AutoCloseable restore = () -> System.setProperty("user.dir", previousUserDir)) {
            when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
            byte[] json = JsonMapper.builder().build().writeValueAsBytes(
                    new DumAssetsExchange(List.of(fullExchange().toBuilder().id(null).build())));

            process.importFromMultipartFile(new NamedMultipartFile("export.json", json), DumSourceImportMode.ADD);

            ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
            verify(repository).save(saved.capture());
            assertThat(saved.getValue().getName()).isEqualTo("Docs");
        }
    }

    @Test
    void anUploadInNoAcceptedShapeIsRefusedEvenWhenAdding(@TempDir Path tempDir) {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try {
            NamedMultipartFile wrong = new NamedMultipartFile("export.json",
                    "{\"site\":\"Intranet\"}".getBytes(StandardCharsets.UTF_8));

            DumSourceImportException refused = org.junit.jupiter.api.Assertions.assertThrows(
                    DumSourceImportException.class,
                    () -> process.importFromMultipartFile(wrong, DumSourceImportMode.ADD));

            assertThat(refused.getMessage()).contains("nothing was imported");
            verify(repository, never()).save(any());
        } finally {
            System.setProperty("user.dir", previousUserDir);
        }
    }

    @Test
    void aSingleSourceObjectImportsAsThatSource(@TempDir Path tempDir) throws Exception {
        String previousUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toAbsolutePath().toString());
        try (AutoCloseable restore = () -> System.setProperty("user.dir", previousUserDir)) {
            when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
            byte[] single = JsonMapper.builder().build().writeValueAsBytes(fullExchange().toBuilder().id(null).build());

            process.importFromMultipartFile(new NamedMultipartFile("docs.json", single), DumSourceImportMode.ADD);

            ArgumentCaptor<DumAssetsSource> saved = ArgumentCaptor.forClass(DumAssetsSource.class);
            verify(repository).save(saved.capture());
            assertThat(saved.getValue().getName()).isEqualTo("Docs");
        }
    }

    @Test
    void importFromMultipartFileImportsFlatZip(@TempDir Path tempDir) throws Exception {
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        process.importFromMultipartFile(new InMemoryMultipartFile(buildZip(tempDir, false)));

        verify(repository).save(any(DumAssetsSource.class));
    }

    @Test
    void importFromMultipartFileImportsFolderWrappedZip(@TempDir Path tempDir) throws Exception {
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        process.importFromMultipartFile(new InMemoryMultipartFile(buildZip(tempDir, true)));

        verify(repository).save(any(DumAssetsSource.class));
    }

    /** Builds a ZIP holding export.json, either at the root or nested one folder deep. */
    private static byte[] buildZip(Path tempDir, boolean wrapped) throws Exception {
        DumAssetsSourceExchange entry = fullExchange().toBuilder().id(null).build();
        String json =
                JsonMapper.builder().build().writeValueAsString(new DumAssetsExchange(List.of(entry)));
        File contentRoot = new File(tempDir.toFile(), "zip-" + (wrapped ? "w" : "f"));
        File jsonDir = wrapped ? new File(contentRoot, "inner") : contentRoot;
        Files.createDirectories(jsonDir.toPath());
        Files.writeString(new File(jsonDir, "export.json").toPath(), json);
        File zipFile = new File(tempDir.toFile(), "assets-" + (wrapped ? "w" : "f") + ".zip");
        DumCommonsUtils.addFilesToZip(contentRoot, zipFile);
        return Files.readAllBytes(zipFile.toPath());
    }

    /** An upload with its own file name, so a {@code .json} name takes the plain-JSON path (D365). */
    private record NamedMultipartFile(String originalFilename, byte[] bytes) implements MultipartFile {
        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return "application/json";
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(File dest) throws java.io.IOException {
            Files.write(dest.toPath(), bytes);
        }
    }

    /** Minimal {@link MultipartFile} over an in-memory byte[] — avoids a spring-test dependency. */
    private record InMemoryMultipartFile(byte[] bytes) implements MultipartFile {
        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return "assets.zip";
        }

        @Override
        public String getContentType() {
            return "application/zip";
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public long getSize() {
            return bytes.length;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void transferTo(File dest) throws java.io.IOException {
            Files.write(dest.toPath(), bytes);
        }
    }

    private File writeJson(DumAssetsExchange exchange) {
        try {
            Path f = Files.createTempFile("assets-export", ".json");
            Files.writeString(f, JsonMapper.builder().build().writeValueAsString(exchange),
                    StandardCharsets.UTF_8);
            f.toFile().deleteOnExit();
            return f.toFile();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static DumAssetsSourceExchange fullExchange() {
        return DumAssetsSourceExchange.builder()
                .id("a1").name("Docs").description("Documents")
                .sourceDir("/data/docs").prefixFromReplace("/data").prefixToReplace("/cdn")
                .site("Intranet").locale("en_US").contentType("Document").chunk(50)
                .typeInId(true).fileSizeField("size").fileExtensionField("ext").contentField("body")
                .encoding("UTF-8").showOutput(false)
                .turSNSites(new HashSet<>(List.of("Docs"))).build();
    }

    private static DumAssetsSource sourceEntity() {
        return DumAssetsSource.builder()
                .id("a1").name("Docs").sourceDir("/data/docs").site("Intranet")
                .locale("en_US").contentType("Document").chunk(50).contentField("body")
                .turSNSites(new HashSet<>(List.of("Docs"))).build();
    }
}
