import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App, createRouter } from '@/app/App'
import '@/styles/index.css'

const root = document.getElementById('root')
if (!root) {
  throw new Error('falta #root en index.html')
}
createRoot(root).render(
  <StrictMode>
    <App router={createRouter()} />
  </StrictMode>,
)
