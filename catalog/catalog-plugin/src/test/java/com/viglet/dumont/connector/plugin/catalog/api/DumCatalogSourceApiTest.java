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

package com.viglet.dumont.connector.plugin.catalog.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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

import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import com.viglet.dumont.connector.commons.spi.structured.parity.DumParityCriteria;
import com.viglet.dumont.connector.commons.spi.structured.parity.DumParityReport;
import com.viglet.dumont.connector.plugin.catalog.DumCatalogIndexer;
import com.viglet.dumont.connector.plugin.catalog.api.dto.DumCatalogSourceRequest;
import com.viglet.dumont.connector.plugin.catalog.export.DumCatalogExchangeProcess;
import com.viglet.dumont.connector.plugin.catalog.migration.DumCatalogParityService;
import com.viglet.dumont.connector.plugin.catalog.persistence.model.DumCatalogSource;
import com.viglet.dumont.connector.plugin.catalog.persistence.repository.DumCatalogSourceRepository;

@ExtendWith(MockitoExtension.class)
class DumCatalogSourceApiTest {

    @Mock
    private DumCatalogSourceRepository repository;
    @Mock
    private DumCatalogIndexer indexer;
    @Mock
    private DumCatalogExchangeProcess exchangeProcess;
    @Mock
    private DumCatalogParityService parityService;

    private DumCatalogSourceApi api;

    @BeforeEach
    void setUp() {
        api = new DumCatalogSourceApi(repository, indexer, exchangeProcess, parityService);
    }

    @Test
    void listAndStructure() {
        when(repository.findAll()).thenReturn(List.of(new DumCatalogSource()));
        assertThat(api.catalogSourceList()).hasSize(1);
        assertThat(api.catalogSourceStructure().getLocale()).isEqualTo("pt_BR");
    }

    @Test
    void getReturnsExistingOrEmpty() {
        when(repository.findById("a"))
                .thenReturn(Optional.of(DumCatalogSource.builder().name("UFRJ").build()));
        when(repository.findById("missing")).thenReturn(Optional.empty());
        assertThat(api.catalogSourceGet("a").getName()).isEqualTo("UFRJ");
        assertThat(api.catalogSourceGet("missing").getName()).isNull();
    }

    @Test
    void updateRejectsMismatchedId() {
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setId("other");
        assertThat(api.catalogSourceUpdate("a", req).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        verify(repository, never()).save(any());
    }

    @Test
    void createRefusesAJsonApiManifestThatCannotRun() {
        // D92: a manifest is checked on save, not discovered broken on the first crawl.
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("jobs");
        req.setJsonApiManifest("""
                {"name": "jobs", "request": {"url": "https://api.example/jobs?key={secret:key}"},
                 "id": "id", "fields": [{"name": "title"}]}
                """);

        org.springframework.web.server.ResponseStatusException e = org.junit.jupiter.api.Assertions
                .assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> api.catalogSourceAdd(req));
        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(e.getReason()).contains("[key]");
        verify(repository, never()).save(any());

        req.setJsonApiSecrets("{\"key\": \"k\"}");
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        assertThat(api.catalogSourceAdd(req).getJsonApiSecrets()).isEqualTo("{\"key\": \"k\"}");
    }

    @Test
    void updateAppliesFieldsAndSites() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("UFRJ");
        req.setCatalogUrl("https://x/c.json");
        req.setTurSNSites(new java.util.HashSet<>(List.of("Catalog")));

