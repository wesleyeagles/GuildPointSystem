import { useGrMapAccess, useGrMapDocument } from '@/Domain/GrMap/hooks/useGrMap'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import './GrMap.styles.scss'

function AuthorizedViewer() {
  const viewer = useGrMapDocument(true)
  return <>
    <button type="button" disabled={viewer.isFetching} onClick={() => void viewer.refetch()}>Atualizar snapshot</button>
    {viewer.isFetching && <p role="status">Carregando mapa privado…</p>}
    {viewer.isError && <p role="alert">Não foi possível carregar o mapa. {viewer.error.message}</p>}
    {viewer.data && !viewer.isError && <iframe className="gr-map-frame" title="Mapa 3D privado" sandbox="allow-scripts" srcDoc={viewer.data.html} />}
  </>
}
export function GrMapPage() {
  const access = useGrMapAccess()
  return <Panel title="Mapa 3D">
    {access.isPending ? <p>Verificando acesso…</p> : access.isError || !access.data?.canView
      ? <p role="alert">Acesso ao mapa não autorizado ou indisponível.</p> : <AuthorizedViewer />}
  </Panel>
}
