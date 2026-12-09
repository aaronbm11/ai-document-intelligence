/** `id` del elemento de un campo, una entrada o un grupo, por su ruta en la API. */
export function targetId(path: string): string {
  return `campo-${path}`
}
