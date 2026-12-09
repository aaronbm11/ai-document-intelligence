// @vitest-environment node
import { once } from 'node:events'
import { readFileSync } from 'node:fs'
import type { AddressInfo } from 'node:net'
import { afterAll, beforeAll, expect, test } from 'vitest'
import { API_KEY, createFakeLlm, HTML_ISSUER, HTML_ISSUER_MARK, TWO_LINE_MARK, WRONG_PAGE_MARK, WRONG_TOTAL_MARK } from './llm-falso'

const fixtures = `${import.meta.dirname}/../../backend/src/test/resources/fixtures/raw`
const server = createFakeLlm({ fixtures, delayMillis: 0 })
let url = ''

beforeAll(async () => {
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  url = `http://127.0.0.1:${(server.address() as AddressInfo).port}`
})

afterAll(() => {
  server.close()
})

/** Petición con la forma de las del backend: el texto del documento y las claves de la salida que espera. */
async function ask(text: string, outputKeys: string[], key = API_KEY) {
  const response = await fetch(`${url}/v1/messages`, {
    method: 'POST',
    headers: { 'x-api-key': key, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      model: 'claude-opus-5-5',
      messages: [{ role: 'user', content: `<document><page number="1">${text}</page></document>` }],
      output_config: {
        format: { schema: { properties: Object.fromEntries(outputKeys.map((name) => [name, {}])) } },
      },
    }),
  })
  return { status: response.status, body: (await response.json()) as { content?: { text: string }[] } }
}

test('se identifica', async () => {
  expect(await (await fetch(`${url}/identidad`)).text()).toBe('docintel-llm-falso')
})

test('clasifica y extrae según el número del documento', async () => {
  const classification = await ask('ALBARÁN Nº ALB-\n0457, Factura: F-2026/001', ['candidates', 'reason'])
  const extraction = await ask('FACTURA Nº F-2026/001', ['number', 'total'])

  expect(JSON.parse(classification.body.content?.[0]?.text ?? '')).toMatchObject({ candidates: ['DELIVERY_NOTE'] })
  expect(extraction.body.content?.[0]?.text).toBe(readFileSync(`${fixtures}/invoice-f-2026-001.json`, 'utf8'))
})

test('las facturas marcadas cambian un campo', async () => {
  const wrongPage = await ask(`FACTURA Nº F-2026/001 ${WRONG_PAGE_MARK}`, ['number'])
  const html = await ask(`FACTURA Nº F-2026/001 ${HTML_ISSUER_MARK}`, ['number'])
  const wrongTotal = await ask(`FACTURA Nº F-2026/001 ${WRONG_TOTAL_MARK}`, ['number'])
  const twoLines = await ask(`FACTURA Nº F-2026/001 ${TWO_LINE_MARK}`, ['number'])

  expect(JSON.parse(wrongPage.body.content?.[0]?.text ?? '')).toMatchObject({ number: { page: 9 }, total: { page: 1 } })
  expect(JSON.parse(html.body.content?.[0]?.text ?? '')).toMatchObject({
    number: { page: 1 },
    issuer: { name: { value: HTML_ISSUER }, taxId: { value: 'B-12345674' } },
  })
  expect(JSON.parse(wrongTotal.body.content?.[0]?.text ?? '')).toMatchObject({
    total: { value: '180.00', quote: 'TOTAL 181,50' },
  })
  expect(JSON.parse(twoLines.body.content?.[0]?.text ?? '')).toMatchObject({
    issuer: { address: { value: 'C/ Mayor 1\n28001 Madrid' } },
  })
})

test('rechaza otra clave y un documento que no conoce', async () => {
  expect((await ask('FACTURA Nº F-2026/001', ['candidates'], 'sk-ant-otra')).status).toBe(401)
  expect((await ask('Receta de croquetas', ['candidates'])).status).toBe(400)
})
