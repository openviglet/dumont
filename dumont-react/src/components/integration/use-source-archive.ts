import type { SourceImportMode, SourceReplacePlan } from "@/models/integration/source-replace-plan.model";
import { SourceArchiveService } from "@/services/integration/source-archive.service";
import { toast } from "@viglet/viglet-design-system";
import axios from "axios";
import { useCallback, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";

/** The server's reason for a refused import (a 400 from D363, D364 or D368), when it sent one. */
function refusalOf(error: unknown): string | undefined {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { message?: string; detail?: string } | undefined;
    return data?.detail || data?.message || undefined;
  }
  return undefined;
}

/** A picked file and what the dry run said importing it would do, while the dialog asks. */
export type PendingSourceImport = { file: File; plan: SourceReplacePlan };

/**
 * "Export all" and the one "Import" of a source list (D362, D366), shared by the AEM, DB,
 * web-crawler and assets lists so they behave the same.
 *
 * Picking a zip or JSON asks the server, writing nothing, what importing it would do. The replace
 * dry run is asked rather than the merge one because it also names the sources the file leaves
 * out; the merge plan is the same plan without those (D367). With nothing to overwrite and no
 * invalid name, the file is merged at once. Otherwise `pending` holds the plan and
 * `SourceImportDialog` names the sources that will be replaced; an unchecked option also deletes
 * the ones the file does not name. `onImported` reloads the list.
 */
export function useSourceArchive(
  sourceUrl: string,
  fallbackFilename: string,
  onImported: () => Promise<void> | void,
) {
  const { t } = useTranslation();
  const service = useMemo(() => new SourceArchiveService(sourceUrl), [sourceUrl]);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [exporting, setExporting] = useState(false);
  const [importing, setImporting] = useState(false);
  const [pending, setPending] = useState<PendingSourceImport | null>(null);
  const [deleteOthers, setDeleteOthers] = useState(false);

  const openImport = useCallback(() => fileInputRef.current?.click(), []);

  const exportAll = useCallback(async () => {
    setExporting(true);
    try {
      const { blob, filename } = await service.exportAll();
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = filename ?? fallbackFilename;
      a.click();
      URL.revokeObjectURL(url);
      toast.success(t("forms.importExport.exportSuccess"));
    } catch (error) {
      console.error("Export all sources failed", error);
      toast.error(t("forms.importExport.exportAllFailed"));
    } finally {
      setExporting(false);
    }
  }, [service, fallbackFilename, t]);

  const runImport = useCallback(async (file: File, mode: SourceImportMode, plan: SourceReplacePlan) => {
    await service.importArchive(file, mode);
    toast.success(t("forms.importExport.importDone", {
      created: plan.create.length,
      replaced: plan.overwrite.length,
      deleted: mode === "replace" ? plan.remove.length : 0,
    }));
    await onImported();
  }, [service, onImported, t]);

  const importFile = useCallback(async (file: File) => {
    setImporting(true);
    try {
      let plan: SourceReplacePlan;
      try {
        plan = await service.previewImport(file, "replace");
      } catch (error) {
        toast.error(refusalOf(error) ?? t("forms.importExport.importArchiveFailed"));
        return;
      }
      if (plan.invalid.length === 0 && plan.overwrite.length === 0) {
        await runImport(file, "merge", plan);
        return;
      }
      setDeleteOthers(false);
      setPending({ file, plan });
    } catch (error) {
      console.error("Import sources failed", error);
      toast.error(refusalOf(error) ?? t("forms.importExport.importArchiveFailed"));
    } finally {
      setImporting(false);
    }
  }, [service, runImport, t]);

  const confirmImport = useCallback(async () => {
    if (!pending) return;
    setImporting(true);
    try {
      await runImport(pending.file, deleteOthers ? "replace" : "merge", pending.plan);
      setPending(null);
    } catch (error) {
      console.error("Import sources failed", error);
      toast.error(refusalOf(error) ?? t("forms.importExport.importArchiveFailed"));
    } finally {
      setImporting(false);
    }
  }, [pending, deleteOthers, runImport, t]);

  const cancelImport = useCallback(() => setPending(null), []);

  const onFileChange = useCallback(async (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    // Cleared before any await, so picking the same file twice in a row still fires a change.
    event.target.value = "";
    if (file) await importFile(file);
  }, [importFile]);

  return {
    fileInputRef, openImport, onFileChange, importFile, exportAll, exporting, importing,
    pending, deleteOthers, setDeleteOthers, confirmImport, cancelImport,
  };
}
