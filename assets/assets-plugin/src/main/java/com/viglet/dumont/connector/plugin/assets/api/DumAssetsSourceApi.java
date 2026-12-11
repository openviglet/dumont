package com.viglet.dumont.connector.plugin.assets.api;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.viglet.dumont.connector.assets.commons.DumOcrSettings;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportException;
import com.viglet.dumont.connector.commons.exchange.DumSourceImportMode;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter;
import com.viglet.dumont.connector.commons.plugin.DumConnectorRunStarter.RunStart;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.viglet.dumont.connector.commons.DumSourceNames;
import com.viglet.dumont.connector.plugin.assets.DumAssetsPluginProcess;
import com.viglet.dumont.connector.plugin.assets.api.dto.DumAssetsSourceRequest;
import com.viglet.dumont.connector.plugin.assets.export.DumAssetsExchangeProcess;
import com.viglet.dumont.connector.plugin.assets.persistence.model.DumAssetsSource;
import com.viglet.dumont.connector.plugin.assets.persistence.repository.DumAssetsSourceRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api/v2/assets/source")
@Tag(name = "Assets Source", description = "Assets Source")
public class DumAssetsSourceApi {
    private final DumAssetsSourceRepository repository;
    private final DumAssetsPluginProcess pluginProcess;
    private final DumAssetsExchangeProcess exchangeProcess;

    public DumAssetsSourceApi(DumAssetsSourceRepository repository,
            DumAssetsPluginProcess pluginProcess, DumAssetsExchangeProcess exchangeProcess) {
        this.repository = repository;
        this.pluginProcess = pluginProcess;
        this.exchangeProcess = exchangeProcess;
    }

    @GetMapping @Operation(summary = "List all Assets Sources")
    public List<DumAssetsSource> list() { return repository.findAll(); }

    @GetMapping("/structure") @Operation(summary = "Assets Source structure")
    public DumAssetsSource structure() {
        DumAssetsSource s = new DumAssetsSource();
        s.setLocale("en_US"); s.setContentType("Static File"); s.setChunk(100);
        s.setFileSizeField("fileSize"); s.setFileExtensionField("fileExtension"); s.setEncoding("UTF-8");
        return s;
    }

    @GetMapping("/{id}") @Operation(summary = "Show an Assets Source")
    public DumAssetsSource get(@PathVariable String id) {
        return repository.findById(id).orElse(new DumAssetsSource());
    }

    @Transactional @PutMapping("/{id}") @Operation(summary = "Update an Assets Source")
    public ResponseEntity<DumAssetsSource> update(@PathVariable String id, @RequestBody DumAssetsSourceRequest source) {
        if (source.getId() != null && !id.equals(source.getId())) return ResponseEntity.badRequest().build();
        requireValidName(source);
        return repository.findById(id).map(e -> {
            applyToEntity(e, source);
            return ResponseEntity.ok(repository.save(e));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Applies the request to the entity. OCR settings are checked first, so a value Tika would
     * reject is refused on save, naming it, instead of failing every file on the next run (D357).
     */
    static void applyToEntity(DumAssetsSource e, DumAssetsSourceRequest source) {
        DumOcrSettings ocr = new DumOcrSettings(source.getOcrInlineImages(), source.getOcrLanguage(),
                source.getOcrDpi(), source.getOcrMinCharsPerPage(), source.getOcrMaxUnmappedCharsPerPage())
                .normalized();
        try {
            ocr.validate();
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
        e.setOcrInlineImages(ocr.inlineImages()); e.setOcrLanguage(ocr.language());
        e.setOcrDpi(ocr.dpi()); e.setOcrMinCharsPerPage(ocr.minCharsPerPage());
        e.setOcrMaxUnmappedCharsPerPage(ocr.maxUnmappedCharsPerPage());
        e.setName(source.getName()); e.setDescription(source.getDescription());
        e.setSourceDir(source.getSourceDir()); e.setPrefixFromReplace(source.getPrefixFromReplace());
        e.setPrefixToReplace(source.getPrefixToReplace()); e.setSite(source.getSite());
        e.setLocale(source.getLocale()); e.setContentType(source.getContentType());
        e.setChunk(source.getChunk()); e.setTypeInId(source.isTypeInId());
        e.setFileSizeField(source.getFileSizeField()); e.setFileExtensionField(source.getFileExtensionField());
        e.setContentField(source.getContentField());
        e.setEncoding(source.getEncoding()); e.setShowOutput(source.isShowOutput());
        if (e.getTurSNSites() == null) e.setTurSNSites(new HashSet<>());
        e.getTurSNSites().clear();
        if (source.getTurSNSites() != null) e.getTurSNSites().addAll(source.getTurSNSites());
    }

    @Transactional @DeleteMapping("/{id}") @Operation(summary = "Delete an Assets Source")
    public boolean delete(@PathVariable String id) {
        return repository.findById(id).map(s -> { repository.delete(s); return true; }).orElse(false);
    }

    @PostMapping @Operation(summary = "Create an Assets Source")
    public DumAssetsSource create(@RequestBody DumAssetsSourceRequest source) {
        requireValidName(source);
        DumAssetsSource entity = new DumAssetsSource();
        applyToEntity(entity, source);
        return repository.save(entity);
    }

    private static void requireValidName(DumAssetsSourceRequest source) {
        if (!DumSourceNames.isValid(source.getName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, DumSourceNames.RULE);
        }
    }

    @GetMapping("/{id}/indexAll") @Operation(summary = "Index all files from an Assets Source")
    public ResponseEntity<Map<String, String>> indexAll(@PathVariable String id) {
        return pluginProcess.indexAllById(id)
                .map(start -> ResponseEntity
                        .status(start == RunStart.ALREADY_RUNNING ? HttpStatus.CONFLICT : HttpStatus.OK)
                        .body(DumConnectorRunStarter.statusBody(start)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/export") @Operation(summary = "Export all Assets Sources")
    public StreamingResponseBody export(HttpServletResponse response) { return exchangeProcess.exportObject(response); }

    /**
     * Imports a zip or plain {@code .json} export (D365). {@code mode=add} (the default) skips
     * sources that exist; {@code mode=replace} makes the file the whole set (roadmap D363);
     * {@code mode=merge} updates the sources the file names and keeps the others (roadmap D367).
     * A refused file answers 400 with the reason, and nothing is changed. With
     * {@code dryRun=true} (replace or merge, roadmap D364) nothing is written: the answer is what
     * the import would create, overwrite, remove, and which names it would refuse.
     */
    @PostMapping("/import") @Operation(summary = "Import Assets Sources from ZIP")
    public ResponseEntity<Object> importSources(@RequestParam("file") MultipartFile file,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "dryRun", defaultValue = "false") boolean dryRun) {
        try {
            DumSourceImportMode importMode = DumSourceImportMode.of(mode);
            if (dryRun) {
                if (importMode == DumSourceImportMode.ADD) {
                    throw new DumSourceImportException("dryRun previews mode=replace or mode=merge only.");
                }
                return ResponseEntity.ok(exchangeProcess.planFromMultipartFile(file, importMode));
            }
            exchangeProcess.importFromMultipartFile(file, importMode);
        } catch (DumSourceImportException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
        return ResponseEntity.ok().build();
    }
}
