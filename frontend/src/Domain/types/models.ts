export type Role = 'MEMBRO' | 'MODERADOR' | 'ADMINISTRADOR' | 'LIDER'
export type MemberStatus = 'PENDENTE' | 'APROVADO' | 'REJEITADO' | 'EXCLUIDO' | 'SUSPENSO'
export type ObjectiveType = 'NORMAL' | 'LIMITADO'
/** SCHEDULED = created but not started (at `startsAt`, or by hand when null); PAUSED = clock frozen. */
export type AuctionStatus = 'SCHEDULED' | 'OPEN' | 'DOLE' | 'TIE_BREAK' | 'PAUSED' | 'CLOSED' | 'CANCELLED'

/** Finished auctions: no more bids; CANCELLED = force-closed by leadership, nobody charged. */
export const isAuctionFinished = (status: AuctionStatus) => status === 'CLOSED' || status === 'CANCELLED'
export type ItemType = 'WEAPON' | 'ARMOR' | 'ACCESSORY' | 'MISC'
export type PointsModality = 'AJUSTE' | 'LEILAO' | 'EVENTO' | 'REVERSAO' | 'DOACAO'
export type DonationStatus = 'PENDENTE' | 'ACEITA' | 'RECUSADA'

export type AuditLogType =
  | 'PARTY_DISCORD_CALLED'
  | 'PARTY_GAME_INVITE'
  | 'SHOUT'
  | 'RAID_CREATED'
  | 'RAID_DISBANDED'
  | 'RAID_GAME_INVITE'
  | 'RAID_ACCESS_UPDATED'
  | 'CHAT_TRANSLATE_ACCESS_UPDATED'
  | 'RESOURCE_ACCESS_UPDATED'
  | 'RESOURCE_MOB_UPDATED'
  | 'PB_BOSS_UPDATED'
  | 'MARKET_PRICE_ACCESS_UPDATED'
  | 'MARKET_WATCH_UPDATED'
  | 'ENEMY_GUILD_UPDATED'
  | 'MAP_OVERVIEW_VIEWER_UPDATED'
  | 'MEME_VIDEO_SENT'
  | 'ROULETTE_SPUN'
  | 'MARQUEE_UPDATED'
  | 'MARQUEE_REMOVED'
  | 'GAME_AD_UPLOADED'
  | 'GAME_AD_PLAYED'
  | 'GAME_AD_DELETED'
  | 'NEW_YEAR_CONFIG_UPDATED'
  | 'AUTO_POINT_RULE_UPDATED'
  | 'CHAT_TRANSLATE_GLOSSARY_UPDATED'
  | 'DLL_RELEASED'
  | 'PARTY_QUEUE_UPDATED'
  | 'ROTATION_UPDATED'
  | 'QUEST_CATALOG_UPDATED'
  | 'EQUIPMENT_CHANGED'
  | 'EQUIPMENT_CATALOG_IMPORTED'
  | 'OBJECTIVE_CREATED'
  | 'OBJECTIVE_UPDATED'
  | 'OBJECTIVE_DELETED'
  | 'EVENT_CREATED'
  | 'EVENT_CLAIMED'
  | 'EVENT_DENIED'
  | 'EVENT_CANCELLED'
  | 'POINTS_ADJUSTED'
  | 'AUCTION_CREATED'
  | 'AUCTION_CLOSED'
  | 'AUCTION_DELIVERED'
  | 'AUCTION_CANCELLED'
  | 'AUCTION_BID_CANCELLED'
  | 'AUCTION_DELETED'
  | 'MEMBER_DELETED'
  | 'MEMBER_RESTORED'
  | 'MEMBER_SUSPENDED'
  | 'MEMBER_UNSUSPENDED'
  | 'MEMBER_SELL_BLOCK_CHANGED'
  | 'MEMBER_ENGLISH_PLAYER_CHANGED'
  | 'MEMBER_PASSWORD_RESET'
  | 'MEMBER_PASSWORD_CHANGED'
  | 'NEWS_CREATED'
  | 'NEWS_UPDATED'
  | 'NEWS_DELETED'
  | 'DONATION_ACCEPTED'
  | 'DONATION_REJECTED'
  | 'DONATION_RATE_UPDATED'
  | 'EMOJI_CREATED'
  | 'EMOJI_DELETED'
  | 'PROFILE_UPDATED'
  | 'MEMBER_APPROVED'
  | 'MEMBER_REJECTED'
  | 'MEMBER_REGISTERED'
  | 'MEMBER_ROLE_CHANGED'

export interface AuthResponse {
  token: string | null
  memberId: number
  nickname: string | null
  role: Role
  status: MemberStatus
  level: number
  profileComplete: boolean
}

