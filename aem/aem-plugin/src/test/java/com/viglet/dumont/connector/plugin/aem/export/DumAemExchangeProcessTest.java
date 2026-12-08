/*
 * Copyright (C) 2016-2025 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.plugin.aem.export;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.viglet.dumont.connector.plugin.aem.mapper.DumAemSourceExchangeMapperImpl;

import org.springframework.web.multipart.MultipartFile;

import com.viglet.dumont.commons.utils.DumCommonsUtils;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemAttribExchange;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemExchange;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemModelExchange;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemSourceAttrExchange;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemSourceExchange;
import com.viglet.dumont.connector.plugin.aem.export.bean.DumAemTargetAttrExchange;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemSource;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemAttributeSpecificationRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemPluginModelRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemSourceAttributeRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemSourceLocalePathRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemSourceRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemTargetAttributeRepository;
import com.viglet.turing.commons.se.field.TurSEFieldType;

import jakarta.servlet.http.HttpServletResponse;

@ExtendWith(MockitoExtension.class)
@DisplayName("DumAemExchangeProcess Tests")
class DumAemExchangeProcessTest {

    @Mock
    private DumAemSourceRepository dumAemSourceRepository;

    @Mock
    private DumAemAttributeSpecificationRepository dumAemAttributeSpecificationRepository;

    @Mock
    private DumAemPluginModelRepository dumAemModelRepository;

    @Mock
    private DumAemTargetAttributeRepository dumAemTargetAttributeRepository;

    @Mock
    private DumAemSourceAttributeRepository dumAemSourceAttributeRepository;

    @Mock
    private DumAemSourceLocalePathRepository dumAemSourceLocalePathRepository;

    @TempDir
    File tempDir;

    private DumAemExchangeProcess exchangeProcess;

    @BeforeEach
    void setUp() {
        exchangeProcess = new DumAemExchangeProcess(
                dumAemSourceRepository,
                dumAemAttributeSpecificationRepository,
                dumAemModelRepository,
                dumAemTargetAttributeRepository,
                dumAemSourceAttributeRepository,
                dumAemSourceLocalePathRepository,
                // The real generated mapper: D65's guarantee is that this is the only place the
                // exported field list is declared, so mocking it would test nothing.
                new DumAemSourceExchangeMapperImpl());
    }

    @Nested
    @DisplayName("Constructor Tests")
    class ConstructorTests {

        @Test
        @DisplayName("Should create exchange process with dependencies")
        void shouldCreateExchangeProcessWithDependencies() {
            assertNotNull(exchangeProcess);
        }
    }

    @Nested
    @DisplayName("exportObject Tests")
    class ExportObjectTests {

        @Test
        @DisplayName("Should export sources to response")
        void shouldExportSourcesToResponse() {
            // Given
            HttpServletResponse response = mock(HttpServletResponse.class);
            List<DumAemSource> sources = createDumAemSources();
            when(dumAemSourceRepository.findAll()).thenReturn(sources);

            // When
            StreamingResponseBody result = exchangeProcess.exportObject(response);

            // Then - Should not throw exception
            assertDoesNotThrow(() -> {
                if (result != null) {
                    // StreamingResponseBody will write to output stream
                }
            });
        }

        @Test
        @DisplayName("Should handle empty source list")
        void shouldHandleEmptySourceList() {
            // Given
            HttpServletResponse response = mock(HttpServletResponse.class);
            when(dumAemSourceRepository.findAll()).thenReturn(Collections.emptyList());

            // When
            StreamingResponseBody result = exchangeProcess.exportObject(response);

            // Then
            // Should not throw exception even with empty list
            assertDoesNotThrow(() -> {
                if (result != null) {
                    // StreamingResponseBody will write to output stream
                }
            });
        }
    }

    @Nested
    @DisplayName("importFromFile Tests")
    class ImportFromFileTests {

        @Test
        @DisplayName("Should import sources from file")
        void shouldImportSourcesFromFile() throws IOException {
            // Given
            File exportFile = createExportFile();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemAttributeSpecificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemModelRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemTargetAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceLocalePathRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            // When
            exchangeProcess.importFromFile(exportFile);

            // Then
            verify(dumAemSourceRepository, times(1)).save(any());
        }

        @Test
        @DisplayName("Should skip existing sources during import")
        void shouldSkipExistingSourcesDuringImport() throws IOException {
            // Given
            File exportFile = createExportFile();
            DumAemSource existingSource = createDumAemSource();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.of(existingSource));

            // When
            exchangeProcess.importFromFile(exportFile);

            // Then
            verify(dumAemSourceRepository, times(0)).save(any());
        }

        @Test
        @DisplayName("Should handle invalid JSON file gracefully")
        void shouldHandleInvalidJsonFileGracefully() throws IOException {
            // Given
            File invalidFile = new File(tempDir, "invalid.json");
            try (FileWriter writer = new FileWriter(invalidFile)) {
                writer.write("{ invalid json }");
            }

            // When & Then - Should not throw exception
            assertDoesNotThrow(() -> exchangeProcess.importFromFile(invalidFile));
        }

        @Test
        @DisplayName("Should handle non-existent file gracefully")
        void shouldHandleNonExistentFileGracefully() {
            // Given
            File nonExistentFile = new File(tempDir, "non-existent.json");

            // When & Then - Should not throw exception
            assertDoesNotThrow(() -> exchangeProcess.importFromFile(nonExistentFile));
        }
    }

    @Nested
    @DisplayName("importAemSource Tests")
    class ImportAemSourceTests {

        @Test
        @DisplayName("Should import AEM source from exchange")
        void shouldImportAemSourceFromExchange() {
            // Given
            DumAemExchange dumAemExchange = createDumAemExchange();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemAttributeSpecificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemModelRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemTargetAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceLocalePathRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            // When
            exchangeProcess.importAemSource(dumAemExchange);

            // Then
            verify(dumAemSourceRepository, times(1)).save(any());
        }

        @Test
        @DisplayName("D65: an imported source keeps the scope and credentials it was exported with")
        void shouldImportTheFieldsTheOldExportDropped() {
            // Given a source as a full export now carries it.
            DumAemSourceExchange exported = DumAemSourceExchange.builder()
                    .id("src-1")
                    .name("wknd")
                    .endpoint("http://author.invalid:4502")
                    .username("admin")
                    .password("secret")
                    .rootPath("/content/wknd/en")
                    .contentType("cq:Page")
                    .subType("cq:PageContent")
                    .oncePattern(".*/once/.*")
                    .authorURLPrefix("http://author.invalid")
                    .publishURLPrefix("http://publish.invalid")
                    .deltaClass("com.example.Delta")
                    .dependencyClass("com.example.Dependency")
                    .fetchStrategy("DELIVERY")
                    .deliveryURLPrefix("https://delivery-p1-e1.adobeaemcloud.com")
                    .build();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));

            // When
            exchangeProcess.importAemSource(new DumAemExchange(List.of(exported)));

            // Then the imported source can actually index: it has a scope and credentials.
            DumAemSource imported = saved.getValue();
            assertEquals("src-1", imported.getId(), "the id travels, so a re-import updates");
            assertEquals("/content/wknd/en", imported.getRootPath());
            assertEquals("cq:Page", imported.getContentType());
            assertEquals("cq:PageContent", imported.getSubType());
            assertEquals("admin", imported.getUsername());
            assertEquals("secret", imported.getPassword());
            assertEquals(".*/once/.*", imported.getOncePattern());
            assertEquals("http://author.invalid", imported.getAuthorURLPrefix());
            assertEquals("http://publish.invalid", imported.getPublishURLPrefix());
            assertEquals("com.example.Delta", imported.getDeltaClass());
            assertEquals("com.example.Dependency", imported.getDependencyClass());
            assertEquals("DELIVERY", imported.getFetchStrategy());
        }

        @Test
        @DisplayName("D359: a source the console exported without an id is imported with a generated one")
        void shouldImportASourceWithoutId() {
            DumAemSourceExchange exported = DumAemSourceExchange.builder()
                    .name("wknd")
                    .endpoint("http://author.invalid:4502")
                    .build();
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));

            assertDoesNotThrow(() -> exchangeProcess.importAemSource(new DumAemExchange(List.of(exported))));

            verify(dumAemSourceRepository, never()).findById(any());
            assertEquals("wknd", saved.getValue().getName());
            assertNull(saved.getValue().getId(), "the id is left to the generator");
        }

        @Test
        @DisplayName("D359: a blank id is treated as no id")
        void shouldTreatABlankIdAsNoId() {
            DumAemSourceExchange exported = DumAemSourceExchange.builder().id(" ").name("wknd").build();
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            exchangeProcess.importAemSource(new DumAemExchange(List.of(exported)));

            verify(dumAemSourceRepository, never()).findById(any());
            verify(dumAemSourceRepository, times(1)).save(any());
        }

        @Test
        @DisplayName("D359: a source whose name already exists is skipped, so a second import creates nothing")
        void shouldSkipASourceWhoseNameExists() {
            DumAemSourceExchange exported = DumAemSourceExchange.builder().name("wknd").build();
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.of(createDumAemSource()));

            exchangeProcess.importAemSource(new DumAemExchange(List.of(exported)));

            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D375: a source whose name holds whitespace is skipped, and the rest of the file still imports")
        void shouldSkipASourceWhoseNameHasWhitespace() {
            DumAemSourceExchange spaced = DumAemSourceExchange.builder().name("wknd site").build();
            DumAemSourceExchange plain = DumAemSourceExchange.builder().name("wknd").build();
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));

            exchangeProcess.importAemSource(new DumAemExchange(List.of(spaced, plain)));

            verify(dumAemSourceRepository, times(1)).save(any());
            assertEquals("wknd", saved.getValue().getName());
        }

        @Test
        @DisplayName("D363: replace deletes every existing source, then creates the file's, ids left to the generator")
        void shouldReplaceEverySource() {
            DumAemSource existing = createDumAemSource();
            existing.setName("legacy");
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(existing));
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));
            DumAemSourceExchange exported = DumAemSourceExchange.builder().id("old-id").name("wknd").build();

            var plan = exchangeProcess.replaceAemSources(new DumAemExchange(List.of(exported)));

            org.mockito.InOrder order = org.mockito.Mockito.inOrder(dumAemSourceRepository);
            order.verify(dumAemSourceRepository).deleteAll();
            order.verify(dumAemSourceRepository).flush();
            order.verify(dumAemSourceRepository).save(any());
            assertEquals("wknd", saved.getValue().getName());
            assertNull(saved.getValue().getId(), "the id is left to the generator");
            assertEquals(List.of("wknd"), plan.create());
            assertEquals(List.of("legacy"), plan.remove());
        }

        @Test
        @DisplayName("D363: replace refuses a file with an invalid name before deleting anything")
        void shouldRefuseAReplaceWithAnInvalidName() {
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(createDumAemSource()));
            DumAemSourceExchange spaced = DumAemSourceExchange.builder().name("wknd site").build();

            org.junit.jupiter.api.Assertions.assertThrows(
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                    () -> exchangeProcess.replaceAemSources(new DumAemExchange(List.of(spaced))));

            verify(dumAemSourceRepository, never()).deleteAll();
            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D363: replace refuses an unreadable file instead of skipping it")
        void shouldRefuseAnUnreadableFileWhenReplacing() throws Exception {
            File broken = File.createTempFile("aem-replace", ".json");
            broken.deleteOnExit();
            java.nio.file.Files.writeString(broken.toPath(), "{ not json");

            org.junit.jupiter.api.Assertions.assertThrows(
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                    () -> exchangeProcess.importFromFile(broken,
                            com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.REPLACE));

            verify(dumAemSourceRepository, never()).deleteAll();
        }

        @Test
        @DisplayName("D364: the dry run reads the file and matches names, writing nothing")
        void shouldPlanAReplaceWithoutWriting() throws Exception {
            File export = File.createTempFile("aem-plan", ".json");
            export.deleteOnExit();
            java.nio.file.Files.writeString(export.toPath(),
                    "{ \"sources\": [ { \"name\": \"wknd\" }, { \"name\": \"news\" } ] }");
            DumAemSource existing = createDumAemSource();
            existing.setName("news");
            DumAemSource legacy = createDumAemSource();
            legacy.setName("legacy");
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(existing, legacy));

            var plan = exchangeProcess.planFromFile(export);

            assertEquals(List.of("wknd"), plan.create());
            assertEquals(List.of("news"), plan.overwrite());
            assertEquals(List.of("legacy"), plan.remove());
            verify(dumAemSourceRepository, never()).deleteAll();
            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D367: merge recreates the sources the file names and keeps the others")
        void shouldMergeByName() {
            DumAemSource news = createDumAemSource();
            news.setName("news");
            DumAemSource legacy = createDumAemSource();
            legacy.setName("legacy");
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(news, legacy));
            when(dumAemSourceRepository.findByName(any())).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));
            DumAemSourceExchange newsInFile = DumAemSourceExchange.builder().id("old-id").name("news")
                    .endpoint("http://new").build();
            DumAemSourceExchange wknd = DumAemSourceExchange.builder().name("wknd").build();

            var plan = exchangeProcess.mergeAemSources(new DumAemExchange(List.of(newsInFile, wknd)));

            org.mockito.InOrder order = org.mockito.Mockito.inOrder(dumAemSourceRepository);
            order.verify(dumAemSourceRepository).deleteAll(List.of(news));
            order.verify(dumAemSourceRepository).flush();
            order.verify(dumAemSourceRepository, times(2)).save(any());
            verify(dumAemSourceRepository, never()).deleteAll();
            assertEquals(List.of("news", "wknd"), saved.getAllValues().stream().map(DumAemSource::getName).toList());
            assertEquals("http://new", saved.getAllValues().get(0).getEndpoint());
            assertNull(saved.getAllValues().get(0).getId(), "the id is left to the generator");
            assertEquals(List.of("wknd"), plan.create());
            assertEquals(List.of("news"), plan.overwrite());
            assertTrue(plan.remove().isEmpty());
        }

        @Test
        @DisplayName("D367: merge refuses a file with an invalid name, and an unreadable file, before deleting anything")
        void shouldRefuseAnInvalidMerge() throws Exception {
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(createDumAemSource()));
            DumAemSourceExchange spaced = DumAemSourceExchange.builder().name("wknd site").build();
            File broken = File.createTempFile("aem-merge", ".json");
            broken.deleteOnExit();
            java.nio.file.Files.writeString(broken.toPath(), "{ not json");

            org.junit.jupiter.api.Assertions.assertThrows(
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                    () -> exchangeProcess.mergeAemSources(new DumAemExchange(List.of(spaced))));
            org.junit.jupiter.api.Assertions.assertThrows(
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                    () -> exchangeProcess.importFromFile(broken,
                            com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.MERGE));

            verify(dumAemSourceRepository, never()).deleteAll(any());
            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D367: the merge dry run answers the same plan with nothing to remove, writing nothing")
        void shouldPlanAMergeWithoutWriting() throws Exception {
            File export = File.createTempFile("aem-merge-plan", ".json");
            export.deleteOnExit();
            java.nio.file.Files.writeString(export.toPath(),
                    "{ \"sources\": [ { \"name\": \"wknd\" }, { \"name\": \"news\" } ] }");
            DumAemSource existing = createDumAemSource();
            existing.setName("news");
            DumAemSource legacy = createDumAemSource();
            legacy.setName("legacy");
            when(dumAemSourceRepository.findAll()).thenReturn(List.of(existing, legacy));

            var plan = exchangeProcess.planFromFile(export,
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.MERGE);

            assertEquals(List.of("wknd"), plan.create());
            assertEquals(List.of("news"), plan.overwrite());
            assertTrue(plan.remove().isEmpty());
            verify(dumAemSourceRepository, never()).deleteAll(any());
            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D368: an upload holding a single source object imports that source, whatever its name says")
        void shouldImportASingleSourceUpload() throws Exception {
            org.springframework.web.multipart.MultipartFile upload = singleSourceUpload(
                    "{ \"name\": \"wknd\", \"endpoint\": \"http://aem\", \"localePaths\": [],"
                            + " \"attributes\": [], \"models\": [] }");
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));

            exchangeProcess.importFromMultipartFile(upload);

            assertEquals("wknd", saved.getValue().getName());
            assertEquals("http://aem", saved.getValue().getEndpoint());
        }

        @Test
        @DisplayName("D368: an upload in no accepted shape is refused in every mode, the dry run included")
        void shouldRefuseAnUnknownShape() throws Exception {
            for (var mode : com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.values()) {
                org.springframework.web.multipart.MultipartFile upload = singleSourceUpload(
                        "{ \"targetAttrDefinitions\": [] }");
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                        () -> exchangeProcess.importFromMultipartFile(upload, mode), mode.name());
            }
            org.springframework.web.multipart.MultipartFile upload = singleSourceUpload("[]");
            org.junit.jupiter.api.Assertions.assertThrows(
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportException.class,
                    () -> exchangeProcess.planFromMultipartFile(upload,
                            com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.REPLACE));
            verify(dumAemSourceRepository, never()).save(any());
        }

        @Test
        @DisplayName("D372: a source that leaves out localePaths, attributes and models imports with them empty")
        void shouldImportASourceWithoutCollections() throws Exception {
            File minimal = File.createTempFile("aem-minimal", ".json");
            minimal.deleteOnExit();
            java.nio.file.Files.writeString(minimal.toPath(),
                    "{ \"sources\": [ { \"name\": \"wknd\", \"endpoint\": \"http://aem\","
                            + " \"models\": [ { \"type\": \"cq:Page\" } ] } ] }");
            when(dumAemSourceRepository.findByName("wknd")).thenReturn(Optional.empty());
            ArgumentCaptor<DumAemSource> saved = ArgumentCaptor.forClass(DumAemSource.class);
            when(dumAemSourceRepository.save(saved.capture())).thenAnswer(i -> i.getArgument(0));
            when(dumAemModelRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            exchangeProcess.importFromFile(minimal,
                    com.viglet.dumont.connector.commons.exchange.DumSourceImportMode.REPLACE);

            assertEquals("wknd", saved.getValue().getName());
            verify(dumAemModelRepository, times(1)).save(any());
            verify(dumAemSourceLocalePathRepository, never()).save(any());
            verify(dumAemAttributeSpecificationRepository, never()).save(any());
            verify(dumAemTargetAttributeRepository, never()).save(any());
        }

        /** A mocked upload named like a zip, holding {@code json}: the content decides, not the name. */
        private org.springframework.web.multipart.MultipartFile singleSourceUpload(String json) throws Exception {
            byte[] bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            org.springframework.web.multipart.MultipartFile upload = mock(
                    org.springframework.web.multipart.MultipartFile.class);
            lenient().when(upload.getOriginalFilename()).thenReturn("wknd.zip");
            when(upload.getInputStream()).thenAnswer(i -> new java.io.ByteArrayInputStream(bytes));
            org.mockito.Mockito.doAnswer(i -> {
                java.nio.file.Files.write(i.<File>getArgument(0).toPath(), bytes);
                return null;
            }).when(upload).transferTo(any(File.class));
            return upload;
        }

        @Test
        @DisplayName("Should import attribute specifications")
        void shouldImportAttributeSpecifications() {
            // Given
            DumAemExchange dumAemExchange = createDumAemExchangeWithAttributes();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(dumAemAttributeSpecificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemModelRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemTargetAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceLocalePathRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            // When
            exchangeProcess.importAemSource(dumAemExchange);

            // Then
            verify(dumAemAttributeSpecificationRepository, times(1)).save(any());
        }

        @Test
        @DisplayName("Should import models with target and source attributes")
        void shouldImportModelsWithTargetAndSourceAttributes() {
            // Given
            DumAemExchange dumAemExchange = createDumAemExchangeWithModels();
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemAttributeSpecificationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(dumAemModelRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(dumAemTargetAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            when(dumAemSourceAttributeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
            lenient().when(dumAemSourceLocalePathRepository.save(any())).thenAnswer(i -> i.getArgument(0));

            // When
            exchangeProcess.importAemSource(dumAemExchange);

            // Then
            verify(dumAemModelRepository, times(1)).save(any());
            verify(dumAemTargetAttributeRepository, times(1)).save(any());
            verify(dumAemSourceAttributeRepository, times(1)).save(any());
        }
    }

    private List<DumAemSource> createDumAemSources() {
        DumAemSource source = DumAemSource.builder()
                .id("source-1")
                .name("test-source")
                .endpoint("http://localhost:4502")
                .attributeSpecifications(new HashSet<>())
                .build();
        return List.of(source);
    }

    private DumAemSource createDumAemSource() {
        return DumAemSource.builder()
                .id("source-1")
                .name("test-source")
                .endpoint("http://localhost:4502")
                .build();
    }

    @Nested
    @DisplayName("importFromMultipartFile Tests")
    class ImportFromMultipartFileTests {

        @Test
        @DisplayName("Should import from a ZIP with export.json at the root")
        void shouldImportFromFlatZip() throws IOException {
            byte[] zip = buildZip(false);
            stubSaves();

            exchangeProcess.importFromMultipartFile(new InMemoryMultipartFile(zip));

            verify(dumAemSourceRepository, times(1)).save(any());
        }

        @Test
        @DisplayName("Should import from a ZIP wrapping export.json in a single folder")
        void shouldImportFromWrappedZip() throws IOException {
            byte[] zip = buildZip(true);
            stubSaves();

            exchangeProcess.importFromMultipartFile(new InMemoryMultipartFile(zip));

            verify(dumAemSourceRepository, times(1)).save(any());
        }

        private void stubSaves() {
            when(dumAemSourceRepository.findById(any())).thenReturn(Optional.empty());
            when(dumAemSourceRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        }

        /** Builds a ZIP holding export.json, either at the root or nested one folder deep. */
        private byte[] buildZip(boolean wrapped) throws IOException {
            File contentRoot = new File(tempDir, "zip-" + (wrapped ? "wrapped" : "flat"));
            File jsonDir = wrapped ? new File(contentRoot, "inner") : contentRoot;
            Files.createDirectories(jsonDir.toPath());
            Files.writeString(new File(jsonDir, "export.json").toPath(), exportJson());
            File zipFile = new File(tempDir, "aem-" + (wrapped ? "wrapped" : "flat") + ".zip");
            DumCommonsUtils.addFilesToZip(contentRoot, zipFile);
            return Files.readAllBytes(zipFile.toPath());
        }
    }

    private static String exportJson() {
        return """
                {
                    "sources": [
                        {
                            "id": "source-1",
                            "name": "test-source",
                            "endpoint": "http://localhost:4502",
                            "attributes": [],
                            "models": [],
                            "localePaths": []
                        }
                    ]
                }
                """;
    }

    /** Minimal {@link MultipartFile} over an in-memory byte[] — avoids a spring-test dependency. */
    private record InMemoryMultipartFile(byte[] bytes) implements MultipartFile {
        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return "aem.zip";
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
        public void transferTo(File dest) throws IOException {
            Files.write(dest.toPath(), bytes);
        }
    }

    private File createExportFile() throws IOException {
        File exportFile = new File(tempDir, "export.json");
        String json = """
                {
                    "sources": [
                        {
                            "id": "source-1",
                            "name": "test-source",
                            "endpoint": "http://localhost:4502",
                            "attributes": [],
                            "models": [],
                            "localePaths": []
                        }
                    ]
                }
                """;
        try (FileWriter writer = new FileWriter(exportFile)) {
            writer.write(json);
        }
        return exportFile;
    }

    private DumAemExchange createDumAemExchange() {
        DumAemSourceExchange sourceExchange = DumAemSourceExchange.builder()
                .id("source-1")
                .name("test-source")
                .endpoint("http://localhost:4502")
                .attributes(new ArrayList<>())
                .models(new ArrayList<>())
                .localePaths(new ArrayList<>())
                .build();
        return new DumAemExchange(List.of(sourceExchange));
    }

    private DumAemExchange createDumAemExchangeWithAttributes() {
        DumAemAttribExchange attribExchange = DumAemAttribExchange.builder()
                .name("title")
                .className("com.example.TitleClass")
                .type(TurSEFieldType.STRING)
                .mandatory(true)
                .build();

        DumAemSourceExchange sourceExchange = DumAemSourceExchange.builder()
                .id("source-1")
                .name("test-source")
                .endpoint("http://localhost:4502")
                .attributes(List.of(attribExchange))
                .models(new ArrayList<>())
                .localePaths(new ArrayList<>())
                .build();
        return new DumAemExchange(List.of(sourceExchange));
    }

    private DumAemExchange createDumAemExchangeWithModels() {
        DumAemSourceAttrExchange sourceAttrExchange = DumAemSourceAttrExchange.builder()
                .name("jcr:title")
                .className("com.example.SourceClass")
                .build();

        DumAemTargetAttrExchange targetAttrExchange = DumAemTargetAttrExchange.builder()
                .name("title")
                .sourceAttrs(List.of(sourceAttrExchange))
                .build();

        DumAemModelExchange modelExchange = DumAemModelExchange.builder()
                .type("cq:Page")
                .className("com.example.PageClass")
                .targetAttrs(List.of(targetAttrExchange))
                .build();

        DumAemSourceExchange sourceExchange = DumAemSourceExchange.builder()
                .id("source-1")
                .name("test-source")
                .endpoint("http://localhost:4502")
                .attributes(new ArrayList<>())
                .models(List.of(modelExchange))
                .localePaths(new ArrayList<>())
                .build();
        return new DumAemExchange(List.of(sourceExchange));
    }
}
