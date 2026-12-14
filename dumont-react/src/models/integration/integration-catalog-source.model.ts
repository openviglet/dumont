export type TurIntegrationCatalogSource = {
  id: string;
  name: string;
  description: string;
  /** URL serving this institution's already-normalized catalog JSON. */
  catalogUrl: string;
  /** Optional request header sent when fetching the catalog (e.g. an API key header). */
  authHeaderName: string;
  authHeaderValue: string;
  locale: string;
  /** A declarative JSON API manifest (D92); when set it replaces `catalogUrl`. */
  jsonApiManifest?: string;
  /** JSON object of the values the manifest's `{secret:NAME}` placeholders resolve to. */
  jsonApiSecrets?: string;
  /** An OAI-PMH 2.0 base URL (D315); when set the source harvests it instead of `catalogUrl`. */
  oaiPmhBaseUrl?: string;
  /** The OAI-PMH metadata format to harvest; blank means `oai_dc`. */
  oaiPmhMetadataPrefix?: string;
  /** The OAI-PMH set to harvest; blank means the whole repository. */
  oaiPmhSet?: string;
  /**
   * Also read each record's full text, from the repository's own host only. Off unless set, except
   * under the DSpace profile, where only `false` turns it off.
   */
  oaiPmhFullText?: boolean;
  /** Also index the full text page by page, so a hit can name its page (D388); off unless `true`. */
  oaiPmhFullTextPages?: boolean;
  /** How the repository is read (D314): `generic` Dublin Core (the default) or `dspace`. */
  oaiPmhProfile?: "generic" | "dspace";
  /**
   * The source's own facet titles over its schema's (D380), as JSON text: field name to locale to
   * title, e.g. `{"community": {"pt_BR": "Programas"}}`. Set through the API or an import file; the
   * form carries it through a save untouched.
   */
  oaiPmhLabels?: string;
  /** The DSpace REST API base, e.g. `https://repo.example/server/api`; the DSpace profile only. */
  dspaceRestUrl?: string;
  /**
   * Where the DSpace profile lists items from (D378): `auto` (the default) lists through REST when
   * a full harvest finds the OAI index empty while REST reports items; `oai` and `rest` force one.
   */
  dspaceListing?: "auto" | "oai" | "rest";
  /** The `site_key` every DSpace record carries; blank means the OAI-PMH base URL's host. */
  siteKey?: string;
  /** OCR of the full text's scanned PDF pages (D384); off unless `true`. */
  ocrEnabled?: boolean;
  /** The OCR settings, as an assets source has them; null keeps the default. */
  ocrInlineImages?: boolean | null;
  ocrLanguage?: string | null;
  ocrDpi?: number | null;
  ocrMinCharsPerPage?: number | null;
  ocrMaxUnmappedCharsPerPage?: number | null;
  /** Turing Semantic Navigation site(s) this source publishes to. */
  turSNSites: string[];
};
