import { describe, expect, it } from 'vitest'
import { CW_TREE_MINUTES, HAT_STEPS, JEWELRY_STEPS, TREE_MINUTES, countdown, hhmm, nextOf, tier, treeType, upgradeCost } from './newYearData'

/** 23/12/2026 15:00 UTC = 12:00 em Brasília. */
const NOON_BRT = Date.parse('2026-12-23T15:00:00Z')

describe('newYearData', () => {
  it('next tree is at :30 and the type rotates Toys, Garlands, Stars', () => {
    const next = nextOf(TREE_MINUTES, NOON_BRT)
    expect(hhmm(next.minute)).toBe('12:30')
    expect(next.at - NOON_BRT).toBe(30 * 60_000)
    expect(treeType(0 * 60 + 30)).toBe(0)   // 00:30 BRT = 06:30 Moscou: Toys
    expect(treeType(18 * 60 + 30)).toBe(0)
    expect(treeType(19 * 60 + 30)).toBe(1)  // Garlands
    expect(treeType(20 * 60 + 30)).toBe(2)  // Stars
  })

  it('CW tree after the 08:00 CW is at 15:50; after 23:50 it wraps to the next day', () => {
    expect(hhmm(nextOf(CW_TREE_MINUTES, NOON_BRT).minute)).toBe('15:50')
    const late = Date.parse('2026-12-24T02:55:00Z')  // 23:55 BRT
    const next = nextOf(CW_TREE_MINUTES, late)
    expect(hhmm(next.minute)).toBe('07:50')
    expect(next.at - late).toBe((7 * 60 + 55) * 60_000)
  })

  it('upgrade costs add up and keep the Star level of the last step', () => {
    expect(upgradeCost(HAT_STEPS, 0, 5)).toEqual({ needle: 250, ct: 149, diamond: 6, kk: 415, star: 5 })
    expect(upgradeCost(HAT_STEPS, 2, 3)).toEqual({ needle: 50, ct: 99, diamond: 0, kk: 100, star: 3 })
    expect(upgradeCost(JEWELRY_STEPS, 0, 5)).toEqual({ needle: 51, ct: 0, diamond: 0, kk: 37.5, star: 5 })
  })

  it('formats countdowns and top tiers', () => {
    expect(countdown(2 * 3600_000 + 5 * 60_000)).toBe('2h 05m')
    expect(countdown(250_000)).toBe('4m 10s')
    expect([tier(1), tier(4), tier(30), tier(31)]).toEqual([0, 1, 2, -1])
  })
})