export interface Member {
  id: number
  email: string
  nickname: string
  avatarUrl: string | null
  raceId: number
  raceName: string
  classId: number
  className: string
  classImageUrl: string | null
  role: Role
  status: MemberStatus
  points: number
  availablePoints: number
  level: number
  profileComplete: boolean
  lastLoginAt: string | null
  suspendedAt: string | null
  suspensionReason: string | null
  blockedForSellAccount: boolean
  /** Last day (inclusive, Brasília, yyyy-mm-dd) the account is blocked for sale. */
  blockedForSellUntil: string | null
  /** Tag "English Player": the member's DLL shows panels, notices and shouts in English. */
  englishPlayer: boolean
  /** Has an email + password login (Discord-only accounts don't). */
  hasPassword: boolean
}

export interface SeedOption {
  id: number
  name: string
  imageUrl?: string | null
}

export interface Objective {
  id: number
  name: string
  points: number
  type: ObjectiveType
  dailyLimit: number | null
  createdAt: string
}

export interface GuildEvent {
  id: number
  objectiveId: number
  objectiveName: string
  points: number
  durationMinutes: number
  createdAt: string
  expiresAt: string
  active: boolean
  claimedByMe: boolean
}

export interface EventClaim {
  id: number
  objectiveName: string
  points: number
  claimedAt: string
  denied: boolean
  manual: boolean
}

/** Movimento de pontos de leilão do membro (desconto automático, ajuste manual ou estorno). */
export interface AuctionCharge {
  id: number
  amount: number
  modality: PointsModality
  reason: string
  /** Só no desconto automático de quem venceu. */
  auctionId: number | null
  items: string | null
  actorNickname: string
  createdAt: string
}

export interface ItemTalic {
  talicType: string
  level: number
  slot: number
}

export interface ItemGameIcon {
  category: LuaItemCategory
  gameIndex: number
  gameCode: string
  iconId: number
  spriteSheet: string
  spriteCols: number
}

export interface Item {
  id: number
  type: ItemType
  name: string
  rarity: string
  imageUrl: string | null
  gameCode: string | null
  gameIcon: ItemGameIcon | null
  description: string | null
  details: Record<string, unknown> | null
  talics: ItemTalic[]
  createdAt: string
}

export type EffectDisplayType = 'PERCENT_100' | 'FLAT' | 'BOOLEAN' | 'SEC_MILLIS'

export interface GameAccessoryEffect {
  code: number
  name: string
  displayType: EffectDisplayType
  rawValue: number | null
  displayValue: string
}

export interface GameAccessory {
  id: number
  gameCode: string
  name: string
  subtype: 'RING' | 'AMULET'
  iconId: number
  spriteSheet: string
  grade: number
  civilMask: string
  levelRequired: number
  fire: number
  water: number
  soil: number
  wind: number
  effects: GameAccessoryEffect[]
}

export interface GameArmor {
  id: number
  gameCode: string
  name: string
  slot: 'HELMET' | 'UPPER' | 'LOWER' | 'GAUNTLET' | 'SHOES'
  iconId: number
  spriteSheet: string
  spriteCols: number
  grade: number
  civilMask: string
  levelRequired: number
  defFc: number
  defFacing: number | null
  defFacingDisplay: number | null
  effects: GameAccessoryEffect[]
}

export type GameWeaponType =
  | 'KNIFE'
  | 'SWORD'
  | 'AXE'
  | 'HAMMER'
  | 'SPEAR'
  | 'BOW'
  | 'FIREARM'
  | 'LAUNCHER'
  | 'THROWING_KNIFE'
  | 'STAFF'
  | 'MINING_TOOL'
  | 'GRENADE_LAUNCHER'

export interface GameWeapon {
  id: number
  gameCode: string
  name: string
  weaponType: GameWeaponType
  iconId: number
  spriteSheet: string
  spriteCols: number
  grade: number
  civilMask: string
  levelRequired: number
  gaMinAf: number
  gaMaxAf: number
  maMinAf: number
  maMaxAf: number
  effects: GameAccessoryEffect[]
}

export interface CatalogIconRef {
  gameCode: string
  name: string
  iconId: number
  spriteSheet: string
  spriteCols?: number
}

export type LuaItemCategory =
  | 'WEAPON'
  | 'HELMET'
  | 'UPPER'
  | 'LOWER'
  | 'GLOVES'
  | 'SHOES'
  | 'AMULET'
  | 'RING'
  | 'SHIELD'
  | 'BOOTY'
  | 'BOX'
  | 'POTION'
  | 'RESOURCE'
  | 'RELIC'

export interface GameLuaItem {
  category: LuaItemCategory
  gameIndex: number
  gameCode: string
  name: string
  iconId: number
  spriteSheet: string
  spriteCols: number
  itemGrade: number
  levelRequired: number
}

