/*
 * D384 — the catalog source form turns on OCR of a repository's scanned PDFs.
 *
 * Only the PDFs read for full text are OCR'd, so the card follows the full-text switch, and its
 * settings show only once OCR is on. This pins that the form saves OCR and its settings, and
 * offers nothing while full text is off.
 */
import { fireEvent, screen, waitFor } from "@testing-library/react"
import axios from "axios"
import { beforeEach, describe, expect, it, vi } from "vitest"

import { IntegrationCatalogSourceForm } from "@/components/integration/integration.catalog.source.form"
import type { TurIntegrationCatalogSource } from "@/models/integration/integration-catalog-source.model"

import { renderSurface } from "./support/harness"

const SOURCE: TurIntegrationCatalogSource = {
  id: "7",
  name: "Repository",
  description: "",
  catalogUrl: "",
  authHeaderName: "",
  authHeaderValue: "",
  locale: "pt_BR",
  oaiPmhBaseUrl: "https://repo.example/server/oai/request",
  turSNSites: ["acervo"],
}

function renderForm(value: TurIntegrationCatalogSource) {
  return renderSurface(
    <IntegrationCatalogSourceForm value={value} isNew={false} integrationId="local" sourceId="7" tab="connection" />,
    { pattern: "/integration/:id/catalog-source/:sourceId/:tab", path: "/integration/local/catalog-source/7/connection" },
  )
}

beforeEach(() => {
  vi.restoreAllMocks()
})

describe("D384: the catalog source form OCRs scanned PDFs", () => {
  it("offers OCR only while full text is on, and its settings only once OCR is", () => {
    renderForm(SOURCE)
    expect(screen.queryByRole("switch", { name: "OCR scanned PDFs" })).toBeNull()

    fireEvent.click(screen.getByRole("switch", { name: "Full text from PDFs" }))
    const ocr = screen.getByRole("switch", { name: "OCR scanned PDFs" })
    expect(ocr.getAttribute("aria-checked")).toBe("false")
    expect(screen.queryByPlaceholderText("eng")).toBeNull()

    fireEvent.click(ocr)
    expect(screen.getByPlaceholderText("eng")).toBeDefined()
  })

  it("saves OCR on with its language and DPI", async () => {
    const put = vi.spyOn(axios, "put").mockResolvedValue({ data: SOURCE, status: 200 } as never)
    const { container } = renderForm({ ...SOURCE, oaiPmhFullText: true })

    fireEvent.click(screen.getByRole("switch", { name: "OCR scanned PDFs" }))
    fireEvent.change(screen.getByPlaceholderText("eng"), { target: { value: "por+eng" } })
    fireEvent.change(screen.getByPlaceholderText("300"), { target: { value: "200" } })
    const form = container.querySelector("form")
    if (!form) throw new Error("the catalog source form did not render")
    fireEvent.submit(form)

    await waitFor(() => expect(put).toHaveBeenCalledTimes(1))
    expect(put.mock.calls[0][1]).toMatchObject({ ocrEnabled: true, ocrLanguage: "por+eng", ocrDpi: 200 })
  })

  it("D388: saves page-by-page full text, offered only while full text is on", async () => {
    const put = vi.spyOn(axios, "put").mockResolvedValue({ data: SOURCE, status: 200 } as never)
    const { container } = renderForm(SOURCE)
    expect(screen.queryByRole("switch", { name: "Page by page" })).toBeNull()

    fireEvent.click(screen.getByRole("switch", { name: "Full text from PDFs" }))
    fireEvent.click(screen.getByRole("switch", { name: "Page by page" }))
    const form = container.querySelector("form")
    if (!form) throw new Error("the catalog source form did not render")
    fireEvent.submit(form)

    await waitFor(() => expect(put).toHaveBeenCalledTimes(1))
    expect(put.mock.calls[0][1]).toMatchObject({ oaiPmhFullText: true, oaiPmhFullTextPages: true })
  })
})
