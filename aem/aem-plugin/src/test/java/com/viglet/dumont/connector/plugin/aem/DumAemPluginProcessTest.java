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

package com.viglet.dumont.connector.plugin.aem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.viglet.dumont.connector.aem.commons.bean.DumAemEvent;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.plugin.aem.api.DumAemPathList;
import com.viglet.dumont.connector.plugin.aem.api.DumAemAttributeIndex;
import com.viglet.dumont.connector.plugin.aem.command.IndexingCommand;
import com.viglet.dumont.connector.plugin.aem.command.IndexingCommandFactory;
import com.viglet.dumont.connector.plugin.aem.context.DumAemSession;
import com.viglet.dumont.connector.plugin.aem.executor.IndexingExecutor;
import com.viglet.dumont.connector.plugin.aem.handler.DependencyHandler;
import com.viglet.dumont.connector.plugin.aem.impl.DumAemPlugin;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemSource;
import com.viglet.dumont.connector.plugin.aem.service.DumAemSessionService;
import com.viglet.dumont.connector.plugin.aem.service.DumAemSourceService;

@ExtendWith(MockitoExtension.class)
@DisplayName("DumAemPluginProcess Tests")
class DumAemPluginProcessTest {

    @Mock
    private DumAemSourceService sourceService;

    @Mock
    private DumAemSessionService sessionService;

    @Mock
    private IndexingCommandFactory commandFactory;

    @Mock
    private IndexingExecutor executor;

    @Mock
    private DependencyHandler dependencyHandler;

    @Mock
    private DumAemPlugin aemPlugin;

    @Mock
    private DumConnectorRunStarter runStarter;

    @Mock
    private DumAemSource dumAemSource;

    @Mock
    private DumAemSession dumAemSession;

    @Mock
    private IndexingCommand indexingCommand;

    private DumAemPluginProcess dumAemPluginProcess;

    @BeforeEach
    void setUp() {
        dumAemPluginProcess = new DumAemPluginProcess(
                sourceService,
                sessionService,
                commandFactory,
                executor,
                dependencyHandler,
                aemPlugin,
                runStarter);
    }

    @Nested
    @DisplayName("indexAllById Tests")
    class IndexAllByIdTests {

        @Test
        @DisplayName("D381: a start by id runs the structured plugin through the run starter")
        void startsTheStructuredRunThroughTheRunStarter() {
            when(sourceService.getDumAemSourceById("source-123")).thenReturn(Optional.of(dumAemSource));
            when(dumAemSource.getName()).thenReturn("site");
            when(runStarter.startIndexAllInBackground(aemPlugin, "site")).thenReturn(RunStart.STARTED);

            assertEquals(Optional.of(RunStart.STARTED), dumAemPluginProcess.indexAllById("source-123"));
            verify(sessionService, never()).getDumAemSession(any(DumAemSource.class), any(Boolean.class));
        }

        @Test
        @DisplayName("D381: a start while a run holds the source reports it as already running")
        void reportsARunAlreadyHoldingTheSource() {
            when(sourceService.getDumAemSourceById("source-123")).thenReturn(Optional.of(dumAemSource));
            when(dumAemSource.getName()).thenReturn("site");
            when(runStarter.startIndexAllInBackground(aemPlugin, "site")).thenReturn(RunStart.ALREADY_RUNNING);

            assertEquals(Optional.of(RunStart.ALREADY_RUNNING), dumAemPluginProcess.indexAllById("source-123"));
        }

        @Test
        @DisplayName("An unknown id starts nothing")
        void anUnknownIdStartsNothing() {
            when(sourceService.getDumAemSourceById("non-existent-id")).thenReturn(Optional.empty());

            assertEquals(Optional.empty(), dumAemPluginProcess.indexAllById("non-existent-id"));
            verifyNoInteractions(runStarter);
        }
    }

    @Nested
    @DisplayName("Constructor Tests")
    class ConstructorTests {

