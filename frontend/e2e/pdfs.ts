import { chromium, type Page } from '@playwright/test'
import { HTML_ISSUER, HTML_ISSUER_MARK, TWO_LINE_MARK, WRONG_PAGE_MARK, WRONG_TOTAL_MARK } from './llm-falso.ts'
import { uniqueReference } from './web.ts'

/**
 * Los PDF de prueba, creados con Chromium a partir de HTML. Sus textos son los de las salidas grabadas que usa el LLM
 * falso, así que cada cita aparece en la página. Cada llamada da un fichero nuevo, que no es un duplicado.
 */
const style = `
  @page { size: A4; margin: 0 }
  body { margin: 0 }
  .page + .page { break-before: page }
  .page { box-sizing: border-box; width: 210mm; height: 296mm; padding: 22mm 20mm;
    font: 11pt/1.5 Arial, 'Liberation Sans', sans-serif; color: #1c2b36; background: #fff; position: relative }
  header { display: flex; justify-content: space-between; border-bottom: 2pt solid #1f4e79; padding-bottom: 6mm }
  h1 { margin: 0; font-size: 17pt; color: #1f4e79 }
  p { margin: 0 }
  .company { text-align: right }
  .company b { font-size: 13pt }
  .box { margin: 9mm 0; padding: 4mm 5mm; background: #eef3f8 }
  table { width: 100%; border-collapse: collapse }
  th { text-align: left; font-size: 9pt; color: #1f4e79; border-bottom: 1pt solid #1f4e79 }
  th, td { padding: 2.5mm 2mm }
  td { border-bottom: .5pt solid #c8d3dd }
  .n { text-align: right }
  .totals { margin: 8mm 2mm 0 auto; text-align: right }
  .totals b { display: block; margin-top: 2mm; font-size: 14pt }
  img { position: absolute; inset: 0; width: 210mm; height: 296mm }
  footer { position: absolute; bottom: 14mm; font-size: 8pt; color: #6b7a86 }
`

const invoiceHtml = ({ issuer = 'Suministros Levante SL', mark = '' } = {}) => `
  <header>
    <div><h1>FACTURA Nº F-2026/001</h1><p>Fecha: 27/11/2026</p></div>
    <div class="company"><b>${escapeHtml(issuer)}</b><p>NIF B-12345674</p><p>C/ Mayor 1, Valencia</p></div>
  </header>
  <div class="box"><p>Cliente: Talleres Norte SA</p><p>CIF A87654323</p></div>
  <table>
    <tr><th>Concepto</th><th class="n">Cant.</th><th class="n">Precio</th><th class="n">Importe</th></tr>
    <tr><td>Tornillos M6</td><td class="n">100</td><td class="n">1,00</td><td class="n">100,00</td></tr>
    <tr><td>Tuercas M6</td><td class="n">50</td><td class="n">1,00</td><td class="n">50,00</td></tr>
  </table>
  <div class="totals"><p>Base imponible 150,00</p><p>IVA 21% s/ 150,00: 31,50</p><b>TOTAL 181,50 €</b></div>
  <footer>Copia ${uniqueReference()} ${mark}</footer>`

const escapeHtml = (text: string) => text.replaceAll('&', '&amp;').replaceAll('<', '&lt;')

const termsHtml = (title: string) => `
  <h1>${title}</h1>
  <p>El comprador revisa el material en el momento de la entrega.</p>
  <p>Las devoluciones se aceptan durante treinta días.</p>`

const deliveryNoteHtml = () => `
  <header>
    <div><h1>ALBARÁN Nº ALB-0457</h1><p>Fecha: 03/11/2026</p></div>
    <div class="company"><b>Suministros Levante SL</b><p>NIF B12345674</p></div>
  </header>
  <div class="box">
    <p>Cliente: Obra C/ Sol 4</p><p>Entrega en: C/ Sol 4, Valencia</p>
    <p>Pedido: PED-88</p><p>Factura: F-2026/001</p><p>Transportista: Transportes Rápidos SL</p>
    <p>Bultos: 3</p><p>Peso: 12,5 kg</p>
  </div>
  <table>
    <tr><th>Código</th><th>Artículo</th><th>Cantidad</th></tr>
    <tr><td>TM6</td><td>Tornillos M6</td><td>100 ud</td></tr>
  </table>
  <p class="totals">Recibí conforme</p>
  <footer>Copia ${uniqueReference()}</footer>`

async function withPage<T>(pages: string[], action: (page: Page) => Promise<T>): Promise<T> {
  const sheets = pages.map((page) => `<div class="page">${page}</div>`).join('')
  // Siempre Chromium, también en los tests de Firefox, que no sabe crear PDF.
  const browser = await chromium.launch()
  try {
    const page = await browser.newPage({ viewport: { width: 794, height: 1123 }, deviceScaleFactor: 3 })
    await page.setContent(`<!doctype html><html lang="es"><style>${style}</style><body>${sheets}</body></html>`)
    return await action(page)
  } finally {
    await browser.close()
  }
}

const pdfOf = (...pages: string[]) =>
  withPage(pages, (page) => page.pdf({ preferCSSPageSize: true, printBackground: true }))

/** Factura F-2026/001, con texto. */
export const invoicePdf = () => pdfOf(invoiceHtml())

/** La factura, pero el LLM falso dice que su número está en la página 9. */
export const wrongPageInvoicePdf = () => pdfOf(invoiceHtml({ mark: WRONG_PAGE_MARK }))

/** La factura dudosa: el LLM falso lee mal su total, 180,00 en lugar de 181,50. */
export const doubtfulInvoicePdf = () => pdfOf(invoiceHtml({ mark: WRONG_TOTAL_MARK }))

/** La factura, pero el LLM falso da las direcciones en dos renglones, y la del cliente sin respaldo. */
export const twoLineInvoicePdf = () => pdfOf(invoiceHtml({ mark: TWO_LINE_MARK }))

/** La factura, con un emisor que es HTML. */
export const htmlIssuerInvoicePdf = () => pdfOf(invoiceHtml({ issuer: HTML_ISSUER, mark: HTML_ISSUER_MARK }))

/** Tres páginas: la factura, unas condiciones escaneadas y otras con texto. */
export async function threePageInvoicePdf(): Promise<Buffer> {
  const image = await imageOf(termsHtml('Condiciones de entrega'))
  return pdfOf(invoiceHtml(), image, termsHtml('Condiciones de venta'))
}

/** Albarán ALB-0457, con texto. */
export const deliveryNotePdf = () => pdfOf(deliveryNoteHtml())

/** Unas condiciones que el LLM falso no conoce: el procesado acaba con un error del proveedor. */
export const unknownPdf = () => pdfOf(termsHtml(`Condiciones ${uniqueReference()}`))

/** Una página que es solo una imagen, como las de un escáner. */
async function imageOf(html: string): Promise<string> {
  const image = await withPage([html], (page) => page.screenshot({ type: 'png' }))
  return `<img alt="" src="data:image/png;base64,${image.toString('base64')}">`
}

/** La misma factura, escaneada. */
export const scannedInvoicePdf = async () => pdfOf(await imageOf(invoiceHtml()))

/** Una página en blanco, sin texto. El comentario final lo hace distinto en cada llamada. */
export async function blankPdf(): Promise<Buffer> {
  const pdf = await withPage([], async (page) => {
    await page.setContent('<!doctype html><html lang="es"><body></body></html>')
    return page.pdf({ format: 'A4' })
  })
  return Buffer.concat([pdf, Buffer.from(`\n% ${uniqueReference()}\n`)])
}
