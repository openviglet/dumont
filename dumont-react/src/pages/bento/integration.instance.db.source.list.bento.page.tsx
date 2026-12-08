import { SourceArchiveImportButton, SourceArchiveInput } from "@/components/integration/source-archive-actions";
import { useSourceArchive } from "@/components/integration/use-source-archive";
import type { TurIntegrationDbSource } from "@/models/integration/integration-db-source.model";
import { TurIntegrationDbSourceService } from "@/services/integration/integration-db-source.service";
import { useCallback, useMemo } from "react";
import { useParams } from "react-router-dom";
import { BentoEntityList, useEntityList } from "./bento-entity-list";

/**
 * The database source list, in bento chrome.
 *
 * Its console original at `/admin/…/db-source` is untouched and still serves; this is an addition,
 * not a rewrite. The data path is identical — same service, same model, same translation keys —
 * and only the chrome differs.
 */
export default function IntegrationInstanceDbSourceListBentoPage() {
  const { id } = useParams() as { id: string };
  const service = useMemo(() => new TurIntegrationDbSourceService(id), [id]);
  const { items, error, setItems } = useEntityList<TurIntegrationDbSource>(service);
  // D366: the same previewed import as the console list.
  const reload = useCallback(async () => setItems(await service.query()), [service, setItems]);
  const archive = useSourceArchive(`/v2/integration/${id}/db/source`, "db-sources.zip", reload);
  const { fileInputRef, onFileChange } = archive;

  return (
    <>
      <SourceArchiveInput inputRef={fileInputRef} onChange={onFileChange} archive={archive} />
      <BentoEntityList<TurIntegrationDbSource>
        surfaceId="db-source"
        i18nPrefix="integration.dbSources"
        items={items}
        error={error}
        itemKey={(source) => source.id}
        itemTitle={(source) => source.name}
        itemDescription={(source) => source.description}
        headerAction={<SourceArchiveImportButton archive={archive} size="sm" />}
      />
    </>
  );
}
