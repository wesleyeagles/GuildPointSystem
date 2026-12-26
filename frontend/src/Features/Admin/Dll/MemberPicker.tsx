import { useState } from 'react'
import { useMemberRanking } from '@/Domain/Member/hooks/useMembers'

export type Chosen = { id: number; nickname: string }

/** Lista de membros com busca: chips com ✕ e sugestões pelo nick (AD do jogo). */
export function MemberPicker({ label, placeholder, picked, onChange, max, disabled }: {
  label: string
  placeholder: string
  picked: Chosen[]
  onChange: (next: Chosen[]) => void
  max?: number
  disabled?: boolean
}) {
  const { data: members = [] } = useMemberRanking()
  const [search, setSearch] = useState('')
  const chosen = new Set(picked.map((m) => m.id))
  const full = max !== undefined && picked.length >= max
  const term = search.trim().toLocaleLowerCase('pt-BR')
  const suggestions = term && !full && !disabled
    ? members.filter((m) => !chosen.has(m.id) && m.nickname.toLocaleLowerCase('pt-BR').includes(term)).slice(0, 8)
    : []

  const add = (m: Chosen) => {
    if (full || chosen.has(m.id)) return
    onChange([...picked, { id: m.id, nickname: m.nickname }])
    setSearch('')
  }

  return (
    <>
      <div className="market-watch__field">
        <input
          className="chat-translator__search"
          type="search"
          placeholder={full ? `Máximo de ${max} membros` : placeholder}
          aria-label={label}
          value={search}
          disabled={full || disabled}
          onChange={(e) => setSearch(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && suggestions.length > 0) {
              e.preventDefault()
              add(suggestions[0])
            }
          }}
        />
        {suggestions.length > 0 && (
          <ul className="chat-translator__suggestions market-watch__suggestions">
            {suggestions.map((m) => (
              <li key={m.id}>
                <button type="button" onClick={() => add(m)}>{m.nickname}</button>
              </li>
            ))}
          </ul>
        )}
      </div>
      {picked.length > 0 && !disabled && (
        <ul className="chat-glossary__list member-picker__chips">
          {picked.map((m) => (
            <li key={m.id}>
              {m.nickname}
              <button
                type="button"
                className="chat-glossary__remove"
                title="Tirar"
                onClick={() => onChange(picked.filter((x) => x.id !== m.id))}
              >
                ✕
              </button>
            </li>
          ))}
        </ul>
      )}
    </>
  )
}
