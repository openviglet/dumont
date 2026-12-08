import type { TurIntegrationAemSource } from "@/models/integration/integration-aem-source.model";

/**
 * Strip every id from an AEM source payload, at every depth.
 *
 * An export — or a wizard's draft — carries the ids of the source it came from, and creating with
 * them either collides with that source or silently edits it. The walk has to reach the leaves:
 * locale paths, attribute specifications, models, and each model's target attributes and their
 * source attributes.
 *
 * Exported for the creation wizard (D54); the list import that also used it moved to the server (D366). The wizard had its
 * own copy, written with `any` at every level — six of them, and a second place for the walk to
 * fall out of step with the model.
 */
export function stripAemSourceIds(payload: Partial<TurIntegrationAemSource>) {
  delete (payload as { id?: string }).id;
  payload.localePaths?.forEach((lp) => delete (lp as { id?: string }).id);
  payload.attributeSpecifications?.forEach((spec) => delete (spec as { id?: string }).id);
  payload.models?.forEach((model) => {
    delete (model as { id?: string }).id;
    model.targetAttrs?.forEach((ta) => {
      delete (ta as { id?: string }).id;
      ta.sourceAttrs?.forEach((sa) => delete (sa as { id?: string }).id);
    });
  });
}
