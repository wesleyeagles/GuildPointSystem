import { useState, type FormEvent } from 'react'
import { dllDownloadUrl, useDllReleases, usePublishDll } from '@/Domain/Dll/hooks/useDll'
import { dllVersionFromFile } from '@/Domain/Dll/dllFileVersion'
import { Button } from '@/Shared/ui/components/Button/Button'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'
import { MarketWatchSettings } from './MarketWatchSettings'
import { AllyGuildSettings } from './AllyGuildSettings'
import { EnemyRadarSettings } from './EnemyRadarSettings'
import { AllyInfoRelease, MapOverviewViewers } from './AllyInfoSettings'
import { MemberVersions } from './MemberVersions'
import { DllConnections } from './DllConnections'
import { MemeVideoSettings } from './MemeVideoSettings'
import { GameAdSettings } from './GameAdSettings'
import './DllAdmin.styles.scss'

const VERSION_FORMAT = /^\d{1,5}(\.\d{1,5}){0,3}$/

function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' }) : '—'
}

function formatSize(bytes: number) {
  return bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)} MB` : `${Math.ceil(bytes / 1024)} KB`
}

/** Publica versões da DLL: todo mundo online recebe o aviso e o download passa a entregar a nova. */
export function DllAdminPage() {
  const { data: releases = [] } = useDllReleases()
  const publish = usePublishDll()
  const { showToast } = useAppToast()
  const [version, setVersion] = useState('')
  const [notes, setNotes] = useState('')
  const [dll, setDll] = useState<File | null>(null)
  /** Versão gravada dentro da DLL escolhida (null = não achou). */
  const [dllVersion, setDllVersion] = useState<string | null>(null)
  const [signature, setSignature] = useState<File | null>(null)
  const [file, setFile] = useState<File | null>(null)
  const [fileKey, setFileKey] = useState(0)

  const latest = releases[0] ?? null
  const validVersion = VERSION_FORMAT.test(version.trim())
  // A assinatura vale para a versão de dentro da DLL: número diferente seria recusado (ou publicaria a versão errada).
  const versionMismatch = !!dll && !!dllVersion && validVersion && version.trim() !== dllVersion
  // Com a DLL assinada o pacote é opcional; sem ela, vale o .rar/.zip como antes (sem atualização automática).
  const canPublish = validVersion && !versionMismatch && (dll ? !!signature : !!file)

  const chooseDll = async (chosen: File | null) => {
    setDll(chosen)
    setDllVersion(null)
    if (!chosen) return
    const found = await dllVersionFromFile(chosen)
    setDllVersion(found)
    if (found) setVersion(found)
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!canPublish) return
    try {
      const release = await publish.mutateAsync({ version: version.trim(), notes, dll, signature, file })
      showToast(
        release.autoUpdate
          ? `Versão ${release.version} publicada: as DLLs instaladas se atualizam ao abrir o jogo.`
          : `Versão ${release.version} publicada: todos foram avisados.`,
        'success',
      )
      setVersion('')
      setNotes('')
      setDll(null)
      setDllVersion(null)
      setSignature(null)
      setFile(null)
      setFileKey((k) => k + 1)
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível publicar.', 'error')
    }
  }

  return (
    <div className="dll-admin">
      <Panel title="Versão atual" code={latest ? `v${latest.version}` : 'NENHUMA'}>
        {latest ? (
          <div className="dll-admin__current">
            <p>
              <strong>v{latest.version}</strong> · {latest.fileName} · {formatSize(latest.fileSize)} · publicada em{' '}
              {formatDate(latest.publishedAt)}
              {latest.publishedBy ? ` por ${latest.publishedBy}` : ''}
              {latest.autoUpdate && <span className="dll-admin__state dll-admin__state--ok">Atualização automática</span>}
            </p>
            {latest.notes && <p className="dll-admin__notes">{latest.notes}</p>}
            <a className="btn btn--secondary btn--sm dll-admin__download" href={dllDownloadUrl(latest)} download>
              Baixar esta versão
            </a>
          </div>
        ) : (
          <p className="dll-admin__muted">
            Nenhuma versão publicada pelo site ainda: o botão de download usa o arquivo fixo do site e ninguém aparece
            como desatualizado.
          </p>
        )}
      </Panel>

      <Panel title="Publicar nova versão" code="ADM">
        <form className="dll-admin__form" onSubmit={submit}>
          <label>
            Versão
            <input
              value={version}
              onChange={(e) => setVersion(e.target.value)}
              placeholder={latest ? `maior que ${latest.version}` : 'ex.: 1.1.0'}
              aria-invalid={version !== '' && !validVersion}
              required
            />
            {versionMismatch ? (
              <small className="dll-admin__error">A DLL escolhida é a v{dllVersion}: use esse número.</small>
            ) : (
              <small>Preenchida sozinha ao escolher o version.dll (a versão gravada dentro dela).</small>
            )}
          </label>
          <label>
            version.dll
            <input
              key={`dll-${fileKey}`}
              type="file"
              accept=".dll"
              onChange={(e) => void chooseDll(e.target.files?.[0] ?? null)}
            />
            <small>Com a assinatura, as DLLs instaladas se atualizam sozinhas.</small>
          </label>
          <label>
            Assinatura (version.dll.sig)
            <input
              key={`sig-${fileKey}`}
              type="file"
              accept=".sig"
              onChange={(e) => setSignature(e.target.files?.[0] ?? null)}
              required={!!dll}
            />
            <small>Gerada por dll-signing.ps1 -Sign -Version {version.trim() || 'x.y.z'}.</small>
          </label>
          <label>
            Pacote .rar/.zip (opcional)
            <input
              key={`pkg-${fileKey}`}
              type="file"
              accept=".rar,.zip"
              onChange={(e) => setFile(e.target.files?.[0] ?? null)}
              required={!dll}
            />
            <small>Sem pacote, o site gera um .zip com o version.dll para o download manual.</small>
          </label>
          <label className="dll-admin__form-notes">
            O que mudou (aparece no aviso para os membros)
            <textarea value={notes} onChange={(e) => setNotes(e.target.value)} rows={3} maxLength={2000} />
          </label>
          <div className="dll-admin__actions">
            <Button type="submit" loading={publish.isPending} disabled={!canPublish}>
              Publicar e avisar todos
            </Button>
          </div>
        </form>
      </Panel>

      <AllyInfoRelease />
      <MemberVersions />
      <DllConnections />

      <MapOverviewViewers />
      <AllyGuildSettings />
      <EnemyRadarSettings />

      <GameAdSettings />
      <MemeVideoSettings />
      <MarketWatchSettings />
    </div>
  )
}
