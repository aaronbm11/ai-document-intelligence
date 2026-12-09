import { MutationObserver, onlineManager } from '@tanstack/react-query'
import { afterEach, expect, test, vi } from 'vitest'
import { createQueryClient } from './queryClient'

afterEach(() => onlineManager.setOnline(true))

// Spec: web-review / Requirement: Peticiones sin Internet y sin repeticiones / Scenario: Navegador sin conexión
test('sin Internet, las consultas y las acciones salen igual', async () => {
  onlineManager.setOnline(false)
  const client = createQueryClient()
  const query = vi.fn(async () => 'consulta')
  const action = vi.fn(async () => 'acción')

  // Sin esperarlas: en pausa no terminarían nunca.
  void client.fetchQuery({ queryKey: ['prueba'], queryFn: query })
  void new MutationObserver(client, { mutationFn: action }).mutate()

  await vi.waitFor(() => {
    expect(query).toHaveBeenCalledOnce()
    expect(action).toHaveBeenCalledOnce()
  })
})
