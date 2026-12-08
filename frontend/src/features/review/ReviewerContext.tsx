import { createContext, type ReactNode, useContext, useMemo, useState } from 'react'
import { rememberedReviewer, rememberReviewer } from '@/app/preferences'

interface Reviewer {
  name: string
  remembered: boolean
  setName: (name: string) => void
  setRemembered: (remembered: boolean) => void
}

const ReviewerContext = createContext<Reviewer | null>(null)

/** Nombre de quien revisa. Dura lo que la página abierta y solo se guarda en el navegador si la persona lo pide. */
export function ReviewerProvider({ children }: { children: ReactNode }) {
  const [initial] = useState(rememberedReviewer)
  const [name, setName] = useState(initial ?? '')
  const [remembered, setRemembered] = useState(initial !== null)
  const value = useMemo<Reviewer>(() => {
    const store = (next: string, remember: boolean) => rememberReviewer(remember ? next.trim() || null : null)
    return {
      name,
      remembered,
      setName(next) {
        setName(next)
        store(next, remembered)
      },
      setRemembered(next) {
        setRemembered(next)
        store(name, next)
      },
    }
  }, [name, remembered])
  return <ReviewerContext value={value}>{children}</ReviewerContext>
}

export function useReviewer(): Reviewer {
  const value = useContext(ReviewerContext)
  if (!value) {
    throw new Error('useReviewer fuera de ReviewerProvider')
  }
  return value
}
