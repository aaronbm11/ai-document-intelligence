// Copia a public/pdfjs/ los recursos que pdf.js pide al servidor mientras dibuja: las tablas de caracteres, las fuentes
// estándar y los decodificadores en JavaScript que usa con useWasm: false. Se ejecuta antes de dev y de build, así que
// siempre son los de la versión instalada.
import { cpSync, mkdirSync, readdirSync, rmSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const source = dirname(fileURLToPath(import.meta.resolve('pdfjs-dist/package.json')))
const target = fileURLToPath(new URL('../public/pdfjs/', import.meta.url))

rmSync(target, { recursive: true, force: true })
mkdirSync(join(target, 'decoders'), { recursive: true })
cpSync(join(source, 'cmaps'), join(target, 'cmaps'), { recursive: true })
cpSync(join(source, 'standard_fonts'), join(target, 'standard_fonts'), { recursive: true })
for (const file of readdirSync(join(source, 'wasm'))) {
  if (file.endsWith('_nowasm_fallback.js') || /^LICENSE_(PDFJS_)?(JBIG2|OPENJPEG)$/.test(file)) {
    cpSync(join(source, 'wasm', file), join(target, 'decoders', file))
  }
}
