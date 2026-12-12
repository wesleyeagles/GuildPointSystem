import { describe, expect, it } from 'vitest'
import { formatEffectText } from './catalogUtils'

describe('effect percentage display', () => {
  it.each([
    ['All Attack Power 13.0000%', 'All Attack Power 13%'],
    ['HP Max 4.0000%', 'HP Max 4%'],
    ['Attack 13.0000% · HP 4.0000%', 'Attack 13% · HP 4%'],
    ['Defense 1.5000%', 'Defense 1.5%'],
    ['Defense 1,5000%', 'Defense 1,5%'],
    ['Bonus 0.1250%', 'Bonus 0.125%'],
    ['Penalty -1.5000%', 'Penalty -1.5%'],
    ['Bonus +4.0000%', 'Bonus +4%'],
    ['Bonus 0.0000%', 'Bonus 0%'],
    ['Bonus 13.0000 %', 'Bonus 13 %'],
    ['Attack 13%', 'Attack 13%'],
    ['Bonus 1.2345%', 'Bonus 1.2345%'],
    ['Attack 1,234.0000%', 'Attack 1,234.0000%'],
    ['Speed 1.0000 · Range 20', 'Speed 1.0000 · Range 20'],
    ['', ''],
  ])('formats %s without rounding meaningful digits', (value, expected) => {
    expect(formatEffectText(value)).toBe(expected)
    expect(formatEffectText(expected)).toBe(expected)
  })
})
