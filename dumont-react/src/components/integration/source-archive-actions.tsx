import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenuItem } from "@/components/ui/dropdown-menu";
import { GradientButton } from "@/components/ui/gradient-button";
import { IconAlertTriangle, IconFileImport, IconPackageExport } from "@tabler/icons-react";
import { useId } from "react";
import { useTranslation } from "react-i18next";
import type { useSourceArchive } from "./use-source-archive";

type SourceArchive = ReturnType<typeof useSourceArchive>;

/**
 * The hidden file picker the "Import" actions open (D362): a zip, or the export.json taken out of
 * one (D365), and the confirmation that may follow it (D366). The ref and the handler come as
 * their own props, not inside the hook's object: reading a ref off an object during render is what
 * the React Compiler rule refuses.
 */
export function SourceArchiveInput({ inputRef, onChange, archive, accept = ".zip,.json" }: Readonly<{
  inputRef: React.RefObject<HTMLInputElement | null>;
  onChange: (event: React.ChangeEvent<HTMLInputElement>) => void;
  archive: SourceArchive;
  accept?: string;
}>) {
  const { t } = useTranslation();
  return (
    <>
      <input
        ref={inputRef}
        type="file"
        accept={accept}
        className="hidden"
        aria-label={t("forms.importExport.importArchive")}
        title={t("forms.importExport.importArchive")}
        onChange={onChange}
      />
      <SourceImportDialog archive={archive} />
    </>
  );
}

/**
 * What a picked file will do, asked before it does it (D366). Shown only when the file would
 * replace an existing source or holds a name the server refuses; anything else is merged at once.
 * The unchecked option switches the import from merge (D367) to replace (D363), and lists in red
 * the sources that would then be deleted.
 */
export function SourceImportDialog({ archive }: Readonly<{ archive: SourceArchive }>) {
  const { t } = useTranslation();
  const deleteOthersId = useId();
  const { pending, deleteOthers, setDeleteOthers, importing, confirmImport, cancelImport } = archive;
  const plan = pending?.plan;
  const blocked = (plan?.invalid.length ?? 0) > 0;
  const confirmLabel = deleteOthers
    ? t("forms.importExport.importConfirmDelete")
    : t("forms.importExport.importConfirm");

  return (
    <Dialog open={pending !== null} onOpenChange={(open) => !open && !importing && cancelImport()}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2">
            <IconAlertTriangle className="size-5 text-amber-500" aria-hidden />
            {t("forms.importExport.importTitle")}
          </DialogTitle>
          <DialogDescription>{t("forms.importExport.importWarning")}</DialogDescription>
        </DialogHeader>
        {plan && (
          <div className="space-y-3 text-sm">
            {plan.overwrite.length > 0 && (
              <div>
                <p className="font-medium">{t("forms.importExport.importReplaced", { count: plan.overwrite.length })}</p>
                <p className="flex flex-wrap gap-1 pt-1">
                  {plan.overwrite.map((name) => (
                    <span
                      key={name}
                      className="rounded bg-amber-100 px-1.5 py-0.5 font-medium text-amber-900 dark:bg-amber-900/40 dark:text-amber-100"
                    >
                      {name}
                    </span>
                  ))}
                </p>
              </div>
            )}
            {plan.create.length > 0 && (
              <div>
                <p className="font-medium">{t("forms.importExport.importCreated", { count: plan.create.length })}</p>
                <p className="break-words text-muted-foreground">{plan.create.join(", ")}</p>
              </div>
            )}
            {plan.remove.length > 0 && (
              <div className="space-y-1">
                <div className="flex items-center gap-2">
                  <Checkbox
                    id={deleteOthersId}
                    checked={deleteOthers}
                    disabled={importing}
                    onCheckedChange={(checked) => setDeleteOthers(checked === true)}
                  />
                  <label htmlFor={deleteOthersId} className="cursor-pointer">
                    {t("forms.importExport.importDeleteOthers", { count: plan.remove.length })}
                  </label>
                </div>
                {deleteOthers && (
                  <p className="break-words font-medium text-destructive">{plan.remove.join(", ")}</p>
                )}
              </div>
            )}
            {blocked && (
              <div role="alert" className="rounded-md border border-destructive/50 p-2 text-destructive">
                <p className="font-medium">{t("forms.importExport.importInvalid")}</p>
                <p className="break-words">{plan.invalid.join(", ")}</p>
              </div>
            )}
          </div>
        )}
        <DialogFooter>
          <GradientButton type="button" variant="outline" onClick={cancelImport} disabled={importing}>
            {t("forms.importExport.importCancel")}
          </GradientButton>
          {blocked ? (
            <GradientButton type="button" variant={deleteOthers ? "destructive" : "default"} disabled>
              {confirmLabel}
            </GradientButton>
          ) : (
            <GradientButton
              type="button"
              variant={deleteOthers ? "destructive" : "default"}
              loading={importing}
              onClick={confirmImport}
            >
              {confirmLabel}
            </GradientButton>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** "Export all (ZIP)" and "Import ZIP or JSON", as items of a source list's action menu (D362). */
export function SourceArchiveMenuItems({ archive }: Readonly<{ archive: SourceArchive }>) {
  const { t } = useTranslation();
  return (
    <>
      <DropdownMenuItem onClick={archive.exportAll} disabled={archive.exporting}>
        <IconPackageExport className="size-4 mr-2" />
        {t("forms.importExport.exportAll")}
      </DropdownMenuItem>
      <DropdownMenuItem onClick={archive.openImport} disabled={archive.importing}>
        <IconFileImport className="size-4 mr-2" />
        {t("forms.importExport.importArchive")}
      </DropdownMenuItem>
    </>
  );
}

/**
 * "Import ZIP or JSON" as a button: beside the New action of an empty source list, where an empty
 * instance needs it most, and in a bento list's header row.
 */
export function SourceArchiveImportButton({ archive, size }: Readonly<{ archive: SourceArchive; size?: "sm" }>) {
  const { t } = useTranslation();
  return (
    <GradientButton type="button" variant="outline" size={size} onClick={archive.openImport} loading={archive.importing}>
      <IconFileImport className="size-4" aria-hidden />
      {t("forms.importExport.importArchive")}
    </GradientButton>
  );
}
