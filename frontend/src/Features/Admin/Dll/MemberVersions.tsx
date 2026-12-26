import { useMemo, useState } from 'react'
import { useMemberDlls } from '@/Domain/Dll/hooks/useDll'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'

const PAGE_SIZE = 10

function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' }) : '—'
}

/** Versão da DLL de cada membro: busca por nick e 10 por página. */
export function MemberVersions() {
  const { data, isLoading } = useMemberDlls()
  const [search, setSearch] = useState('')
  const [onlyOutdated, setOnlyOutdated] = useState(false)
  const [page, setPage] = useState(0)

  const members = useMemo(() => data ?? [], [data])
  const counts = useMemo(() => {
    const synced = members.filter((m) => m.lastSyncAt)
    const outdated = synced.filter((m) => m.outdated).length
    return { upToDate: synced.length - outdated, outdated, never: members.length - synced.length }
  }, [members])
  const term = search.trim().toLocaleLowerCase('pt-BR')
  const found = members.filter((m) =>
    (!onlyOutdated || m.outdated) && m.nickname.toLocaleLowerCase('pt-BR').includes(term))
  const pages = Math.max(1, Math.ceil(found.length / PAGE_SIZE))
  // A lista pode encolher (busca, atualização): nunca fica numa página que não existe mais.
  const current = Math.min(page, pages - 1)
  const visible = found.slice(current * PAGE_SIZE, (current + 1) * PAGE_SIZE)

  return (
    <Panel
      title="Versão de cada membro"
      code={`${counts.upToDate} EM DIA · ${counts.outdated} DESATUALIZADOS · ${counts.never} SEM SYNC`}
    >
      <div className="dll-admin__toolbar">
        <input
          className="dll-admin__search"
          type="search"
          placeholder="Buscar membro"
          aria-label="Buscar membro"
          value={search}
          onChange={(e) => { setSearch(e.target.value); setPage(0) }}
        />
        <label className="dll-admin__filter">
          <input
            type="checkbox"
            checked={onlyOutdated}
            onChange={(e) => { setOnlyOutdated(e.target.checked); setPage(0) }}
          />
          Só desatualizados
        </label>
      </div>
      {isLoading ? (
        <p className="dll-admin__muted">Carregando...</p>
      ) : visible.length === 0 ? (
        <p className="dll-admin__muted">Nenhum membro encontrado.</p>
      ) : (
        <div className="dll-admin__table-scroll">
          <table className="dll-admin__table">
            <thead>
              <tr>
                <th>Membro</th>
                <th>Versão da DLL</th>
                <th>Último envio</th>
                <th>Situação</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((m) => (
                <tr key={m.memberId}>
                  <td>{m.nickname}</td>
                  <td>{m.dllVersion ? `v${m.dllVersion}` : m.lastSyncAt ? 'sem versão' : '—'}</td>
                  <td>{formatDate(m.lastSyncAt)}</td>
                  <td>
                    {!m.lastSyncAt ? (
                      <span className="dll-admin__state dll-admin__state--never">Nunca sincronizou</span>
                    ) : m.outdated ? (
                      <span className="dll-admin__state dll-admin__state--outdated">Desatualizada</span>
                    ) : (
                      <span className="dll-admin__state dll-admin__state--ok">Em dia</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {pages > 1 && (
        <nav className="dll-admin__pager" aria-label="Páginas dos membros">
          <Button size="sm" variant="ghost" aria-label="Página anterior" disabled={current === 0} onClick={() => setPage(current - 1)}>‹</Button>
          <span>{current + 1} / {pages}</span>
          <Button size="sm" variant="ghost" aria-label="Próxima página" disabled={current === pages - 1} onClick={() => setPage(current + 1)}>›</Button>
        </nav>
      )}
    </Panel>
  )
}
