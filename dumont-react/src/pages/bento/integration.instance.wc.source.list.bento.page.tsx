import { SourceArchiveImportButton, SourceArchiveInput } from "@/components/integration/source-archive-actions";
import { useSourceArchive } from "@/components/integration/use-source-archive";
import type { TurIntegrationWcSource } from "@/models/integration/integration-wc-source.model";
import { TurIntegrationWcSourceService } from "@/services/integration/integration-wc-source.service";
import { useCallback, useMemo } from "react";
import { useParams } from "react-router-dom";
import { BentoEntityList, useEntityList } from "./bento-entity-list";

/** The web crawler source list, in bento chrome. Its console route is untouched. */
export default function IntegrationInstanceWcSourceListBentoPage() {
  const { id } = useParams() as { id: string };
  const service = useMemo(() => new TurIntegrationWcSourceService(id), [id]);
  const { items, error, setItems } = useEntityList<TurIntegrationWcSource>(service);
  // D366: the same previewed import as the console list.
  const reload = useCallback(async () => setItems(await service.query()), [service, setItems]);
  const archive = useSourceArchive(`/v2/integration/${id}/wc/source`, "wc-sources.zip", reload);
  const { fileInputRef, onFileChange } = archive;

  return (
    <>
      <SourceArchiveInput inputRef={fileInputRef} onChange={onFileChange} archive={archive} />
      <BentoEntityList<TurIntegrationWcSource>
        surfaceId="wc-source"
        i18nPrefix="integration.wcSources"
        items={items}
        error={error}
        itemKey={(source) => source.id}
        // A crawler is named by its `title` and identified by the URL it starts from — the console
        // card shows the same two fields.
        itemTitle={(source) => source.title}
        itemDescription={(source) => source.url}
        headerAction={<SourceArchiveImportButton archive={archive} size="sm" />}
      />
    </>
  );
}
