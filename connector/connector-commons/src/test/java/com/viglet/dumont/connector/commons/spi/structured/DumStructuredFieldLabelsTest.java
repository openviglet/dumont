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

package com.viglet.dumont.connector.commons.spi.structured;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.viglet.dumont.connector.commons.spi.structured.jsonapi.DumJsonApiManifest;
import com.viglet.dumont.connector.commons.spi.structured.oaipmh.DumDSpaceProfile;
import com.viglet.dumont.connector.commons.spi.structured.oaipmh.DumOaiPmhSource;
import com.viglet.turing.client.sn.job.TurSNJobAttributeSpec;

/** A structured field's facet title per locale reaches the site manifest (roadmap D380). */
class DumStructuredFieldLabelsTest {

    private static TurSNJobAttributeSpec spec(DumStructuredSchema schema, String name) {
        return schema.toAttributeSpecs().stream().filter(s -> s.getName().equals(name)).findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("Declared labels travel as the attribute spec's facetName")
    void labelsBecomeTheFacetName() {
        DumStructuredField field = DumStructuredField.facet("company");
        DumStructuredField labelled = DumStructuredField.builder("company").multiValued(true).facet(true)
                .label("en_US", "Company").label("pt_BR", "Empresa").build();

        assertNull(field.toAttributeSpec().getFacetName(), "no labels leaves the field's title to Turing");
        assertEquals(Map.of("en_US", "Company", "pt_BR", "Empresa"),
                labelled.toAttributeSpec().getFacetName());
    }

    @Test
    @DisplayName("A locale Turing would not read is refused, naming the spelling that works")
    void aDashedLocaleIsRefusedWithTheUnderscoreForm() {
        DumStructuredField.Builder field = DumStructuredField.builder("company").label("pt-BR", "Empresa");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, field::build);

        assertTrue(e.getMessage().contains("'pt_BR'"), e.getMessage());
    }

    @Test
    @DisplayName("A blank label is refused, and default is a key of its own")
    void aBlankLabelIsRefusedAndDefaultIsAccepted() {
        DumStructuredField.Builder blank = DumStructuredField.builder("company").label("pt_BR", " ");
        assertThrows(IllegalArgumentException.class, blank::build);
        assertEquals("Company", DumStructuredField.builder("company")
                .label(DumStructuredField.DEFAULT_LABEL, "Company").build().labels().get("default"));
    }

    @Test
    @DisplayName("The DSpace profile titles its facets in Portuguese and English")
    void theDSpaceProfileShipsLabels() {
        Map<String, String> advisors = spec(DumDSpaceProfile.SCHEMA, DumDSpaceProfile.ADVISORS).getFacetName();
        Map<String, String> community = spec(DumDSpaceProfile.SCHEMA, DumDSpaceProfile.COMMUNITY).getFacetName();

        assertEquals("Orientadores", advisors.get("pt_BR"));
        assertEquals("Advisors", advisors.get("en_US"));
        assertEquals("Advisors", advisors.get(DumStructuredField.DEFAULT_LABEL));
        assertEquals("Comunidade", community.get("pt_BR"));
        DumDSpaceProfile.SCHEMA.fields().stream().filter(DumStructuredField::facet)
                .forEach(f -> assertTrue(f.labels().containsKey("pt_BR"), f.name() + " has no pt_BR title"));
    }

    @Test
    @DisplayName("The Dublin Core schema titles every facet too")
    void theDublinCoreSchemaShipsLabels() {
        assertEquals("Assuntos", spec(DumOaiPmhSource.SCHEMA, DumOaiPmhSource.SUBJECTS).getFacetName().get("pt_BR"));
        DumOaiPmhSource.SCHEMA.fields().stream().filter(DumStructuredField::facet)
                .forEach(f -> assertTrue(f.labels().containsKey("pt_BR"), f.name() + " has no pt_BR title"));
    }

    @Test
    @DisplayName("Labels change the item checksum, so the first run after them resends once")
    void labelsChangeTheChecksumInput() {
        DumStructuredField plain = DumStructuredField.facet("company");
        DumStructuredField labelled = DumStructuredField.builder("company").multiValued(true).facet(true)
                .label("pt_BR", "Empresa").build();

        assertNotEquals(plain.toAttributeSpec().getFacetName(), labelled.toAttributeSpec().getFacetName());
    }