        @Test
        @DisplayName("Should create instance with all dependencies")
        void shouldCreateInstanceWithAllDependencies() {
            DumAemPluginProcess process = new DumAemPluginProcess(
                    sourceService,
                    sessionService,
                    commandFactory,
                    executor,
                    dependencyHandler,
                    aemPlugin,
                    runStarter);

            assertNotNull(process);
        }
    }

    @Nested
    @DisplayName("sentToIndexStandalone Tests")
    class SentToIndexStandaloneTests {

        @Test
        @DisplayName("Should send paths to index in standalone mode")
        void shouldSendPathsToIndexStandalone() {
            String sourceName = "test-source";
            DumAemPathList pathList = DumAemPathList.builder()
                    .paths(List.of("/content/test/page1", "/content/test/page2"))
                    .event(DumAemEvent.INDEXING)
                    .recursive(false)
                    .build();

            when(sourceService.getDumAemSourceByName(sourceName))
                    .thenReturn(Optional.of(dumAemSource));
            when(sessionService.getDumAemSession(any(DumAemSource.class), any(DumAemPathList.class),
                    any(Boolean.class)))
                    .thenReturn(dumAemSession);
            when(commandFactory.createIndexPathsCommand(any(), any())).thenReturn(indexingCommand);

            dumAemPluginProcess.sentToIndexStandalone(sourceName, pathList);

            verify(sourceService).getDumAemSourceByName(sourceName);
        }

        @Test
        @DisplayName("Should not index when source not found")
        void shouldNotIndexWhenSourceNotFound() {
            String sourceName = "non-existent";
            DumAemPathList pathList = DumAemPathList.builder()
                    .paths(List.of("/content/test/page1"))
                    .event(DumAemEvent.INDEXING)
                    .recursive(false)
                    .build();

            when(sourceService.getDumAemSourceByName(sourceName))
                    .thenReturn(Optional.empty());

            dumAemPluginProcess.sentToIndexStandalone(sourceName, pathList);

            verify(commandFactory, never()).createIndexPathsCommand(any(), any());
        }

        @Test
        @DisplayName("Should ignore an empty path list")
        void shouldIgnoreEmptyPathList() {
            DumAemPathList pathList = DumAemPathList.builder()
                    .paths(List.of()).event(DumAemEvent.INDEXING).recursive(false).build();

            dumAemPluginProcess.sentToIndexStandalone("src", pathList);

            verify(sourceService, never()).getDumAemSourceByName(any());
        }

        @Test
        @DisplayName("Should resolve URLs to IDs before indexing")
        void shouldConvertUrlsToIds() {
            String sourceName = "test-source";
            DumAemPathList pathList = DumAemPathList.builder()
                    .attribute(DumAemAttributeIndex.URL)
                    .paths(List.of("http://aem/content/a.html"))
                    .event(DumAemEvent.INDEXING).recursive(false).build();
            when(sourceService.resolveIdFromUrl(sourceName, "http://aem/content/a.html"))
                    .thenReturn("/content/a");
            when(sourceService.getDumAemSourceByName(sourceName))
                    .thenReturn(Optional.of(dumAemSource));
            when(sessionService.getDumAemSession(any(DumAemSource.class), any(DumAemPathList.class),
                    any(Boolean.class))).thenReturn(dumAemSession);
            when(commandFactory.createIndexPathsCommand(any(), any())).thenReturn(indexingCommand);

            dumAemPluginProcess.sentToIndexStandalone(sourceName, pathList);

            verify(executor).executeStandalone(any(), any());
        }

        @Test
        @DisplayName("Should not index when no IDs resolve from URLs")
        void shouldNotIndexWhenNoIdsResolved() {
            String sourceName = "test-source";
            DumAemPathList pathList = DumAemPathList.builder()
                    .attribute(DumAemAttributeIndex.URL)
                    .paths(List.of("http://aem/content/missing.html"))
                    .event(DumAemEvent.INDEXING).recursive(false).build();
            when(sourceService.resolveIdFromUrl(sourceName, "http://aem/content/missing.html"))
                    .thenReturn(null);

            dumAemPluginProcess.sentToIndexStandalone(sourceName, pathList);

            verify(sourceService, never()).getDumAemSourceByName(any());
        }
    }
}
