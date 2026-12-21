import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import {
  useAdjustPoints,
  useChangeOwnPassword,
  useCurrentMember,
  useDeleteMember,
  useGrantManualEvent,
  useMember,
  useMemberAuctionCharges,
  useMemberClaims,
  useResetPassword,
  useSuspendMember,
  useUnsuspendMember,
  useRestoreMember,
  useUpdateMemberRole,
  useUpdateProfile,
} from '@/Domain/Member/hooks/useMembers'
import { useDenyEventClaim } from '@/Domain/Event/hooks/useEvents'
import { useObjectives } from '@/Domain/Objective/hooks/useObjectives'
import { findCoraRaceId } from '@/Domain/Seed/constants/guildRace'
import { useRaces, useClasses } from '@/Domain/Seed/hooks/useSeeds'
import { useAuthContext } from '@/Features/Auth/contexts/AuthContext'
import type { PointsModality, Role } from '@/Domain/types/models'
import { Button } from '@/Shared/ui/components/Button/Button'
import { ConfirmDialog } from '@/Shared/ui/components/ConfirmDialog/ConfirmDialog'
import { useAppToast } from '@/Shared/ui/components/AppToast/AppToast'
import { SeedOptionPicker } from '@/Shared/ui/components/SeedOptionPicker/SeedOptionPicker'
import { Panel } from '@/Shared/ui/components/Panel/Panel'
import { formatLastLogin } from '@/Shared/utils/memberLastLogin'
import { publicAssetUrl } from '@/Shared/utils/publicAssetUrl'
import { SCHEDULE_TIME_ZONE } from '@/Shared/utils/scheduleTimeZone'
import { MemberInventory } from './MemberInventory'
import { MemeVideoOptOut } from './MemeVideoOptOut'
import './Profile.styles.scss'

const ROLE_OPTIONS: { value: Role; label: string }[] = [
  { value: 'MEMBRO', label: 'Membro' },
  { value: 'MODERADOR', label: 'Moderador' },
  { value: 'ADMINISTRADOR', label: 'Administrador' },
  { value: 'LIDER', label: 'Líder' },
]

/** Minimum role needed to delete or suspend a member of the given role (strictly above it). */
const ROLE_REQUIRED_TO_DELETE: Partial<Record<Role, Role>> = {
  MEMBRO: 'ADMINISTRADOR',
  MODERADOR: 'ADMINISTRADOR',
  ADMINISTRADOR: 'LIDER',
}

