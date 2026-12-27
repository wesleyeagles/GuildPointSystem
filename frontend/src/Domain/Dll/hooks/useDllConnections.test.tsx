import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { expect, it, vi } from 'vitest'
import { apiClient } from '@/Shared/api/client'
import { useDllConnections } from './useDllConnections'

vi.mock('@/Shared/api/client', () => ({ apiClient: vi.fn() }))
it('uses a non-stored admin snapshot and removes addresses from cache on unmount', async () => {
  vi.mocked(apiClient).mockResolvedValue({ queriedAt: '2026-12-27T15:00:00Z', characterCount: 0, groups: [] })
  const client = new QueryClient()
  const hook = renderHook(() => useDllConnections(7), { wrapper: ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider> })
  await waitFor(() => expect(hook.result.current.isSuccess).toBe(true))
  expect(apiClient).toHaveBeenCalledWith('/dll/connections', { cache: 'no-store' })
  await act(async () => { await client.invalidateQueries({ queryKey: ['dll'] }) })
  expect(apiClient).toHaveBeenCalledTimes(1)
  await act(async () => { await hook.result.current.refetch() })
  expect(apiClient).toHaveBeenCalledTimes(2)
  hook.unmount()
  await waitFor(() => expect(client.getQueryData(['admin-dll-connections', 7])).toBeUndefined())
})
