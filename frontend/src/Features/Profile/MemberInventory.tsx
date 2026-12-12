import { useState } from 'react'
import { useMemberInventory, type InventorySlot } from '@/Domain/Inventory/hooks/useMemberInventory'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { SpriteIcon } from '@/Shared/ui/components/SpriteIcon/SpriteIcon'
import { formatLastLogin } from '@/Shared/utils/memberLastLogin'
import './MemberInventory.styles.scss'

const BAGS = 5
const SLOTS = 20

function Cell({ stack, dim }: { stack: InventorySlot | undefined; dim: boolean }) {
  if (!stack) return <span className="member-inventory__cell member-inventory__cell--empty" />
  const title = stack.quantity > 1 ? `${stack.item} × ${stack.quantity}` : stack.item
  return (
    <span className={`member-inventory__cell${dim ? ' member-inventory__cell--dim' : ''}`} title={title}>
      {stack.gameIcon ? (
        <SpriteIcon
          iconId={stack.gameIcon.iconId}
          spriteSheet={stack.gameIcon.spriteSheet}
          spriteCols={stack.gameIcon.spriteCols}
          size={36}
        />
      ) : (
        <span className="member-inventory__letter">{stack.item[0]}</span>
      )}
      {stack.quantity > 1 && <span className="member-inventory__qty">{stack.quantity}</span>}
    </span>
  )
}

/** As 5 bolsas do membro, lidas pela DLL (1.69.0+). Só Administrador+ (Admin e Líder). */
export function MemberInventory({ memberId }: { memberId: number }) {
  const { data, isLoading, error } = useMemberInventory(memberId, true)
  const [search, setSearch] = useState('')
  const term = search.trim().toLowerCase()

  const bySlot = new Map((data?.items ?? []).map((s) => [s.bag * SLOTS + s.slot, s]))
  const totals = new Map<string, number>()
  for (const s of data?.items ?? []) totals.set(s.item, (totals.get(s.item) ?? 0) + s.quantity)
  const matching = term ? [...totals].filter(([name]) => name.toLowerCase().includes(term)) : []

  return (
    <Panel title="Inventário" code="ADM" className="member-inventory">
      {error ? <p className="member-inventory__muted">{(error as Error).message}</p>
        : isLoading ? <p className="member-inventory__muted">Carregando…</p>
        : !data?.updatedAt ? (
          <p className="member-inventory__muted">
            A DLL deste membro ainda não mandou as bolsas. Aparece quando o membro entrar no jogo com a DLL 1.69.0 ou mais nova.
          </p>
        ) : (
          <>
            <div className="member-inventory__head">
              <span className="member-inventory__muted">
                {data.character} · atualizado em {formatLastLogin(data.updatedAt)} · {data.items.length}/{BAGS * SLOTS} espaços
              </span>
              <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Buscar item" />
            </div>
            {term && (
              <p className="member-inventory__muted">
                {matching.length === 0 ? 'Nenhum item com esse nome.'
                  : matching.map(([name, n]) => `${name} × ${n}`).join(' · ')}
              </p>
            )}
            <div className="member-inventory__bags">
              {Array.from({ length: BAGS }, (_, bag) => (
                <div key={bag} className="member-inventory__bag">
                  <span className="member-inventory__bag-name">Bolsa {bag + 1}</span>
                  <div className="member-inventory__grid">
                    {Array.from({ length: SLOTS }, (_, slot) => {
                      const stack = bySlot.get(bag * SLOTS + slot)
                      return (
                        <Cell
                          key={slot}
                          stack={stack}
                          dim={!!term && !!stack && !stack.item.toLowerCase().includes(term)}
                        />
                      )
                    })}
                  </div>
                </div>
              ))}
            </div>
          </>
        )}
    </Panel>
  )
}
