/*
 *
 * Copyright (C) 2016-2024 the original author or authors.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.plugin.aem.api;

import com.viglet.dumont.connector.commons.exchange.DumSourceImportMode;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;

import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.viglet.dumont.connector.commons.DumSourceNames;
import com.viglet.dumont.connector.plugin.aem.DumAemPluginProcess;
import com.viglet.dumont.connector.plugin.aem.export.DumAemExchangeProcess;
import com.viglet.dumont.connector.plugin.aem.mapper.DumAemSourceMapper;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemPluginModel;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemSource;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemSourceAttribute;
import com.viglet.dumont.connector.plugin.aem.persistence.model.DumAemTargetAttribute;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemAttributeSpecificationRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemPluginModelRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemSourceLocalePathRepository;
import com.viglet.dumont.connector.plugin.aem.persistence.repository.DumAemSourceRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

@CrossOrigin(origins = "*")
@RestController
@RequestMapping("/api/v2/aem/source")
@Tag(name = "AEM Source", description = "AEM Source")
public class DumAemSourceApi {

    private final DumAemSourceRepository dumAemSourceRepository;
    private final DumAemSourceLocalePathRepository dumAemSourceLocalePathRepository;
    private final DumAemAttributeSpecificationRepository dumAemAttributeSpecificationRepository;
    private final DumAemPluginModelRepository dumAemPluginModelRepository;
    private final DumAemPluginProcess dumAemPluginProcess;
    private final DumAemSourceMapper dumAemSourceMapper;
    private final DumAemExchangeProcess dumAemExchangeProcess;

    public DumAemSourceApi(DumAemSourceRepository dumAemSourceRepository,
            DumAemSourceLocalePathRepository dumAemSourceLocalePathRepository,
            DumAemAttributeSpecificationRepository dumAemAttributeSpecificationRepository,
            DumAemPluginModelRepository dumAemPluginModelRepository,
            DumAemPluginProcess dumAemPluginProcess,
            DumAemSourceMapper dumAemSourceMapper,
            DumAemExchangeProcess dumAemExchangeProcess) {
        this.dumAemSourceRepository = dumAemSourceRepository;
        this.dumAemSourceLocalePathRepository = dumAemSourceLocalePathRepository;
        this.dumAemAttributeSpecificationRepository = dumAemAttributeSpecificationRepository;
        this.dumAemPluginModelRepository = dumAemPluginModelRepository;
        this.dumAemPluginProcess = dumAemPluginProcess;
        this.dumAemSourceMapper = dumAemSourceMapper;
        this.dumAemExchangeProcess = dumAemExchangeProcess;
    }

    @GetMapping
    public List<DumAemSource> dumAemSourceList() {
        return dumAemSourceRepository.findAll();
    }

    @Operation(summary = "AEM Source structure")
    @GetMapping("/structure")
    public DumAemSource dumAemSourceStructure() {
        return new DumAemSource();

    }

    @Transactional(readOnly = true)
    @Operation(summary = "Show a AEM Source")
    @GetMapping("/{id}")
    public DumAemSource dumAemSourceGet(@PathVariable String id) {
        return this.dumAemSourceRepository.findById(id).map(dumAemSource -> {
            dumAemSourceLocalePathRepository.findByDumAemSource(dumAemSource)
                    .ifPresent(localePaths -> {
                        dumAemSource.getLocalePaths().clear();
                        dumAemSource.getLocalePaths().addAll(localePaths);
                    });
            dumAemAttributeSpecificationRepository.findByDumAemSource(dumAemSource)
                    .ifPresent(specs -> {
                        dumAemSource.getAttributeSpecifications().clear();
                        dumAemSource.getAttributeSpecifications().addAll(specs);
                    });
            var models = dumAemPluginModelRepository.findByDumAemSource(dumAemSource);
            models.forEach(DumAemSourceApi::initializeModelHierarchy);
            if (!models.isEmpty()) {
                dumAemSource.getModels().clear();
                dumAemSource.getModels().addAll(models);
            }
            return dumAemSource;
        }).orElse(new DumAemSource());
    }

    @Transactional
    @Operation(summary = "Update a AEM Source")
    @PutMapping("/{id}")
    public ResponseEntity<DumAemSource> dumAemSourceUpdate(@PathVariable String id,
            @RequestBody DumAemSource dumAemSource) {
        if (dumAemSource.getId() != null && !id.equals(dumAemSource.getId())) {
            return ResponseEntity.badRequest().build();
        }
        if (!DumSourceNames.isValid(dumAemSource.getName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, DumSourceNames.RULE);
        }

        return dumAemSourceRepository.findById(id).map(dumAemSourceEdit -> {
            dumAemSourceMapper.update(dumAemSourceEdit, dumAemSource);

            // Update localePaths collection in-place to respect orphanRemoval
            dumAemSourceEdit.getLocalePaths().clear();
            if (dumAemSource.getLocalePaths() != null) {
                dumAemSource.getLocalePaths().forEach(localePath -> {
                    localePath.setId(nullIfBlank(localePath.getId()));
                    localePath.setDumAemSource(dumAemSourceEdit);
                    dumAemSourceEdit.getLocalePaths().add(localePath);
                });
            }

            // Update attributeSpecifications collection in-place to respect orphanRemoval
            dumAemSourceEdit.getAttributeSpecifications().clear();
            if (dumAemSource.getAttributeSpecifications() != null) {
                dumAemSource.getAttributeSpecifications().forEach(spec -> {
                    spec.setId(nullIfBlank(spec.getId()));
                    spec.setDumAemSource(dumAemSourceEdit);
                    dumAemSourceEdit.getAttributeSpecifications().add(spec);
                });
            }

            // Update models collection in-place to respect orphanRemoval
            if (dumAemSource.getModels() != null) {
                mergeModels(dumAemSourceEdit, dumAemSource.getModels());
            } else {
                dumAemSourceEdit.getModels().clear();
            }

            DumAemSource saved = this.dumAemSourceRepository.save(dumAemSourceEdit);
            return ResponseEntity.ok(saved);
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Loads the lazy {@code targetAttrs}/{@code sourceAttrs} so they are
     * serialized. The Jackson Hibernate module writes uninitialized lazy
     * collections as {@code null}; a client that sends that payload back on
     * update would otherwise drop the model mappings (e.g. {@code tags <- cq:tags}).
     */
    private static void initializeModelHierarchy(DumAemPluginModel model) {
        Hibernate.initialize(model.getTargetAttrs());
        if (model.getTargetAttrs() != null) {
            model.getTargetAttrs().forEach(targetAttr -> Hibernate.initialize(targetAttr.getSourceAttrs()));
        }
    }

    /**
     * Replaces the source models with the incoming ones, updating the models
     * that already exist (same id) in place. A {@code null} child collection
     * means "not sent" and keeps what is persisted; an empty collection clears
     * it.
     */
    private static void mergeModels(DumAemSource source, Collection<DumAemPluginModel> incomingModels) {
        Map<String, DumAemPluginModel> persistedById = indexById(source.getModels(), DumAemPluginModel::getId);
        List<DumAemPluginModel> merged = new ArrayList<>();
        incomingModels.stream().filter(Objects::nonNull).forEach(incoming -> {
            DumAemPluginModel persisted = persistedById.get(incoming.getId());
            if (persisted == null) {
                wireModelHierarchy(incoming, source);
                merged.add(incoming);
                return;
            }
            persisted.setType(incoming.getType());
            persisted.setSubType(incoming.getSubType());
            persisted.setClassName(incoming.getClassName());
            if (incoming.getTargetAttrs() != null) {
                mergeTargetAttrs(persisted, incoming.getTargetAttrs());
            }
            merged.add(persisted);
        });
        source.getModels().clear();
        source.getModels().addAll(merged);
    }

    private static void mergeTargetAttrs(DumAemPluginModel model,
            Collection<DumAemTargetAttribute> incomingTargetAttrs) {
        if (model.getTargetAttrs() == null) {
            model.setTargetAttrs(new HashSet<>());
        }
        Map<String, DumAemTargetAttribute> persistedById = indexById(model.getTargetAttrs(),
                DumAemTargetAttribute::getId);
        List<DumAemTargetAttribute> merged = new ArrayList<>();
        incomingTargetAttrs.stream().filter(Objects::nonNull).forEach(incoming -> {
            DumAemTargetAttribute persisted = persistedById.get(incoming.getId());
            if (persisted == null) {
                incoming.setId(nullIfBlank(incoming.getId()));
                incoming.setDumAemModel(model);
                if (incoming.getSourceAttrs() != null) {
                    incoming.getSourceAttrs().forEach(sourceAttr -> {
                        sourceAttr.setId(nullIfBlank(sourceAttr.getId()));
                        sourceAttr.setDumAemTargetAttribute(incoming);
                    });
                }
                merged.add(incoming);
                return;
            }
            persisted.setName(incoming.getName());
            if (incoming.getSourceAttrs() != null) {
                replaceSourceAttrs(persisted, incoming.getSourceAttrs());
            }
            merged.add(persisted);
        });
        model.getTargetAttrs().clear();
        model.getTargetAttrs().addAll(merged);
    }

    private static void replaceSourceAttrs(DumAemTargetAttribute targetAttr,
            Collection<DumAemSourceAttribute> incomingSourceAttrs) {
        if (targetAttr.getSourceAttrs() == null) {
            targetAttr.setSourceAttrs(new HashSet<>());
        }
        targetAttr.getSourceAttrs().clear();
        incomingSourceAttrs.stream().filter(Objects::nonNull).forEach(sourceAttr -> {
            sourceAttr.setId(nullIfBlank(sourceAttr.getId()));
            sourceAttr.setDumAemTargetAttribute(targetAttr);
            targetAttr.getSourceAttrs().add(sourceAttr);
        });
    }

    private static <T> Map<String, T> indexById(Collection<T> items, Function<T, String> idGetter) {
        if (items == null) {
            return Map.of();
        }
        return items.stream()
                .filter(item -> item != null && idGetter.apply(item) != null)
                .collect(Collectors.toMap(idGetter, Function.identity(), (first, second) -> first));
    }

    private static void wireModelHierarchy(DumAemPluginModel model, DumAemSource source) {
        model.setId(nullIfBlank(model.getId()));
        model.setDumAemSource(source);
        if (model.getTargetAttrs() == null) {
            return;
        }
        model.getTargetAttrs().forEach(targetAttr -> {
            targetAttr.setId(nullIfBlank(targetAttr.getId()));
            targetAttr.setDumAemModel(model);
            if (targetAttr.getSourceAttrs() != null) {
                targetAttr.getSourceAttrs().forEach(sourceAttr -> {
                    sourceAttr.setId(nullIfBlank(sourceAttr.getId()));
                    sourceAttr.setDumAemTargetAttribute(targetAttr);
                });
            }
        });
    }

    /**
     * The console sends new items with {@code id: ""}. A non-null id makes
     * Hibernate treat the item as an existing row (DumUuidGenerator only fills
     * a null id), and saving it fails with StaleObjectStateException ("Row was
     * already updated or deleted ... with id ''"). A blank id means "new".
     */
    private static String nullIfBlank(String id) {
        return id == null || id.isBlank() ? null : id;
    }

    @Transactional
    @Operation(summary = "Delete a AEM Source")
    @DeleteMapping("/{id}")
    public boolean dumAemSourceDelete(@PathVariable String id) {
        return dumAemSourceRepository.findById(id).map(dumAemSource -> {
            dumAemSourceRepository.delete(dumAemSource);
            return true;
        }).orElse(false);
    }

    @Operation(summary = "Create a AEM Source")
    @PostMapping
    public DumAemSource dumAemSourceAdd(@RequestBody DumAemSource dumAemSource) {
        if (!DumSourceNames.isValid(dumAemSource.getName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, DumSourceNames.RULE);
        }
        dumAemSource.setId(nullIfBlank(dumAemSource.getId()));
        dumAemSource.getLocalePaths().forEach(localePath -> {
            localePath.setId(nullIfBlank(localePath.getId()));
            localePath.setDumAemSource(dumAemSource);
        });
        dumAemSource.getAttributeSpecifications().forEach(spec -> {
            spec.setId(nullIfBlank(spec.getId()));
            spec.setDumAemSource(dumAemSource);
        });
        dumAemSource.getModels().forEach(model -> wireModelHierarchy(model, dumAemSource));
        this.dumAemSourceRepository.save(dumAemSource);
        return dumAemSource;
    }

    @GetMapping("{id}/indexAll")
    public ResponseEntity<Object> sourceIndexAll(@PathVariable String id) {
        dumAemPluginProcess.indexAllByIdAsync(id);
        return ResponseEntity.ok().build();
    }

    /**
     * Every AEM source as a zip holding {@code export.json} (roadmap <strong>DU2</strong>): the same
     * file the first-start import reads from {@code export/}, so it seeds another instance unchanged.
     */
    @GetMapping("/export")
    @Operation(summary = "Export all AEM Sources")
    public StreamingResponseBody exportSources(HttpServletResponse response) {
        return dumAemExchangeProcess.exportObject(response);
    }

    @PostMapping("/import")
    @Operation(summary = "Import AEM Sources from ZIP")
    /**
     * Imports a zip or plain {@code .json} export. {@code mode=add} (the default) skips sources that
     * exist; {@code mode=replace} makes the file the whole set (roadmap DU9); {@code mode=merge} updates the sources the file names and keeps the others (roadmap DU14). A refused file answers
     * 400 with the reason, and nothing is changed. With {@code dryRun=true} (replace or merge, roadmap
     * DU10) nothing is written: the answer is what the replace would create, overwrite, remove, and
     * which names it would refuse.
     */
    public ResponseEntity<Object> importSources(@RequestParam("file") MultipartFile file,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "dryRun", defaultValue = "false") boolean dryRun) {
        try {
            DumSourceImportMode importMode = DumSourceImportMode.of(mode);
            if (dryRun) {
                if (importMode == DumSourceImportMode.ADD) {
                    throw new DumSourceImportException("dryRun previews mode=replace or mode=merge only.");
                }
                return ResponseEntity.ok(dumAemExchangeProcess.planFromMultipartFile(file, importMode));
            }
            dumAemExchangeProcess.importFromMultipartFile(file, importMode);
        } catch (DumSourceImportException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
        return ResponseEntity.ok().build();
    }
}
