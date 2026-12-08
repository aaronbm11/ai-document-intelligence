import { Navigate, type RouteObject } from 'react-router'
import { DocumentsPage } from '@/features/documents/DocumentsPage'
import { CrashPage } from './CrashPage'
import { Layout } from './Layout'
import { NotFoundPage } from './NotFoundPage'

export const routes: RouteObject[] = [
  {
    element: <Layout />,
    errorElement: <CrashPage />,
    children: [
      { index: true, element: <Navigate to="/documents" replace /> },
      { path: 'documents', element: <DocumentsPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
