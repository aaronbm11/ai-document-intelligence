import { QueryClientProvider } from '@tanstack/react-query'
import { useState } from 'react'
import { createBrowserRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { createQueryClient } from '@/api/queryClient'
import { ReviewerProvider } from '@/features/review/ReviewerContext'
import { UploadProvider } from '@/features/upload/UploadContext'
import { I18nProvider } from '@/i18n'
import { routes } from './routes'

/** La aplicación entera. El enrutador viene de fuera porque escucha al navegador desde que se crea. */
export function App({ router }: { router: ReturnType<typeof createBrowserRouter> }) {
  const [queryClient] = useState(createQueryClient)
  return (
    <I18nProvider>
      <QueryClientProvider client={queryClient}>
        <UploadProvider>
          <ReviewerProvider>
            <RouterProvider router={router} />
          </ReviewerProvider>
        </UploadProvider>
      </QueryClientProvider>
    </I18nProvider>
  )
}

export function createRouter() {
  return createBrowserRouter(routes)
}
