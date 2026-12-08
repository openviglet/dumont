import { SourceArchiveImportButton, SourceArchiveInput } from "@/components/integration/source-archive-actions";
import { useSourceArchive } from "@/components/integration/use-source-archive";
import type { TurIntegrationAssetsSource } from "@/models/integration/integration-assets-source.model";
import { TurIntegrationAssetsSourceService } from "@/services/integration/integration-assets-source.service";
import { useCallback, useMemo } from "react";
import { useParams } from "react-router-dom";
import { BentoEntityList, useEntityList } from "./bento-entity-list";

/** The filesystem assets source list, in bento chrome. Its console route is untouched. */
export default function IntegrationInstanceAssetsSourceListBentoPage() {
  const { id } = useParams() as { id: string };
  const service = useMemo(() => new TurIntegrationAssetsSourceService(id), [id]);
  const { items, error, setItems } = useEntityList<TurIntegrationAssetsSource>(service);
  // D366: the same previewed import as the console list.
  const reload = useCallback(async () => setItems(await service.query()), [service, setItems]);
  const archive = useSourceArchive(`/v2/integration/${id}/assets/source`, "assets-sources.zip", reload);
  const { fileInputRef, onFileChange } = archive;

  return (
    <>
      <SourceArchiveInput inputRef={fileInputRef} onChange={onFileChange} archive={archive} />
      <BentoEntityList<TurIntegrationAssetsSource>
        surfaceId="assets-source"
        i18nPrefix="integration.assetsSources"
        items={items}
        error={error}
        itemKey={(source) => source.id}
        itemTitle={(source) => source.name}
        // The directory it reads is what distinguishes two asset sources, so it is the second line.
        itemDescription={(source) => source.sourceDir}
        headerAction={<SourceArchiveImportButton archive={archive} size="sm" />}
      />
    </>
  );
}
