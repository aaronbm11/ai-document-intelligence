import { createContext, type ReactNode, useCallback, useContext, useLayoutEffect, useMemo, useState } from 'react'
import { initialLanguage, rememberLanguage } from '@/app/preferences'
import { type Language, type MessageKey, type PluralKey, translate, translatePlural, type Values } from './translate'

interface I18n {
  language: Language
  setLanguage: (language: Language) => void
  t: <Key extends MessageKey>(key: Key, ...values: Values<Key>) => string
  /** Texto con una cantidad. */
  tn: (key: PluralKey, count: number) => string
}

const I18nContext = createContext<I18n | null>(null)

export function I18nProvider({ children }: { children: ReactNode }) {
  const [language, setLanguageState] = useState(initialLanguage)

  useLayoutEffect(() => {
    document.documentElement.lang = language
  }, [language])

  const setLanguage = useCallback((next: Language) => {
    rememberLanguage(next)
    setLanguageState(next)
  }, [])

  const value = useMemo<I18n>(
    () => ({
      language,
      setLanguage,
      t: (key, ...values) => translate(language, key, ...values),
      tn: (key, count) => translatePlural(language, key, count),
    }),
    [language, setLanguage],
  )
  return <I18nContext value={value}>{children}</I18nContext>
}

export function useI18n(): I18n {
  const value = useContext(I18nContext)
  if (!value) {
    throw new Error('useI18n fuera de I18nProvider')
  }
  return value
}