        ResponseEntity<DumCatalogSource> response = api.catalogSourceUpdate("a", req);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existing.getCatalogUrl()).isEqualTo("https://x/c.json");
        assertThat(existing.getTurSNSites()).containsExactly("Catalog");
    }

    @Test
    void turningFullTextOnSavesItAndRestartsTheHarvest() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").oaiPmhBaseUrl("https://repo.example/oai")
                .oaiPmhWatermark("2026-11-01T10:00:00Z").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");

        api.catalogSourceUpdate("a", req);
        assertThat(existing.getOaiPmhFullText()).isFalse();
        assertThat(existing.getOaiPmhWatermark()).as("nothing changed, the harvest goes on").isNotNull();

        req.setOaiPmhFullText(true);
        api.catalogSourceUpdate("a", req);
        assertThat(existing.getOaiPmhFullText()).isTrue();
        assertThat(existing.getOaiPmhWatermark()).as("records harvested before lack the text").isNull();
    }

    @Test
    void theDSpaceProfileSavesItsFieldsDefaultsFullTextOnAndRestartsTheHarvest() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").oaiPmhBaseUrl("https://repo.example/oai")
                .oaiPmhWatermark("2026-11-01T10:00:00Z").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");
        req.setOaiPmhProfile("dspace");
        req.setDspaceRestUrl("https://repo.example/server-x/api");
        req.setSiteKey("repo");

        api.catalogSourceUpdate("a", req);

        assertThat(existing.getOaiPmhProfile()).isEqualTo("dspace");
        assertThat(existing.getDspaceRestUrl()).isEqualTo("https://repo.example/server-x/api");
        assertThat(existing.getSiteKey()).isEqualTo("repo");
        assertThat(existing.getOaiPmhFullText()).as("full text is on for DSpace unless turned off").isTrue();
        assertThat(existing.getOaiPmhWatermark()).as("dim records replace the Dublin Core ones").isNull();

        existing.setOaiPmhWatermark("2026-11-02T10:00:00Z");
        req.setOaiPmhFullText(false);
        api.catalogSourceUpdate("a", req);
        assertThat(existing.getOaiPmhFullText()).isFalse();
        assertThat(existing.getOaiPmhWatermark()).isNull();

        // D378: a watermark set by one listing means nothing to the other.
        existing.setOaiPmhWatermark("2026-11-03T10:00:00Z");
        req.setDspaceListing(" rest ");
        api.catalogSourceUpdate("a", req);
        assertThat(existing.getDspaceListing()).isEqualTo("rest");
        assertThat(existing.getOaiPmhWatermark()).isNull();

        existing.setOaiPmhWatermark("2026-11-04T10:00:00Z");
        api.catalogSourceUpdate("a", req);
        assertThat(existing.getOaiPmhWatermark()).as("the same listing keeps it").isNotNull();
    }

    @Test
    void theDSpaceProfileNeedsARestUrlAndAKnownName() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");
        req.setOaiPmhProfile("dspace");

        assertThatThrownBy(() -> api.catalogSourceUpdate("a", req))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("REST API URL");

        req.setOaiPmhProfile("eprints");
        assertThatThrownBy(() -> api.catalogSourceUpdate("a", req))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Unknown OAI-PMH profile");
    }

    @Test
    void turningOcrOnSavesItsSettingsAndRereadsTheRepository() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").oaiPmhWatermark("2026-11-03T10:00:00Z")
                .build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");
        req.setOcrEnabled(true);
        req.setOcrLanguage(" por ");
        req.setOcrDpi(200);

        api.catalogSourceUpdate("a", req);

        assertThat(existing.getOcrEnabled()).isTrue();
        assertThat(existing.getOcrLanguage()).isEqualTo("por");
        assertThat(existing.getOcrDpi()).isEqualTo(200);
        assertThat(existing.getOaiPmhWatermark()).as("scanned items are read again").isNull();

        existing.setOaiPmhWatermark("2026-11-04T10:00:00Z");
        api.catalogSourceUpdate("a", req);
        assertThat(existing.getOaiPmhWatermark()).as("the same settings keep it").isNotNull();
    }

    @Test
    void turningPagesOnSavesItAndRereadsTheRepository() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").oaiPmhBaseUrl("https://repo.example/oai")
                .oaiPmhFullText(true).oaiPmhWatermark("2026-11-03T10:00:00Z").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");
        req.setOaiPmhFullText(true);
        req.setOaiPmhFullTextPages(true);

        api.catalogSourceUpdate("a", req);

        assertThat(existing.getOaiPmhFullTextPages()).isTrue();
        assertThat(existing.getOaiPmhWatermark()).as("records gain their pages").isNull();
    }

    @Test
    void anInvalidOcrSettingIsRefused() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("repo");
        req.setOaiPmhBaseUrl("https://repo.example/oai");
        req.setOcrEnabled(true);
        req.setOcrDpi(-5);

        assertThatThrownBy(() -> api.catalogSourceUpdate("a", req))
                .isInstanceOf(ResponseStatusException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void updateNotFound() {
        when(repository.findById("a")).thenReturn(Optional.empty());
        assertThat(api.catalogSourceUpdate("a", new DumCatalogSourceRequest()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void deleteAndAddAndIndex() {
        DumCatalogSource existing = DumCatalogSource.builder().id("a").build();
        when(repository.findById("a")).thenReturn(Optional.of(existing));
        when(repository.findById("missing")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(api.catalogSourceDelete("a")).isTrue();
        assertThat(api.catalogSourceDelete("missing")).isFalse();

        DumCatalogSourceRequest req = new DumCatalogSourceRequest();
        req.setName("New");
        assertThat(api.catalogSourceAdd(req).getName()).isEqualTo("New");

        when(indexer.indexAllById("a")).thenReturn(Optional.of(RunStart.STARTED));
        assertThat(api.sourceIndexAll("a").getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(indexer).indexAllById("a");
    }

    @Test
    void indexAllAnswersConflictWhileARunHoldsTheSourceAndNotFoundForAnUnknownId() {
        when(indexer.indexAllById("busy")).thenReturn(Optional.of(RunStart.ALREADY_RUNNING));
        when(indexer.indexAllById("ghost")).thenReturn(Optional.empty());

        var busy = api.sourceIndexAll("busy");
        assertThat(busy.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(busy.getBody()).containsEntry("status", "already running");
        assertThat(api.sourceIndexAll("ghost").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void parityReturnsOkWithCustomCriteria() {
        DumParityReport report = mock(DumParityReport.class);
        when(parityService.parity(eq("a"), any(DumParityCriteria.class))).thenReturn(report);

        ResponseEntity<DumParityReport> response = api.sourceParity("a", 0.1, 0.9, 25);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(report);
    }

    @Test
    void parityMapsExceptionsToStatuses() {
        when(parityService.parity(eq("missing"), any()))
                .thenThrow(new IllegalArgumentException("nope"));
        assertThat(api.sourceParity("missing", null, null, null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        when(parityService.parity(eq("noBinding"), any()))
                .thenThrow(new IllegalStateException("no native"));
        assertThat(api.sourceParity("noBinding", null, null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void migrateNativeDelegatesToGate() {
        DumParityReport report = mock(DumParityReport.class);
        when(parityService.migrateToNative(eq("a"), any())).thenReturn(report);
        assertThat(api.sourceMigrateNative("a", null, null, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void migrateSidecarReturnsOkOrNotFound() {
        DumCatalogSource source = DumCatalogSource.builder().id("a").build();
        when(parityService.rollbackToSidecar("a")).thenReturn(source);
        assertThat(api.sourceMigrateSidecar("a").getStatusCode()).isEqualTo(HttpStatus.OK);

        when(parityService.rollbackToSidecar("missing"))
                .thenThrow(new IllegalArgumentException("nope"));
        assertThat(api.sourceMigrateSidecar("missing").getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void exportAndImport() {
        when(exchangeProcess.exportJson()).thenReturn("[]");
        assertThat(api.exportSources().getBody()).isEqualTo("[]");
        assertThat(api.importSources(null).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(exchangeProcess).importFromMultipartFile(null);
    }

    @Test
    void anImportTheExchangeRefusesAnswers400() {
        org.springframework.web.multipart.MultipartFile file = mock(org.springframework.web.multipart.MultipartFile.class);
        org.mockito.Mockito.doThrow(new com.viglet.dumont.connector.commons.exchange.DumSourceImportException("bad"))
                .when(exchangeProcess).importFromMultipartFile(file);

        assertThatThrownBy(() -> api.importSources(file))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }
}
