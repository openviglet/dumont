/*
 * D362 — moving source configuration between instances from the console.
 *
 * D362: every source list (AEM, DB, web crawler) offers "Export all (ZIP)" and "Import ZIP",
 * against the plugin's own `/export` and `/import`. What a list can get wrong is the URL — each
 * plugin owns a different one — and forgetting to reload after an import, so both are pinned.
 *
 * D366: that import is the only one a list has. It asks the server's replace dry run first, merges
 * at once when nothing would be overwritten, and otherwise asks before it replaces anything.
 */
import { fireEvent, screen, waitFor } from "@testing-library/react"
import { toast } from "@viglet/viglet-design-system"
import axios, { type AxiosRequestConfig } from "axios"
import { beforeEach, describe, expect, it, vi } from "vitest"

import IntegrationInstanceAssetsSourceListPage from "@/pages/integration.instance.assets.source.list.page"
import IntegrationInstanceDbSourceListPage from "@/pages/integration.instance.db.source.list.page"
import IntegrationInstanceWcSourceListPage from "@/pages/integration.instance.wc.source.list.page"
import { filenameFrom } from "@/services/integration/source-archive.service"

import { renderSurface } from "./support/harness"

beforeEach(() => {
  vi.restoreAllMocks()
})

type Plan = { create: string[]; overwrite: string[]; remove: string[]; invalid: string[] }

/** Answers the dry run with `plan` and records every real import, the way the plugins do. */
function stubImport(plan: Plan, onImport: () => void = () => {}) {
  return vi.spyOn(axios, "post").mockImplementation(async (_url: string, _body?: unknown, config?: AxiosRequestConfig) => {
    if ((config?.params as { dryRun?: boolean } | undefined)?.dryRun) return { data: plan, status: 200 } as never
    onImport()
    return { data: {}, status: 200 } as never
  })
}

async function openActions() {
  const [trigger] = await screen.findAllByRole("button", { name: /actions/i })
  fireEvent.pointerDown(trigger, { button: 0, ctrlKey: false, pointerType: "mouse" })
}