export interface ItemSetEffect {
  code: number
  name: string
  displayType: EffectDisplayType
  rawValue: number | null
  displayValue: string
}

export interface ItemSet {
  id: number
  setCode: string
  civilMask: string | null
  head: string | null
  upper: string | null
  lower: string | null
  shoes: string | null
  gauntlet: string | null
  weapon: string | null
  shield: string | null
  amul1: string | null
  amul2: string | null
  ring1: string | null
  ring2: string | null
  cloack: string | null
  effects: ItemSetEffect[]
}

export interface EffectDefinition {
  code: number
  name: string
  displayType: EffectDisplayType
}

export interface AuctionItem {
  itemId: number
  itemName: string
  imageUrl: string | null
  quantity: number
  /** Game-catalog items render from a sprite instead of `imageUrl`. */
  gameIcon: ItemGameIcon | null
  /** Special Effects of the item (e.g. "Dodge +10"); empty for relics, built from the code. */
  effects?: string[]
}

/** "Name x5, Other" — quantity only when more than one. */
export const formatAuctionItems = (items: Pick<AuctionItem, 'itemName' | 'quantity'>[]) =>
  items.map((i) => (i.quantity > 1 ? `${i.itemName} x${i.quantity}` : i.itemName)).join(', ')

export interface Auction {
  deliveredAt?: string | null
  fixedDeadline?: boolean
  id: number
  status: AuctionStatus
  durationMinutes: number
  createdAt: string
  /** SCHEDULED: planned start (null = "em breve", started by hand). Open: when it opened. */
  startsAt: string | null
  endsAt: string
  currentBid: number
  winnerId: number | null
  winnerNickname: string | null
  leaderId: number | null
  leaderNickname: string | null
  tiedCount: number
  tied: boolean
  tiedMemberIds: number[]
  tiedMemberNicknames: string[]
  items: AuctionItem[]
  dolePhase: number
  /** 0 = none, 1 = countdown, 2 = spinning, 3 = landing on the drawn winner. */
  tieBreakPhase: number
  /** Monotonic per auction — newer state always has a higher version. */
  version: number
  serverTime: string
  /** Time left on the frozen clock while PAUSED. */
  pausedRemainingMs: number | null
}

export interface News {
  id: number
  title: string
  /** Sanitized server-side; sanitized again before rendering. */
  contentHtml: string
  authorId: number | null
  authorNickname: string | null
  createdAt: string
  editorNickname: string | null
  updatedAt: string | null
}

export interface DonationSettings {
  /** Points credited per 1kk (1 million) of Disena. */
  pointsPerKk: number
  updatedByNickname: string | null
  updatedAt: string | null
}

export interface Donation {
  id: number
  memberId: number
  memberNickname: string | null
  amountKk: number
  status: DonationStatus
  createdAt: string
  reviewedByNickname: string | null
  reviewedAt: string | null
  /** Set once accepted: the rate in force at that moment. */
  pointsPerKk: number | null
  pointsAwarded: number | null
}

export interface AuctionBidResult {
  requestId: string
  auctionId: number
  amount: number
  accepted: boolean
  error: string | null
  auction: Auction | null
}

export interface AuctionMessage {
  id: number
  type: string
  content: string
  imageUrl: string | null
  createdAt: string
  member?: { id: number; nickname: string }
  /** Quoted message when this one is a reply (only member messages can be replied to). */
  replyTo?: {
    id: number
    type: string
    content: string
    member: { id: number; nickname: string } | null
  } | null
  /** One entry per emoji, in first-use order, with who reacted (oldest first). */
  reactions?: AuctionMessageReaction[]
}

export interface AuctionMessageReaction {
  emoji: string
  members: { id: number; nickname: string }[]
}

export interface AuditLogEntry {
  id: number
  type: AuditLogType
  actorId: number | null
  actorNickname: string | null
  targetId: number | null
  targetNickname: string | null
  payload: Record<string, unknown>
  createdAt: string
}

export interface AuctionBidHistory {
  id: number
  memberId: number
  nickname: string
  amount: number
  createdAt: string
  cancelledAt: string | null
  cancelledBy: string | null
  cancellationReason: string | null
}

export interface Page<T> {
  content: T[]
  totalElements: number
  totalPages: number
  number: number
  size: number
}

export interface Phrase {
  id: number
  text: string
  memberId: number | null
  memberNickname: string | null
  memberAvatarUrl: string | null
  /** Linked member's nickname, or the name it was noted with. */
  author: string | null
  saidAt: string | null
  votes: number
  /** Nicknames of who voted, oldest vote first. */
  voters: string[]
}

export interface PhraseBoard {
  maxVotes: number
  myVotes: number[]
  phrases: Phrase[]
}
