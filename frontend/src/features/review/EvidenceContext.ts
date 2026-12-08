import { createContext, useContext } from 'react'
import type { Evidence } from '@/pdf/PdfViewer'

interface EvidenceContextValue {
  /** Campo cuya evidencia se está enseñando. */
  active: string | null
  /** Enseña una cita en el visor. `origin` es el botón pulsado, al que se vuelve en pantallas estrechas. */
  show: (path: string, evidence: Evidence, origin: HTMLElement) => void
}

export const EvidenceContext = createContext<EvidenceContextValue>({ active: null, show: () => {} })

export const useEvidence = () => useContext(EvidenceContext)
