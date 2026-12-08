import { readdirSync, readFileSync } from 'node:fs'

const directory = `${import.meta.dirname}/../../contract/`

/** Nombres de «los ficheros del contrato», los que genera `ApiContractFilesTest` en el backend. */
export const contractFiles = readdirSync(directory)

export function contractText(name: string): string {
  return readFileSync(directory + name, 'utf8')
}

/** Un fichero JSON del contrato. Cada llamada da una copia nueva, que el test puede cambiar. */
export function contractJson<T = unknown>(name: string): T {
  return JSON.parse(contractText(name)) as T
}
