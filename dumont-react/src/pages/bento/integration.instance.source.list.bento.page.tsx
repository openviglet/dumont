import { SourceArchiveImportButton, SourceArchiveInput } from "@/components/integration/source-archive-actions";
import { useSourceArchive } from "@/components/integration/use-source-archive";
import type { TurIntegrationAemSource } from "@/models/integration/integration-aem-source.model";
import { TurIntegrationAemSourceService } from "@/services/integration/integration-aem-source.service";
import { useCallback, useMemo } from "react";
import { useParams } from "react-router-dom";
import { BentoEntityList, useEntityList } from "./bento-entity-list";

/**
 * The AEM source list, in bento chrome. Its console route is untouched.
 *
 * Its one action, importing sources from a zip or an export.json, takes `headerAction`, the row
 * the package puts under the hero for list-scoped actions. The import itself is the console's
 * (D366): previewed, and confirmed before it replaces anything.
 */
export default function IntegrationInstanceSourceListBentoPage() {
  const { id } = useParams() as { id: string };
  const service = useMemo(() => new TurIntegrationAemSourceService(id), [id]);
  const { items, error, setItems } = useEntityList<TurIntegrationAemSource>(service);
  const reload = useCallback(async () => setItems(await service.query()), [service, setItems]);
  const archive = useSourceArchive(`/v2/integration/${id}/aem/source`, "aem-sources.zip", reload);
  const { fileInputRef, onFileChange } = archive;

  return (
    <>
      <SourceArchiveInput inputRef={fileInputRef} onChange={onFileChange} archive={archive} />
      <BentoEntityList<TurIntegrationAemSource>
        surfaceId="source"
        i18nPrefix="integration.sources"
        items={items}
        error={error}
        itemKey={(source) => source.id}
        itemTitle={(source) => source.name}
        // Two AEM sources are told apart by the author instance they read, not by a description.
        itemDescription={(source) => source.endpoint}
        headerAction={<SourceArchiveImportButton archive={archive} size="sm" />}
      />
    </>
  );
}