export function ProfilePage() {
  const { id } = useParams<{ id: string }>()
  const { user, hasRole } = useAuthContext()
  const memberId = id ? Number(id) : user?.memberId
  const { data: ownProfile } = useCurrentMember()
  const { data: otherProfile } = useMember(memberId ?? 0)
  const profile = id ? otherProfile : ownProfile
  const { data: claims = [] } = useMemberClaims(id ? Number(id) : 0)
  const isStaffViewer = hasRole('ADMINISTRADOR')
  const isOwnProfile = !id || Number(id) === user?.memberId
  const { data: auctionCharges = [] } = useMemberAuctionCharges(
    memberId ?? 0,
    isOwnProfile || isStaffViewer,
  )
  const { data: objectives = [] } = useObjectives()
  const [nickname, setNickname] = useState('')
  const [classId, setClassId] = useState(0)
  const [level, setLevel] = useState(1)
  const [pointsAmount, setPointsAmount] = useState(0)
  const [pointsReason, setPointsReason] = useState('')
  const [modality, setModality] = useState<PointsModality>('AJUSTE')
  const [manualObjectiveId, setManualObjectiveId] = useState(0)
  const [denyingClaimId, setDenyingClaimId] = useState<number | null>(null)
  const [denyReason, setDenyReason] = useState('')
  const [memberRole, setMemberRole] = useState<Role>('MEMBRO')

  const { data: races = [] } = useRaces()
  const coraRaceId = findCoraRaceId(races)
  const { data: classes = [] } = useClasses(coraRaceId)
  const updateProfile = useUpdateProfile()
  const adjustPoints = useAdjustPoints()
  const updateMemberRole = useUpdateMemberRole()
  const grantManualEvent = useGrantManualEvent()
  const denyClaim = useDenyEventClaim()
  const deleteMember = useDeleteMember()
  const navigate = useNavigate()
  const { showToast } = useAppToast()
  const [confirmDelete, setConfirmDelete] = useState(false)
  const closeDelete = useCallback(() => setConfirmDelete(false), [])
  const suspendMember = useSuspendMember()
  const unsuspendMember = useUnsuspendMember()
  const restoreMember = useRestoreMember()
  const [confirmSuspend, setConfirmSuspend] = useState(false)
  const [suspendReason, setSuspendReason] = useState('')
  const closeSuspend = useCallback(() => setConfirmSuspend(false), [])
  const resetPassword = useResetPassword()
  const [confirmReset, setConfirmReset] = useState(false)
  const [tempPassword, setTempPassword] = useState<string | null>(null)
  const closeReset = useCallback(() => setConfirmReset(false), [])
  const closeTempPassword = useCallback(() => setTempPassword(null), [])
  const changeOwnPassword = useChangeOwnPassword()
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [repeatPassword, setRepeatPassword] = useState('')
  const isStaff = isStaffViewer
  const isLeader = hasRole('LIDER')
  const isOwn = isOwnProfile

  useEffect(() => {
    if (!profile) return
    setNickname(profile.nickname)
    setClassId(profile.classId)
    setLevel(profile.level)
    setPointsAmount(0)
    setPointsReason('')
    setManualObjectiveId(0)
    setDenyingClaimId(null)
    setDenyReason('')
    setMemberRole(profile.role)
  }, [profile?.id, profile?.nickname, profile?.raceId, profile?.classId, profile?.level, profile?.role])

  if (!profile) return <p>Carregando perfil...</p>

  const isDeleted = profile.status === 'EXCLUIDO'
  const requiredToDelete = ROLE_REQUIRED_TO_DELETE[profile.role]
  const canDelete = isStaff && !isOwn && !isDeleted && !!requiredToDelete && hasRole(requiredToDelete)
  const isSuspended = profile.status === 'SUSPENSO'
  const canRestore = isStaff && isDeleted && hasRole('ADMINISTRADOR')
  const canSuspend = canDelete && profile.status === 'APROVADO'
  // Login is by email: Discord-only accounts (no email) have nothing to reset.
  const canResetPassword = canDelete && !!profile.email
  const canChangeOwnPassword = isOwn && !!profile.email

  const handleResetPassword = async () => {
    try {
      const { password } = await resetPassword.mutateAsync(profile.id)
      setTempPassword(password)
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível redefinir a senha.', 'error')
    }
    setConfirmReset(false)
  }

  const copyTempPassword = async () => {
    if (!tempPassword) return
    try {
      await navigator.clipboard.writeText(tempPassword)
      showToast('Senha copiada.', 'success')
    } catch {
      showToast('Não foi possível copiar.', 'error')
    }
  }

  const handleChangeOwnPassword = async (e: React.FormEvent) => {
    e.preventDefault()
    if (newPassword !== repeatPassword) {
      showToast('As senhas novas não são iguais.', 'error')
      return
    }
    try {
      await changeOwnPassword.mutateAsync({ currentPassword, newPassword })
      showToast('Senha alterada.', 'success')
      setCurrentPassword('')
      setNewPassword('')
      setRepeatPassword('')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível alterar a senha.', 'error')
    }
  }

  const handleSuspend = async () => {
    try {
      await suspendMember.mutateAsync({ id: profile.id, reason: suspendReason.trim() || undefined })
      showToast(`Conta de ${profile.nickname} suspensa.`, 'success')
      setSuspendReason('')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível suspender a conta.', 'error')
    }
    setConfirmSuspend(false)
  }

  const handleUnsuspend = async () => {
    try {
      await unsuspendMember.mutateAsync(profile.id)
      showToast(`Suspensão de ${profile.nickname} retirada.`, 'success')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível retirar a suspensão.', 'error')
    }
  }

  const handleRestore = async () => {
    try {
      const restored = await restoreMember.mutateAsync(profile.id)
      const login = restored.email
        ? ' Use "Redefinir senha" para ele entrar com o e-mail.'
        : ' Ele entra de novo pelo Discord.'
      showToast(`Conta de ${profile.nickname} restaurada.${login}`, 'success', { durationMs: 10_000 })
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível restaurar a conta.', 'error')
    }
  }

  const handleDelete = async () => {
    try {
      await deleteMember.mutateAsync(profile.id)
      showToast(`Conta de ${profile.nickname} excluída.`, 'success')
      navigate('/dashboard')
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Não foi possível excluir a conta.', 'error')
      setConfirmDelete(false)
    }
  }

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault()
    await updateProfile.mutateAsync({
      id: profile.id,
      nickname,
      raceId: profile.raceId,
      classId,
      level,
    })
  }

  const handleAdjustPoints = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!isStaff) return
    await adjustPoints.mutateAsync({
      id: profile.id,
      amount: pointsAmount,
      modality,
      reason: pointsReason,
    })
    setPointsAmount(0)
    setPointsReason('')
  }

  const handleGrantManualEvent = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!isStaff || manualObjectiveId <= 0) return
    await grantManualEvent.mutateAsync({
      memberId: profile.id,
      objectiveId: manualObjectiveId,
    })
    setManualObjectiveId(0)
  }

  const auctionChargesSection = (
    <section className="profile-claims">
      <h3>Pontos de Leilão</h3>
      {auctionCharges.length === 0 ? (
        <p className="profile-claims__empty">Nenhum desconto de leilão.</p>
      ) : (
        <ul className="profile-claims__list">
          {auctionCharges.map((charge) => {
            const title = charge.auctionId
              ? `Leilão #${String(charge.auctionId).padStart(3, '0')}`
              : charge.modality === 'REVERSAO'
                ? 'Estorno de leilão'
                : 'Ajuste de leilão'
            const automatic = charge.auctionId !== null
            return (
              <li key={charge.id}>
                <div>
                  <strong>{title}</strong>
                  <span className={charge.amount < 0 ? 'profile-claims__points--debit' : undefined}>
                    {charge.amount > 0 ? '+' : ''}
                    {charge.amount} pts
                  </span>
                  {charge.items && <em className="profile-claims__items">{charge.items}</em>}
                  <small>
                    {new Date(charge.createdAt).toLocaleString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })}
                    {automatic ? ' · vencedor' : ` · por ${charge.actorNickname} · ${charge.reason}`}
                  </small>
                </div>
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )

  const handleUpdateRole = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!isLeader || isOwn) return
    await updateMemberRole.mutateAsync({
      id: profile.id,
      role: memberRole,
    })
  }

  return (
    <div className="profile-page">
      {!isOwn && (
        <Link to="/dashboard" className="profile-page__back">
          ← Voltar ao ranking
        </Link>
      )}

      <Panel
        title={isOwn ? 'Ficha do personagem' : `Ficha: ${profile.nickname}`}
        code={`ID ${String(profile.id).padStart(4, '0')}`}
        className="profile-sheet"
      >
        <div className="profile-sheet__body">
          <div className="profile-sheet__portrait">
            {profile.classImageUrl ? (
              <img src={publicAssetUrl(profile.classImageUrl)} alt={profile.className} />
            ) : (
              <span>{profile.nickname.slice(0, 1).toUpperCase()}</span>
            )}
          </div>
          <div className="profile-sheet__identity">
            <span className="profile-sheet__name">{profile.nickname}</span>
            <dl className="profile-sheet__attrs">
              <div>
                <dt>Raça</dt>
                <dd>{profile.raceName}</dd>
              </div>
              <div>
                <dt>Classe</dt>
                <dd>{profile.className}</dd>
              </div>
              <div>
                <dt>Level</dt>
                <dd>{profile.level}</dd>
              </div>
              <div>
                <dt>Papel</dt>
                <dd>{profile.role}</dd>
              </div>
              <div>
                <dt>Último login</dt>
                <dd>{formatLastLogin(profile.lastLoginAt)}</dd>
              </div>
            </dl>
          </div>
          <div className="profile-sheet__stats">
            <div className="profile-sheet__stat">
              <span>Pontos</span>
              <strong>{profile.points}</strong>
            </div>
            <div className="profile-sheet__stat profile-sheet__stat--cyan">
              <span>Disponível</span>
              <strong>{profile.availablePoints}</strong>
            </div>
          </div>
        </div>
        {isDeleted && (
          <p className="profile-sheet__deleted" role="status">
            Conta excluída — sem acesso ao sistema. O histórico de pontos, lances e eventos foi mantido.
            {canRestore && (
              <>
                {' '}
                <Button variant="secondary" loading={restoreMember.isPending} onClick={handleRestore}>
                  Restaurar conta
                </Button>
              </>
            )}
          </p>
        )}
        {isSuspended && (
          <p className="profile-sheet__deleted profile-sheet__deleted--suspended" role="status">
            Conta suspensa
            {profile.suspendedAt ? ` desde ${formatLastLogin(profile.suspendedAt)}` : ''} — sem acesso
            ao sistema até a suspensão ser retirada.
            {isStaff && profile.suspensionReason && (
              <>
                <br />
                Motivo: {profile.suspensionReason}
              </>
            )}
          </p>
        )}
      </Panel>

      {(isOwn || isStaff) && !isDeleted && (
        <div className={`profile-page__grid${isStaff && !isOwn ? ' profile-page__grid--staff' : ''}`}>
          <form className="profile-form" onSubmit={handleSaveProfile}>
            <h3>Editar Perfil</h3>
            <label>
              Nickname
              <input value={nickname} onChange={(e) => setNickname(e.target.value)} required />
            </label>
            <label>
              Level
              <input
                type="number"
                min={1}
                max={99}
                value={level}
                onChange={(e) => setLevel(Number(e.target.value))}
                required
              />
            </label>
            {coraRaceId > 0 && (
              <SeedOptionPicker
                label="Classe"
                options={classes}
                value={classId}
                onChange={setClassId}
                showImages
              />
            )}
            <Button type="submit" loading={updateProfile.isPending}>
              Salvar
            </Button>
          </form>

          {canChangeOwnPassword && (
            <form className="profile-form" onSubmit={handleChangeOwnPassword}>
              <h3>Trocar senha</h3>
              {profile.hasPassword && (
                <label>
                  Senha atual
                  <input
                    type="password"
                    autoComplete="current-password"
                    value={currentPassword}
                    onChange={(e) => setCurrentPassword(e.target.value)}
                    required
                  />
                </label>
              )}
              <label>
                Nova senha
                <input
                  type="password"
                  autoComplete="new-password"
                  minLength={6}
                  maxLength={100}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  required
                />
              </label>
              <label>
                Repita a nova senha
                <input
                  type="password"
                  autoComplete="new-password"
                  minLength={6}
                  maxLength={100}
                  value={repeatPassword}
                  onChange={(e) => setRepeatPassword(e.target.value)}
                  required
                />
              </label>
              <Button type="submit" loading={changeOwnPassword.isPending}>
                Salvar senha
              </Button>
            </form>
          )}

          {isOwn && <MemeVideoOptOut />}

          {isOwn && auctionChargesSection}

          {/* Staff layout (2 columns): Editar Perfil | Ajustar Pontos, Resgates | Conceder Evento,
              then Papel do Membro alone. */}
          {isStaff && !isOwn && (
            <>
              <form className="profile-form" onSubmit={handleAdjustPoints}>
                <h3>Ajustar Pontos</h3>
                <label>
                  Quantidade (+/-)
                  <input
                    type="number"
                    value={pointsAmount}
                    onChange={(e) => setPointsAmount(Number(e.target.value))}
                    required
                  />
                </label>
                <label>
                  Modalidade
                  <select value={modality} onChange={(e) => setModality(e.target.value as PointsModality)}>
                    <option value="AJUSTE">Ajuste</option>
                    <option value="LEILAO">Leilão</option>
                  </select>
                </label>
                <label>
                  Motivo
                  <textarea
                    value={pointsReason}
                    onChange={(e) => setPointsReason(e.target.value)}
                    required
                  />
                </label>
                <Button type="submit" loading={adjustPoints.isPending}>
                  Aplicar
                </Button>
              </form>

              <section className="profile-claims">
                <h3>Resgates de Eventos</h3>
                {claims.length === 0 ? (
                  <p className="profile-claims__empty">Nenhum resgate registrado.</p>
                ) : (
                  <ul className="profile-claims__list">
                    {claims.map((claim) => (
                      <li key={claim.id} className={claim.denied ? 'profile-claims__item--denied' : ''}>
                        <div>
                          <strong>{claim.objectiveName}</strong>
                          <span>+{claim.points} pts</span>
                          <small>
                            {new Date(claim.claimedAt).toLocaleString('pt-BR', { timeZone: SCHEDULE_TIME_ZONE })}
                            {claim.manual ? ' · manual' : ''}
                            {claim.denied ? ' · negado' : ''}
                          </small>
                        </div>
                        {!claim.denied && denyingClaimId !== claim.id && (
                          <Button
                            variant="danger"
                            size="sm"
                            onClick={() => {
                              setDenyingClaimId(claim.id)
                              setDenyReason('')
                            }}
                          >
                            Remover resgate
                          </Button>
                        )}
                        {!claim.denied && denyingClaimId === claim.id && (
                          <div className="profile-claims__deny">
                            <textarea
                              value={denyReason}
                              onChange={(e) => setDenyReason(e.target.value)}
                              placeholder="Motivo da remoção..."
                              rows={2}
                            />
                            <div className="profile-claims__deny-actions">
                              <Button
                                variant="danger"
                                size="sm"
                                onClick={() => {
                                  setDenyingClaimId(null)
                                  setDenyReason('')
                                }}
                              >
                                Cancelar
                              </Button>
                              <Button
                                variant="danger"
                                size="sm"
                                loading={denyClaim.isPending}
                                disabled={!denyReason.trim()}
                                onClick={async () => {
                                  const reason = denyReason.trim()
                                  if (!reason) return
                                  await denyClaim.mutateAsync({ claimId: claim.id, reason })
                                  setDenyingClaimId(null)
                                  setDenyReason('')
                                }}
                              >
                                Confirmar
                              </Button>
                            </div>
                          </div>
                        )}
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              <form className="profile-form" onSubmit={handleGrantManualEvent}>
                <h3>Conceder Evento Manualmente</h3>
                <label>
                  Objetivo
                  <select
                    value={manualObjectiveId}
                    onChange={(e) => setManualObjectiveId(Number(e.target.value))}
                    required
                  >
                    <option value={0}>Selecione...</option>
                    {objectives.map((obj) => (
                      <option key={obj.id} value={obj.id}>
                        {obj.name} ({obj.points} pts)
                      </option>
                    ))}
                  </select>
                </label>
                <Button type="submit" loading={grantManualEvent.isPending} disabled={manualObjectiveId <= 0}>
                  Conceder
                </Button>
              </form>

              {auctionChargesSection}

              {isLeader && (
                <form className="profile-form" onSubmit={handleUpdateRole}>
                  <h3>Papel do Membro</h3>
                  <label>
                    Papel
                    <select
                      value={memberRole}
                      onChange={(e) => setMemberRole(e.target.value as Role)}
                    >
                      {ROLE_OPTIONS.map((option) => (
                        <option key={option.value} value={option.value}>
                          {option.label}
                        </option>
                      ))}
                    </select>
                  </label>
                  {memberRole === 'LIDER' && profile.role !== 'LIDER' && (
                    <p className="profile-form__hint">
                      Ao promover a Líder, você passará a ser Administrador.
                    </p>
                  )}
                  <Button type="submit" loading={updateMemberRole.isPending}>
                    Salvar papel
                  </Button>
                </form>
              )}
            </>
          )}
        </div>
      )}

      {isStaff && !isDeleted && <MemberInventory memberId={profile.id} />}

      {canDelete && (
        <Panel title="Zona de perigo" variant="danger" code="ADM" className="profile-danger">
          <p className="profile-danger__hint">
            Suspender bloqueia o acesso de {profile.nickname} até a suspensão ser retirada, sem apagar
            nada. Excluir remove o acesso de vez; o histórico é mantido. Redefinir senha gera uma senha
            temporária para quem esqueceu a dele.
          </p>
          <div className="profile-danger__actions">
            {canResetPassword && (
              <Button variant="secondary" onClick={() => setConfirmReset(true)}>
                Redefinir senha
              </Button>
            )}
            {canSuspend && (
              <Button variant="secondary" onClick={() => setConfirmSuspend(true)}>
                Suspender conta
              </Button>
            )}
            {isSuspended && (
              <Button loading={unsuspendMember.isPending} onClick={handleUnsuspend}>
                Retirar suspensão
              </Button>
            )}
            <Button variant="danger" onClick={() => setConfirmDelete(true)}>
              Excluir conta
            </Button>
          </div>
        </Panel>
      )}

      <ConfirmDialog
        open={confirmReset}
        title={`Redefinir senha de ${profile.nickname}`}
        code="ADM"
        confirmLabel="Gerar senha nova"
        variant="primary"
        loading={resetPassword.isPending}
        onConfirm={handleResetPassword}
        onCancel={closeReset}
      >
        <p>
          A senha atual de <strong>{profile.nickname}</strong> deixa de funcionar e o site gera uma senha
          temporária, que aparece só uma vez para você passar a ele.
        </p>
        <p className="confirm-dialog__note">Login: {profile.email}</p>
      </ConfirmDialog>

      <ConfirmDialog
        open={tempPassword !== null}
        title={`Senha nova de ${profile.nickname}`}
        code="ADM"
        confirmLabel="Copiar senha"
        cancelLabel="Fechar"
        variant="primary"
        onConfirm={copyTempPassword}
        onCancel={closeTempPassword}
      >
        <p>
          Login: <strong>{profile.email}</strong>
        </p>
        <p className="profile-temp-password">{tempPassword}</p>
        <p className="confirm-dialog__note">
          Ela não aparece de novo. Peça para {profile.nickname} trocar a senha no perfil depois de entrar.
        </p>
      </ConfirmDialog>

      <ConfirmDialog
        open={confirmSuspend}
        title={`Suspender conta de ${profile.nickname}`}
        code="ADM"
        confirmLabel="Suspender conta"
        loading={suspendMember.isPending}
        onConfirm={handleSuspend}
        onCancel={closeSuspend}
      >
        <p>
          <strong>{profile.nickname}</strong> é desconectado na hora, sai da PT e da lista de espera e
          não consegue entrar até a suspensão ser retirada.
        </p>
        <div className="profile-form">
          <label>
            Motivo (opcional)
            <textarea
              value={suspendReason}
              maxLength={500}
              onChange={(e) => setSuspendReason(e.target.value)}
            />
          </label>
        </div>
        <p className="confirm-dialog__note">
          Pontos ({profile.points}), e-mail, Discord e histórico são mantidos.
        </p>
      </ConfirmDialog>

      <ConfirmDialog
        open={confirmDelete}
        title={`Excluir conta de ${profile.nickname}`}
        code="ADM"
        confirmLabel="Excluir conta"
        loading={deleteMember.isPending}
        onConfirm={handleDelete}
        onCancel={closeDelete}
      >
        <p>
          <strong>{profile.nickname}</strong> perde o acesso na hora: é desconectado, sai da PT e da
          lista de espera, e o e-mail/Discord ficam livres para um novo cadastro.
        </p>
        <p className="confirm-dialog__note">
          Pontos ({profile.points}), lances, resgates e logs ficam no histórico. Essa ação não pode ser
          desfeita.
        </p>
      </ConfirmDialog>
    </div>
  )
}
