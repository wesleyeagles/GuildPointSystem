import { useState } from 'react'
import { useDllConnections } from '@/Domain/Dll/hooks/useDllConnections'
import { useAuthContext } from '@/Features/Auth/contexts/AuthContext'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'

const date = (value: string) => new Date(value).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' })

export function DllConnections() {
  const { user, hasRole } = useAuthContext()
  return user && hasRole('ADMINISTRADOR') ? <ConnectionsSnapshot memberId={user.memberId} /> : null
}

function ConnectionsSnapshot({ memberId }: { memberId: number }) {
  const [sharedOnly, setSharedOnly] = useState(true)
  const { data, isPending, isFetching, isError, refetch } = useDllConnections(memberId)
  const groups = (data?.groups ?? []).filter(group => !sharedOnly || group.characterCount > 1)
  return <Panel title="Conexões recentes da DLL" code="ADM">
    <div className="dll-admin__toolbar">
      <label className="dll-admin__filter"><input type="checkbox" checked={sharedOnly} onChange={e => setSharedOnly(e.target.checked)} />Somente IPs compartilhados</label>
      <Button size="sm" loading={isFetching} onClick={() => void refetch()}>Atualizar conexões</Button>
    </div>
    <p>Uploads nos 3 minutos anteriores à consulta. IP compartilhado não comprova que seja a mesma pessoa.</p>
    {isPending ? <p role="status">Carregando conexões...</p> : isError ? <p role="alert">Não foi possível consultar os IPs. Tente atualizar a consulta.</p> : data && <>
      <p className="dll-admin__muted">Consulta: {date(data.queriedAt)} (Brasília) · {data.characterCount} personagens</p>
      {!groups.length ? <p>{data.characterCount === 0 ? 'Nenhum upload recente com IP identificado. Aguarde novos envios e confira a configuração do proxy no backend.' : 'Nenhum IP compartilhado nesta consulta.'}</p> : <div className="dll-admin__table-scroll">
        <table className="dll-admin__table">
          <thead><tr><th>IP do upload</th><th>Personagens neste IP</th><th>Personagem</th><th>Versão da DLL</th><th>Último envio (Brasília)</th></tr></thead>
          <tbody>{groups.flatMap(group => group.characters.map((character, index) => <tr key={`${group.ip}:${character.characterName}`}>
            {index === 0 && <><td rowSpan={group.characters.length}><code>{group.ip}</code></td><td rowSpan={group.characters.length}>{group.characterCount}</td></>}
            <td>{character.characterName}</td><td>{character.dllVersion ? `v${character.dllVersion}` : '—'}</td><td>{date(character.lastUploadAt)}</td>
          </tr>))}</tbody>
        </table>
      </div>}
    </>}
  </Panel>
}
