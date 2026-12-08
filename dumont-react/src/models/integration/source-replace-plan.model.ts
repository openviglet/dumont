/** How a source import treats the sources an instance already has (D363, D367). */
export type SourceImportMode = "add" | "replace" | "merge";

/**
 * What an import would do, by source name, as `POST {sourceUrl}/import?mode=…&dryRun=true` answers
 * it (D364). Nothing is written to produce it. `remove` is empty for a merge; a non-empty `invalid`
 * means the import would be refused.
 */
export type SourceReplacePlan = {
  create: string[];
  overwrite: string[];
  remove: string[];
  invalid: string[];
};
