import { ROUTES } from "@/app/routes.const";
import { AdaptivePageHeader } from "@/components/bento/adaptive-page-header";
import { BentoEmptyState } from "@viglet/viglet-design-system/bento";
import { GradientButtonLink } from "@viglet/viglet-design-system/router";
import { GridList } from "@/components/grid.list";
import { SourceArchiveImportButton, SourceArchiveInput, SourceArchiveMenuItems } from "@/components/integration/source-archive-actions";
import { useSourceArchive } from "@/components/integration/use-source-archive";
import { LoadProvider } from "@/components/loading-provider";
import { useGridAdapter } from "@/hooks/use-grid-adapter";
import type { TurIntegrationAssetsSource } from "@/models/integration/integration-assets-source.model";
import { TurIntegrationAssetsSourceService } from "@/services/integration/integration-assets-source.service";
import { IconFolder } from "@tabler/icons-react";
import { useCallback, useMemo, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { useParams } from "react-router-dom";

export default function IntegrationInstanceAssetsSourceListPage() {
  const { id } = useParams() as { id: string };
  const [sources, setSources] = useState<TurIntegrationAssetsSource[]>();
  const service = useMemo(() => new TurIntegrationAssetsSourceService(id), [id]);
  const [error, setError] = useState<string | null>(null);
  const { t } = useTranslation();

  /*
   * D56 - the array lists what the effect reads. It used to say `[id]` while reading the service
   * and `t`: both derive from something that does change (the route, the language), so the array
   * was describing a narrower effect than the one written.
   */
  useEffect(() => {
    service.query().then(setSources)
      .catch(() => setError(t("common.connectionError", { resource: "Integration service" })));
  }, [id, service, t]);

  // D366: export every source as a zip, and the previewed import every source list shares.
  const reload = useCallback(async () => {
    setSources(await service.query());
  }, [service]);
  const archive = useSourceArchive(`/v2/integration/${id}/assets/source`, "assets-sources.zip", reload);
  const { fileInputRef: archiveInputRef, onFileChange: onArchiveFileChange } = archive;

  const gridItemList = useGridAdapter(sources, {
    name: "name", description: "sourceDir",
    url: (item) => `${ROUTES.INTEGRATION_INSTANCE}/${id}/assets-source/${item.id}`
  });

  return (
    <LoadProvider checkIsNotUndefined={sources} error={error} tryAgainUrl={`${ROUTES.INTEGRATION_INSTANCE}/${id}/assets-source`}>
      <SourceArchiveInput inputRef={archiveInputRef} onChange={onArchiveFileChange} archive={archive} />
      {gridItemList.length > 0 ? (<>
        <AdaptivePageHeader icon={IconFolder} name={t("integration.assetsSources.title")} feature={t("integration.assetsSources.feature")} description={t("integration.assetsSources.description")} />
        <GridList gridItemList={gridItemList}>
          <GridList.NewButton to={`${ROUTES.INTEGRATION_INSTANCE}/${id}/assets-source/new`} label={t("integration.assetsSources.feature")} />
          <GridList.Action>
            <SourceArchiveMenuItems archive={archive} />
          </GridList.Action>
        </GridList>
      </>) : (
        <BentoEmptyState
          icon={IconFolder}
          title={t("integration.assetsSources.blankTitle")}
          description={t("integration.assetsSources.blankDescription")}
          action={
            <div className="flex flex-wrap gap-2 justify-center">
              <GradientButtonLink to={`${ROUTES.INTEGRATION_INSTANCE}/${id}/assets-source/new`}>
                {t("integration.assetsSources.newSource")}
              </GradientButtonLink>
              <SourceArchiveImportButton archive={archive} />
            </div>
          } />
      )}
    </LoadProvider>
  )
}