    @Test
    @DisplayName("A source's titles replace the schema's in their locale and keep the others")
    void aSourceTitleOverridesPerLocale() {
        DumStructuredSchema relabelled = DumDSpaceProfile.SCHEMA.withLabels(
                Map.of(DumDSpaceProfile.COMMUNITY, Map.of("pt_BR", "Programas", "es_ES", "Comunidad")));

        Map<String, String> community = spec(relabelled, DumDSpaceProfile.COMMUNITY).getFacetName();
        assertEquals("Programas", community.get("pt_BR"));
        assertEquals("Comunidad", community.get("es_ES"));
        assertEquals("Community", community.get("en_US"), "a locale the source does not name keeps the schema's");
        assertEquals("Orientadores", spec(relabelled, DumDSpaceProfile.ADVISORS).getFacetName().get("pt_BR"));
        assertEquals("Comunidade", spec(DumDSpaceProfile.SCHEMA, DumDSpaceProfile.COMMUNITY).getFacetName()
                .get("pt_BR"), "the shared schema is not changed");
    }

    @Test
    @DisplayName("A title for a field the schema does not declare, or a bad locale, is refused")
    void anUnknownFieldOrBadLocaleIsRefused() {
        Map<String, Map<String, String>> unknownField = Map.of("community", Map.of("pt_BR", "Programas"));
        Map<String, Map<String, String>> dashedLocale = Map.of("subjects", Map.of("pt-BR", "Temas"));
        DumStructuredSchema schema = DumOaiPmhSource.SCHEMA;

        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> schema.withLabels(unknownField));
        assertTrue(unknown.getMessage().contains("'community'"), unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> schema.withLabels(dashedLocale));
        assertSame(DumOaiPmhSource.SCHEMA, DumOaiPmhSource.SCHEMA.withLabels(Map.of()));
    }

    @Test
    @DisplayName("An OAI-PMH source built with titles publishes them, and refuses bad ones when built")
    void anOaiPmhSourceAppliesItsTitles() {
        DumOaiPmhSource source = DumOaiPmhSource.builder("https://repo.example.org/oai", url -> "")
                .sourceName("repository").labels(Map.of("subjects", Map.of("pt_BR", "Temas"))).build();

        assertEquals("Temas", spec(source.schema(), "subjects").getFacetName().get("pt_BR"));
        DumOaiPmhSource.Builder unknownField = DumOaiPmhSource.builder("https://repo.example.org/oai", url -> "")
                .sourceName("repository").labels(Map.of("nothing", Map.of("pt_BR", "Nada")));
        assertThrows(IllegalArgumentException.class, unknownField::build);
    }

    private static String manifest(String fieldJson) {
        return """
                { "name": "jobs", "request": { "url": "https://api.example.org/jobs?page={page}" },
                  "paging": { "mode": "page", "start": 1, "size": 10 },
                  "records": "results", "id": "id",
                  "fields": [ { "name": "title", "mandatory": true }, %s ] }
                """.formatted(fieldJson);
    }

    @Test
    @DisplayName("A JSON manifest field declares its labels, and they reach the field spec")
    void aManifestFieldDeclaresLabels() {
        DumJsonApiManifest manifest = DumJsonApiManifest.parse(manifest(
                "{ \"name\": \"company\", \"facet\": true, \"labels\": { \"en_US\": \"Company\", \"pt_BR\": \"Empresa\" } }"));

        assertEquals(Map.of("en_US", "Company", "pt_BR", "Empresa"),
                spec(manifest.schema(), "company").getFacetName());
    }

    @Test
    @DisplayName("A manifest with a bad label is refused when it is read, not when it runs")
    void aManifestWithABadLabelIsRefused() {
        String dashedLocale = manifest("{ \"name\": \"company\", \"labels\": { \"pt-BR\": \"Empresa\" } }");
        String notAnObject = manifest("{ \"name\": \"company\", \"labels\": \"Empresa\" }");
        String notText = manifest("{ \"name\": \"company\", \"labels\": { \"pt_BR\": 3 } }");

        assertThrows(IllegalArgumentException.class, () -> DumJsonApiManifest.parse(dashedLocale));
        assertThrows(IllegalArgumentException.class, () -> DumJsonApiManifest.parse(notAnObject));
        assertThrows(IllegalArgumentException.class, () -> DumJsonApiManifest.parse(notText));
    }
}
