import { useQuery } from '@tanstack/react-query'
import type { ItemGameIcon } from '@/Domain/types/models'
import { apiClient } from '@/Shared/api/client'

/** Uma pilha das bolsas: bag 0..4 e slot 0..19, como no jogo. */
export interface InventorySlot {
  bag: number
  slot: number
  item: string
  quantity: number
  /** Ícone do catálogo achado pelo nome (ou código); null se o item não está no catálogo. */
  gameIcon: ItemGameIcon | null
}

/** Última cópia das 5 bolsas mandada pela DLL (1.69.0+). character/updatedAt nulos = ainda não mandou. */
export interface MemberInventory {
  character: string | null
  updatedAt: string | null
  items: InventorySlot[]
}

/** Só Administrador+ (o site recusa os outros). */
export function useMemberInventory(memberId: number, enabled: boolean) {
  return useQuery({
    queryKey: ['inventory', memberId],
    queryFn: () => apiClient<MemberInventory>(`/inventory/${memberId}`),
    enabled: enabled && memberId > 0,
    refetchInterval: 60_000,
  })
}
