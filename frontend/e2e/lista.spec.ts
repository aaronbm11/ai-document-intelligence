import { expect } from '@playwright/test'
import { blankPdf } from './pdfs'
import { test, uploadWithApi } from './web'

// Spec: web-document-list / Requirement: Lista contra el backend real / Scenario: Documento pendiente en la web real
test('documento pendiente en la web real', async ({ page, request }) => {
  await uploadWithApi(request, 'blanco.pdf', await blankPdf())

  await page.goto('/documents?reviewStatus=PENDING')

  const row = page.getByRole('row').filter({ hasText: 'blanco.pdf' }).first()
  await expect(row).toContainText('Necesita revisión')
  await expect(row).toContainText('Pendiente')
  await expect(row).toContainText('Sin IA')
})
