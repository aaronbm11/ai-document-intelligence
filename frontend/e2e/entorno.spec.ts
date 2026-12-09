import { expect } from '@playwright/test'
import { deliveryNotePdf, invoicePdf, scannedInvoicePdf } from './pdfs'
import { test, uploadWithApi } from './web'

/** Los PDF de prueba, Tesseract y el LLM falso encajan: de ellos dependen los demás tests con navegador. */
for (const { name, pdf, documentType } of [
  { name: 'factura.pdf', pdf: invoicePdf, documentType: 'INVOICE' },
  { name: 'albaran.pdf', pdf: deliveryNotePdf, documentType: 'DELIVERY_NOTE' },
]) {
  test(`${name} se procesa sin incidencias`, async ({ request }) => {
    expect(await uploadWithApi(request, name, await pdf())).toMatchObject({
      status: 'VALID',
      documentType,
      llm: { calls: [{ model: 'claude-haiku-5-5' }, { model: 'claude-opus-5-5' }] },
    })
  })
}

test('una factura escaneada se lee con OCR', async ({ request }) => {
  expect(await uploadWithApi(request, 'escaneada.pdf', await scannedInvoicePdf())).toMatchObject({
    outcome: 'EXTRACTED',
    documentType: 'INVOICE',
    processing: { ocrPages: [1], pages: [{ number: 1, source: 'OCR' }] },
  })
})
