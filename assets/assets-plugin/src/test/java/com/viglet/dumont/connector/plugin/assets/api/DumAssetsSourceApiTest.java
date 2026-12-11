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

package com.viglet.dumont.connector.plugin.assets.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import com.viglet.dumont.connector.commons.exchange.DumSourceImportException;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportMode;
import com.viglet.dumont.connector.commons.exchange.DumSourceReplacePlan;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.plugin.assets.DumAssetsPluginProcess;
import com.viglet.dumont.connector.plugin.assets.api.dto.DumAssetsSourceRequest;
import com.viglet.dumont.connector.plugin.assets.export.DumAssetsExchangeProcess;
import com.viglet.dumont.connector.plugin.assets.persistence.model.DumAssetsSource;
import com.viglet.dumont.connector.plugin.assets.persistence.repository.DumAssetsSourceRepository;

@ExtendWith(MockitoExtension.class)
class DumAssetsSourceApiTest {

    @Mock
    private DumAssetsSourceRepository repository;
    @Mock
    private DumAssetsPluginProcess pluginProcess;
    @Mock
    private DumAssetsExchangeProcess exchangeProcess;

    private DumAssetsSourceApi api;

    @BeforeEach
    void setUp() {
        api = new DumAssetsSourceApi(repository, pluginProcess, exchangeProcess);
    }

    @Test
    void listReturnsAll() {
        when(repository.findAll()).thenReturn(List.of(new DumAssetsSource()));
        assertThat(api.list()).hasSize(1);
    }

    @Test
    void structureReturnsDefaults() {
        DumAssetsSource s = api.structure();
        assertThat(s.getLocale()).isEqualTo("en_US");
        assertThat(s.getContentType()).isEqualTo("Static File");
        assertThat(s.getChunk()).isEqualTo(100);
    }

    @Test
    void getReturnsExistingOrEmpty() {
        when(repository.findById("a"))
                .thenReturn(Optional.of(DumAssetsSource.builder().name("Docs").build()));
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThat(api.get("a").getName()).isEqualTo("Docs");
        assertThat(api.get("missing").getName()).isNull();
    }

    @Test
    void updateRejectsMismatchedId() {
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setId("other");
        assertThat(api.update("a", req).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(repository, never()).save(any());
    }

    @Test
    void updateAppliesFieldsWhenFound() {
        DumAssetsSource existing = DumAssetsSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setName("Renamed");
        req.setSourceDir("/x");

        ResponseEntity<DumAssetsSource> response = api.update("a", req);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getName()).isEqualTo("Renamed");
        assertThat(existing.getSourceDir()).isEqualTo("/x");
    }

    @Test
    void updateReturnsNotFoundWhenMissing() {
        when(repository.findById("a")).thenReturn(Optional.empty());
        assertThat(api.update("a", new DumAssetsSourceRequest()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void deleteReturnsTrueWhenPresentFalseOtherwise() {
        DumAssetsSource existing = DumAssetsSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThat(api.delete("a")).isTrue();
        verify(repository).delete(existing);
        assertThat(api.delete("missing")).isFalse();
    }

    @Test
    void createCreatesAndSaves() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setName("New");

        assertThat(api.create(req).getName()).isEqualTo("New");
        verify(repository).save(any(DumAssetsSource.class));
    }

    @Test
    void aNameWithWhitespaceIsRefusedOnCreateAndUpdate() {
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setName("my source");

        assertThatThrownBy(() -> api.create(req)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> api.update("a", req)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(repository, never()).save(any());
    }

    @Test
    void ocrSettingsAreStoredAndABlankLanguageIsUnset() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setOcrInlineImages(true);
        req.setOcrLanguage(" por+eng ");
        req.setOcrDpi(300);
        req.setOcrMinCharsPerPage(40);
        req.setOcrMaxUnmappedCharsPerPage(5f);

        DumAssetsSource saved = api.create(req);

        assertThat(saved.getOcrInlineImages()).isTrue();
        assertThat(saved.getOcrLanguage()).isEqualTo("por+eng");
        assertThat(saved.getOcrDpi()).isEqualTo(300);
        assertThat(saved.getOcrMinCharsPerPage()).isEqualTo(40);
        assertThat(saved.getOcrMaxUnmappedCharsPerPage()).isEqualTo(5f);

        req.setOcrLanguage("   ");
        assertThat(api.create(req).getOcrLanguage()).isNull();
    }

    @Test
    void aBadOcrValueIsRefusedWith400NamingIt() {
        DumAssetsSourceRequest req = new DumAssetsSourceRequest();
        req.setOcrDpi(5000);

        assertThatThrownBy(() -> api.create(req))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getReason()).contains("5000");
                });
        verify(repository, never()).save(any());
    }

    @Test
    void indexAllDelegates() {
        when(pluginProcess.indexAllById("a")).thenReturn(Optional.of(RunStart.STARTED));
        assertThat(api.indexAll("a").getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(pluginProcess).indexAllById("a");
    }

    @Test
    void indexAllAnswersConflictWhileARunHoldsTheSourceAndNotFoundForAnUnknownId() {
        when(pluginProcess.indexAllById("busy")).thenReturn(Optional.of(RunStart.ALREADY_RUNNING));
        when(pluginProcess.indexAllById("ghost")).thenReturn(Optional.empty());

        assertThat(api.indexAll("busy").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(api.indexAll("ghost").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void exportAndImportDelegate() {
        api.export(null);
        verify(exchangeProcess).exportObject(null);
        assertThat(api.importSources(null, null, false).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(exchangeProcess).importFromMultipartFile(null, DumSourceImportMode.ADD);
    }

    @Test
    void importInReplaceModeDelegatesTheMode() {
        assertThat(api.importSources(null, "replace", false).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(exchangeProcess).importFromMultipartFile(null, DumSourceImportMode.REPLACE);
    }

    @Test
    void aDryRunAnswersThePlanAndWritesNothing() {
        DumSourceReplacePlan plan = new DumSourceReplacePlan(List.of("Docs"), List.of(), List.of("Legacy"), List.of());
        when(exchangeProcess.planFromMultipartFile(null, DumSourceImportMode.REPLACE)).thenReturn(plan);

        ResponseEntity<Object> response = api.importSources(null, "replace", true);

        assertThat(response.getBody()).isEqualTo(plan);
        verify(exchangeProcess, never()).importFromMultipartFile(any(), any());
    }

    @Test
    void aDryRunOfAnAddImportAnswers400() {
        assertThatThrownBy(() -> api.importSources(null, "add", true))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(exchangeProcess, never()).planFromMultipartFile(any(), any());
    }

    @Test
    void aRefusedImportAndAnUnknownModeAnswer400() {
        doThrow(new DumSourceImportException("refused")).when(exchangeProcess)
                .importFromMultipartFile(null, DumSourceImportMode.REPLACE);

        assertThatThrownBy(() -> api.importSources(null, "replace", false))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> api.importSources(null, "upsert", false))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
