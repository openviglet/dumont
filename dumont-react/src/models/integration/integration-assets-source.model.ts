export type TurIntegrationAssetsSource = {
  id: string;
  name: string;
  description: string;
  sourceDir: string;
  prefixFromReplace: string;
  prefixToReplace: string;
  site: string;
  locale: string;
  contentType: string;
  chunk: number;
  typeInId: boolean;
  fileSizeField: string;
  fileExtensionField: string;
  encoding: string;
  showOutput: boolean;
  /** OCR settings of this source; null keeps the default (D357). */
  ocrInlineImages?: boolean | null;
  ocrLanguage?: string | null;
  ocrDpi?: number | null;
  ocrMinCharsPerPage?: number | null;
  ocrMaxUnmappedCharsPerPage?: number | null;
  turSNSites: string[];
};