describe("D362: export all and import from a source list", () => {
  it("imports a zip into an empty DB list through the DB plugin, then reloads the list", async () => {
    let listed: unknown[] = []
    vi.spyOn(axios, "get").mockImplementation(async (url: string) => {
      if (url.endsWith("/db/source")) return { data: listed, status: 200 } as never
      throw new Error(`no stub for GET ${url}`)
    })
    const post = stubImport({ create: ["products"], overwrite: [], remove: [], invalid: [] }, () => {
      listed = [{ id: "db-1", name: "products", description: "" }]
    })
    const success = vi.spyOn(toast, "success")

    renderSurface(<IntegrationInstanceDbSourceListPage />, {
      pattern: "/integration/:id/db-source",
      path: "/integration/local/db-source",
    })
    fireEvent.click(await screen.findByRole("button", { name: /Import ZIP/ }))
    const zip = new File(["PK"], "db-sources.zip", { type: "application/zip" })
    fireEvent.change(screen.getByLabelText("Import ZIP or JSON"), { target: { files: [zip] } })

    await waitFor(() => expect(post).toHaveBeenCalledTimes(2))
    expect(post.mock.calls[0][0]).toBe("/v2/integration/local/db/source/import")
    expect(post.mock.calls[0][2]).toMatchObject({ params: { mode: "replace", dryRun: true } })
    // Nothing to overwrite: merged at once, no dialog.
    expect(post.mock.calls[1][0]).toBe("/v2/integration/local/db/source/import")
    expect(post.mock.calls[1][2]).toMatchObject({ params: { mode: "merge" } })
    expect((post.mock.calls[1][1] as FormData).get("file")).toBe(zip)
    await waitFor(() =>
      expect(success).toHaveBeenCalledWith("Sources imported: 1 created, 0 replaced, 0 deleted."))
    expect(await screen.findByText("products")).toBeDefined()
    expect(screen.queryByRole("dialog")).toBeNull()
  })

  it("D366: names the sources a file would replace and merges only once confirmed", async () => {
    vi.spyOn(axios, "get").mockResolvedValue({ data: [], status: 200 } as never)
    const post = stubImport({ create: ["news"], overwrite: ["products"], remove: ["legacy"], invalid: [] })

    renderSurface(<IntegrationInstanceDbSourceListPage />, {
      pattern: "/integration/:id/db-source",
      path: "/integration/local/db-source",
    })
    await screen.findByRole("button", { name: /Import ZIP or JSON/ })
    const json = new File(["{}"], "export.json", { type: "application/json" })
    fireEvent.change(screen.getByLabelText("Import ZIP or JSON"), { target: { files: [json] } })

    const dialog = await screen.findByRole("dialog")
    expect(dialog.textContent).toContain("1 will be replaced:")
    expect(dialog.textContent).toContain("products")
    expect(dialog.textContent).toContain("news")
    expect(post).toHaveBeenCalledTimes(1)

    fireEvent.click(screen.getByRole("button", { name: "Import and replace" }))
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2))
    expect(post.mock.calls[1][2]).toMatchObject({ params: { mode: "merge" } })
  })

  it("D366: the delete option switches the confirmed import to replace", async () => {
    vi.spyOn(axios, "get").mockResolvedValue({ data: [], status: 200 } as never)
    const post = stubImport({ create: [], overwrite: ["products"], remove: ["legacy"], invalid: [] })
    const success = vi.spyOn(toast, "success")

    renderSurface(<IntegrationInstanceAssetsSourceListPage />, {
      pattern: "/integration/:id/assets-source",
      path: "/integration/local/assets-source",
    })
    await screen.findByRole("button", { name: /Import ZIP or JSON/ })
    const zip = new File(["PK"], "assets-sources.zip", { type: "application/zip" })
    fireEvent.change(screen.getByLabelText("Import ZIP or JSON"), { target: { files: [zip] } })

    await screen.findByRole("dialog")
    expect(post.mock.calls[0][0]).toBe("/v2/integration/local/assets/source/import")
    fireEvent.click(screen.getByRole("checkbox"))
    expect(await screen.findByText("legacy")).toBeDefined()
    fireEvent.click(screen.getByRole("button", { name: "Import, replace and delete" }))

    await waitFor(() => expect(post).toHaveBeenCalledTimes(2))
    expect(post.mock.calls[1][2]).toMatchObject({ params: { mode: "replace" } })
    await waitFor(() =>
      expect(success).toHaveBeenCalledWith("Sources imported: 0 created, 1 replaced, 1 deleted."))
  })

  it("D366: a name the server refuses blocks the confirm", async () => {
    vi.spyOn(axios, "get").mockResolvedValue({ data: [], status: 200 } as never)
    const post = stubImport({ create: ["ok"], overwrite: [], remove: [], invalid: ["bad name"] })

    renderSurface(<IntegrationInstanceDbSourceListPage />, {
      pattern: "/integration/:id/db-source",
      path: "/integration/local/db-source",
    })
    await screen.findByRole("button", { name: /Import ZIP or JSON/ })
    fireEvent.change(screen.getByLabelText("Import ZIP or JSON"), {
      target: { files: [new File(["{}"], "export.json")] },
    })

    expect((await screen.findByRole("alert")).textContent).toContain("bad name")
    expect((screen.getByRole("button", { name: "Import and replace" }) as HTMLButtonElement).disabled).toBe(true)
    expect(post).toHaveBeenCalledTimes(1)
  })

  it("D365: the import picker takes the export.json out of a zip as well as the zip", async () => {
    vi.spyOn(axios, "get").mockResolvedValue({ data: [], status: 200 } as never)

    renderSurface(<IntegrationInstanceDbSourceListPage />, {
      pattern: "/integration/:id/db-source",
      path: "/integration/local/db-source",
    })
    await screen.findByRole("button", { name: /Import ZIP or JSON/ })

    expect(screen.getByLabelText("Import ZIP or JSON").getAttribute("accept")).toBe(".zip,.json")
  })

  it("exports every web-crawler source from the WC plugin's export", async () => {
    const get = vi.spyOn(axios, "get").mockImplementation(async (url: string) => {
      if (url.endsWith("/wc/source")) {
        return { data: [{ id: "wc-1", title: "Docs", url: "https://docs.example" }], status: 200 } as never
      }
      if (url.endsWith("/wc/source/export")) {
        return {
          data: new Blob(["PK"]),
          status: 200,
          headers: { "content-disposition": "attachment;filename=WC_2026-11-26.zip" },
        } as never
      }
      throw new Error(`no stub for GET ${url}`)
    })
    const createObjectURL = vi.fn(() => "blob:x")
    Object.assign(URL, { createObjectURL, revokeObjectURL: vi.fn() })
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {})

    renderSurface(<IntegrationInstanceWcSourceListPage />, {
      pattern: "/integration/:id/wc-source",
      path: "/integration/local/wc-source",
    })
    await screen.findByText("Docs")
    await openActions()
    fireEvent.click(await screen.findByRole("menuitem", { name: /Export all \(ZIP\)/ }))

    await waitFor(() => expect(click).toHaveBeenCalledTimes(1))
    const exportCall = get.mock.calls.find(([url]) => url.endsWith("/export"))
    expect(exportCall?.[0]).toBe("/v2/integration/local/wc/source/export")
    expect(exportCall?.[1]).toMatchObject({ responseType: "blob" })
    expect((click.mock.contexts[0] as HTMLAnchorElement).download).toBe("WC_2026-11-26.zip")
  })

  it("reads the server's file name from Content-Disposition", () => {
    expect(filenameFrom("attachment;filename=Aem_2026-11-26_101500.zip")).toBe("Aem_2026-11-26_101500.zip")
    expect(filenameFrom('attachment; filename="db sources.zip"')).toBe("db sources.zip")
    expect(filenameFrom(undefined)).toBeNull()
  })
})
