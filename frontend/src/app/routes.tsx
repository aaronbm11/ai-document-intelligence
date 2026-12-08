import type { RouteObject } from 'react-router'
import { DocumentsPage } from '@/features/documents/DocumentsPage'
import { DocumentPage } from '@/features/review/DocumentPage'
import { UploadPage } from '@/features/upload/UploadPage'
import { CrashPage } from './CrashPage'
import { Layout } from './Layout'
import { NotFoundPage } from './NotFoundPage'

export const routes: RouteObject[] = [
  {
    element: <Layout />,
    errorElement: <CrashPage />,
    children: [
      { index: true, element: <UploadPage /> },
      { path: 'documents', element: <DocumentsPage /> },
      { path: 'documents/:id', element: <DocumentPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
