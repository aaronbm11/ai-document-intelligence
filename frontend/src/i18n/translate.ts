import { en } from './en'
import { es } from './es'

export type Language = 'es' | 'en'
export type MessageKey = keyof typeof es

type ParameterNames<Text extends string> = Text extends `${string}{${infer Name}}${infer Rest}`
  ? Name | ParameterNames<Rest>
  : never
/** Parámetros obligatorios de una clave, sacados de su texto en castellano. */
export type Values<Key extends MessageKey> = [ParameterNames<(typeof es)[Key]>] extends [never]
  ? []
  : [values: Record<ParameterNames<(typeof es)[Key]>, string>]
/** Claves con singular y plural, sin su sufijo. */
export type PluralKey = MessageKey extends infer Key ? (Key extends `${infer Base}.one` ? Base : never) : never

export const tables: Record<Language, Record<MessageKey, string>> = { es, en }

function fill(text: string, values: Record<string, string> = {}): string {
  return text.replace(/\{(\w+)\}/g, (placeholder, name: string) => values[name] ?? placeholder)
}

/** Texto de una clave en un idioma. */
export function translate<Key extends MessageKey>(language: Language, key: Key, ...values: Values<Key>): string {
  return fill(tables[language][key], values[0])
}

/** Texto con una cantidad, en singular o en plural, con la cantidad en el formato del idioma. */
export function translatePlural(language: Language, key: PluralKey, count: number): string {
  // En castellano, `many` son los millones y lleva el mismo texto que `other`.
  const form = new Intl.PluralRules(language).select(count) === 'one' ? 'one' : 'other'
  const formatted = new Intl.NumberFormat(language, { useGrouping: 'always' }).format(count)
  return fill(tables[language][`${key}.${form}`], { count: formatted })
}
