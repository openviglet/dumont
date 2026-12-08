import { ROUTES } from "@/app/routes.const";
import { Form, FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from "@/components/ui/form";
import { Input } from "@/components/ui/input";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { TurIntegrationAssetsSource } from "@/models/integration/integration-assets-source.model";
import { TurIntegrationAssetsSourceService } from "@/services/integration/integration-assets-source.service";
import { IconFolder, IconReplace, IconScan, IconSettings } from "@tabler/icons-react";
import { toast } from "@viglet/viglet-design-system";
import { AdaptiveFormHeader } from "@/components/bento/adaptive-form-header";
import { useEffect, useMemo } from "react";
import { useForm } from "react-hook-form";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router-dom";
import { DialogDelete } from "../dialog.delete";
import type { ClearIndexingState } from "./use-clear-indexing-state";
import { FormItemTwoColumns } from "../ui/form-item-two-columns";
import { GradientSwitch } from "../ui/gradient-switch";
import { AdaptiveSectionCard as SectionCard } from "@viglet/viglet-design-system/bento";
import { sourceNameRules } from "@/lib/source-name";

/** An emptied number field is unset (null), which keeps the server's default. */
const optionalNumber = (value: string): number | null => (value === "" ? null : Number(value));

interface Props {
  value: TurIntegrationAssetsSource;
  isNew: boolean;
  integrationId: string;
  sourceId: string;
  tab: string;
  onDelete?: () => void;
  open?: boolean;
  setOpen?: React.Dispatch<React.SetStateAction<boolean>>;
  headerActions?: React.ReactNode;
  /** Clear indexing state: offered behind the header's `⋮`, its confirmation rendered in the header. */
  clearState?: ClearIndexingState;
}

export const IntegrationAssetsSourceForm: React.FC<Props> = ({ value, isNew, integrationId, sourceId, tab, onDelete, open, setOpen, headerActions, clearState }) => {
  const { t } = useTranslation();
  const service = useMemo(() => new TurIntegrationAssetsSourceService(integrationId), [integrationId]);
  const form = useForm<TurIntegrationAssetsSource>({ defaultValues: value });
  const navigate = useNavigate();
  useEffect(() => { form.reset(value); }, [form, value]);

  const sourceBaseRoute = `${ROUTES.INTEGRATION_INSTANCE}/${integrationId}/assets-source/${sourceId}`;
  const handleTabChange = (newTab: string) => navigate(`${sourceBaseRoute}/${newTab}`, { replace: true });
  const sourceInstanceRoute = `${ROUTES.INTEGRATION_INSTANCE}/${integrationId}/assets-source`;

  async function onSubmit(source: TurIntegrationAssetsSource) {
    try {
      if (isNew) {
        const result = await service.create(source);
        if (result) { toast.success(t("forms.common.saved", { name: source.name, feature: t("integration.assetsSources.feature") })); navigate(sourceInstanceRoute); }
        else { toast.error(t("forms.common.formSubmitFailed")); }
      } else {
        const result = await service.update(source);
        if (result) { toast.success(t("forms.common.updated", { name: source.name, feature: t("integration.assetsSources.feature") })); }
        else { toast.error(t("forms.common.formSubmitFailed")); }
      }
    } catch (error) { console.error("Form submission error", error); toast.error(t("forms.common.formSubmitFailed")); }
  }

  return (
    <Form {...form}>
      <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-4 px-4 lg:px-6 pb-8">
        <AdaptiveFormHeader
          icon={IconFolder}
          feature={t("integration.assetsSources.title")}
          description={t("integration.assetsSources.description")}
          title={form.watch("name") || ""}
          urlBase={sourceInstanceRoute}
          onCancel={() => navigate(sourceInstanceRoute)}
          dirty={isNew || form.formState.isDirty}
          titleMissing={!form.watch("name")?.trim()}
          menuActions={clearState ? [clearState.menuAction] : undefined}
          actions={
            <>
            {open !== undefined && onDelete && setOpen && (
              <DialogDelete feature={t("integration.assetsSources.title")} name={form.watch("name") || ""} onDelete={onDelete} open={open} setOpen={setOpen} />
            )}
            {headerActions}
            {clearState?.dialog}
            </>
          }
        />
        <Tabs value={tab} onValueChange={handleTabChange}>
          <TabsList>
            <TabsTrigger value="general"><IconSettings className="size-4" />{t("forms.assetsSource.general")}</TabsTrigger>
            <TabsTrigger value="paths"><IconFolder className="size-4" />{t("forms.assetsSource.paths")}</TabsTrigger>
            <TabsTrigger value="advanced"><IconReplace className="size-4" />{t("forms.assetsSource.advanced")}</TabsTrigger>
          </TabsList>

          <TabsContent value="general" className="space-y-4 mt-3">
            <SectionCard variant="blue">
              <SectionCard.Header icon={IconSettings} title={t("forms.assetsSource.general")} description={t("forms.assetsSource.generalDesc")} />
              <SectionCard.Content>
                <FormField control={form.control} name="name" rules={sourceNameRules(t)}
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.common.name")}</FormLabel><FormControl><Input {...field} placeholder={t("forms.assetsSource.namePlaceholder")} type="text" /></FormControl><FormDescription>{t("forms.assetsSource.nameDesc")}</FormDescription><FormMessage /></FormItem>)} />
                <FormField control={form.control} name="description"
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.common.description")}</FormLabel><FormControl><Input {...field} placeholder={t("forms.assetsSource.descriptionPlaceholder")} type="text" /></FormControl><FormMessage /></FormItem>)} />
                <FormField control={form.control} name="site" rules={{ required: t("forms.assetsSource.siteRequired") }}
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.site")}</FormLabel><FormControl><Input {...field} placeholder="my-sn-site" type="text" /></FormControl><FormDescription>{t("forms.assetsSource.siteDesc")}</FormDescription><FormMessage /></FormItem>)} />
                <div className="grid grid-cols-2 gap-4">
                  <FormField control={form.control} name="locale"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.locale")}</FormLabel><FormControl><Input {...field} placeholder="en_US" type="text" /></FormControl><FormMessage /></FormItem>)} />
                  <FormField control={form.control} name="contentType"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.contentType")}</FormLabel><FormControl><Input {...field} placeholder="Static File" type="text" /></FormControl><FormMessage /></FormItem>)} />
                </div>
              </SectionCard.Content>
            </SectionCard>
          </TabsContent>

          <TabsContent value="paths" className="space-y-4 mt-3">
            <SectionCard variant="violet">
              <SectionCard.Header icon={IconFolder} title={t("forms.assetsSource.paths")} description={t("forms.assetsSource.pathsDesc")} />
              <SectionCard.Content>
                <FormField control={form.control} name="sourceDir" rules={{ required: t("forms.assetsSource.sourceDirRequired") }}
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.sourceDir")}</FormLabel><FormControl><Input {...field} placeholder="/opt/documents" type="text" /></FormControl><FormDescription>{t("forms.assetsSource.sourceDirDesc")}</FormDescription><FormMessage /></FormItem>)} />
                <FormField control={form.control} name="prefixFromReplace"
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.prefixFrom")}</FormLabel><FormControl><Input {...field} placeholder="/opt/documents" type="text" /></FormControl><FormDescription>{t("forms.assetsSource.prefixFromDesc")}</FormDescription><FormMessage /></FormItem>)} />
                <FormField control={form.control} name="prefixToReplace"
                  render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.prefixTo")}</FormLabel><FormControl><Input {...field} placeholder="https://docs.example.com/files" type="text" /></FormControl><FormDescription>{t("forms.assetsSource.prefixToDesc")}</FormDescription><FormMessage /></FormItem>)} />
              </SectionCard.Content>
            </SectionCard>
          </TabsContent>

          <TabsContent value="advanced" className="space-y-4 mt-3">
            <SectionCard variant="emerald">
              <SectionCard.Header icon={IconReplace} title={t("forms.assetsSource.advanced")} description={t("forms.assetsSource.advancedDesc")} />
              <SectionCard.Content>
                <div className="grid grid-cols-2 gap-4">
                  <FormField control={form.control} name="chunk"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.chunk")}</FormLabel><FormControl><Input {...field} placeholder="100" type="number" onChange={e => field.onChange(parseInt(e.target.value) || 0)} /></FormControl><FormMessage /></FormItem>)} />
                  <FormField control={form.control} name="encoding"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.encoding")}</FormLabel><FormControl><Input {...field} placeholder="UTF-8" type="text" /></FormControl><FormMessage /></FormItem>)} />
                </div>
                <div className="grid grid-cols-2 gap-4">
                  <FormField control={form.control} name="fileSizeField"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.fileSizeField")}</FormLabel><FormControl><Input {...field} placeholder="fileSize" type="text" /></FormControl><FormMessage /></FormItem>)} />
                  <FormField control={form.control} name="fileExtensionField"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.fileExtensionField")}</FormLabel><FormControl><Input {...field} placeholder="fileExtension" type="text" /></FormControl><FormMessage /></FormItem>)} />
                </div>
                <FormField control={form.control} name="typeInId"
                  render={({ field }) => (<FormItemTwoColumns className="rounded-lg border p-4"><FormItemTwoColumns.Left className="space-y-0.5"><FormItemTwoColumns.Label className="text-base">{t("forms.assetsSource.typeInId")}</FormItemTwoColumns.Label><FormItemTwoColumns.Description>{t("forms.assetsSource.typeInIdDesc")}</FormItemTwoColumns.Description></FormItemTwoColumns.Left><FormItemTwoColumns.Right><FormControl><GradientSwitch checked={field.value} onCheckedChange={field.onChange} /></FormControl></FormItemTwoColumns.Right></FormItemTwoColumns>)} />
                <FormField control={form.control} name="showOutput"
                  render={({ field }) => (<FormItemTwoColumns className="rounded-lg border p-4"><FormItemTwoColumns.Left className="space-y-0.5"><FormItemTwoColumns.Label className="text-base">{t("forms.assetsSource.showOutput")}</FormItemTwoColumns.Label><FormItemTwoColumns.Description>{t("forms.assetsSource.showOutputDesc")}</FormItemTwoColumns.Description></FormItemTwoColumns.Left><FormItemTwoColumns.Right><FormControl><GradientSwitch checked={field.value} onCheckedChange={field.onChange} /></FormControl></FormItemTwoColumns.Right></FormItemTwoColumns>)} />
              </SectionCard.Content>
            </SectionCard>
            <SectionCard variant="amber">
              <SectionCard.Header icon={IconScan} title={t("forms.assetsSource.ocr")} description={t("forms.assetsSource.ocrDesc")} />
              <SectionCard.Content>
                <div className="grid grid-cols-2 gap-4">
                  <FormField control={form.control} name="ocrLanguage"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.ocrLanguage")}</FormLabel><FormControl><Input {...field} value={field.value ?? ""} placeholder="eng" type="text" /></FormControl><FormDescription>{t("forms.assetsSource.ocrLanguageDesc")}</FormDescription><FormMessage /></FormItem>)} />
                  <FormField control={form.control} name="ocrDpi"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.ocrDpi")}</FormLabel><FormControl><Input {...field} value={field.value ?? ""} placeholder="300" type="number" min={72} max={1200} onChange={e => field.onChange(optionalNumber(e.target.value))} /></FormControl><FormDescription>{t("forms.assetsSource.ocrDpiDesc")}</FormDescription><FormMessage /></FormItem>)} />
                </div>
                <div className="grid grid-cols-2 gap-4">
                  <FormField control={form.control} name="ocrMinCharsPerPage"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.ocrMinCharsPerPage")}</FormLabel><FormControl><Input {...field} value={field.value ?? ""} placeholder="10" type="number" min={0} onChange={e => field.onChange(optionalNumber(e.target.value))} /></FormControl><FormDescription>{t("forms.assetsSource.ocrMinCharsPerPageDesc")}</FormDescription><FormMessage /></FormItem>)} />
                  <FormField control={form.control} name="ocrMaxUnmappedCharsPerPage"
                    render={({ field }) => (<FormItem><FormLabel>{t("forms.assetsSource.ocrMaxUnmappedCharsPerPage")}</FormLabel><FormControl><Input {...field} value={field.value ?? ""} placeholder="10" type="number" min={0} step="any" onChange={e => field.onChange(optionalNumber(e.target.value))} /></FormControl><FormDescription>{t("forms.assetsSource.ocrMaxUnmappedCharsPerPageDesc")}</FormDescription><FormMessage /></FormItem>)} />
                </div>
                <FormField control={form.control} name="ocrInlineImages"
                  render={({ field }) => (<FormItemTwoColumns className="rounded-lg border p-4"><FormItemTwoColumns.Left className="space-y-0.5"><FormItemTwoColumns.Label className="text-base">{t("forms.assetsSource.ocrInlineImages")}</FormItemTwoColumns.Label><FormItemTwoColumns.Description>{t("forms.assetsSource.ocrInlineImagesDesc")}</FormItemTwoColumns.Description></FormItemTwoColumns.Left><FormItemTwoColumns.Right><FormControl><GradientSwitch checked={field.value ?? false} onCheckedChange={field.onChange} /></FormControl></FormItemTwoColumns.Right></FormItemTwoColumns>)} />
              </SectionCard.Content>
            </SectionCard>
          </TabsContent>
        </Tabs>
      </form>
    </Form>
  )
}
