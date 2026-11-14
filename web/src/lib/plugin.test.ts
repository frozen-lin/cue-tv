import { describe, expect, it } from 'vitest'
import { Clapperboard, Repeat, Search, Tv } from 'lucide-vue-next'
import { capabilityBadges, pluginIcon } from './plugin'

describe('capabilityBadges', () => {
  it('按固定顺序返回已激活能力', () => {
    expect(capabilityBadges(['launchApp', 'search']).map((badge) => badge.id)).toEqual([
      'search',
      'launchApp',
    ])
  })

  it('未激活能力不展示', () => {
    expect(capabilityBadges(['switchSource']).map((badge) => badge.label)).toEqual(['换源'])
  })

  it('能力为空时不渲染徽标', () => {
    expect(capabilityBadges([])).toEqual([])
  })
})

describe('pluginIcon', () => {
  it('把受控标识映射到内置图标组件', () => {
    expect(pluginIcon('tv')).toBe(Tv)
    expect(pluginIcon('search')).toBe(Search)
    expect(pluginIcon('playback')).toBe(Clapperboard)
    expect(pluginIcon('switchSource')).toBe(Repeat)
  })

  it('未知标识回退到默认图标，绝不透传字符串', () => {
    const component = pluginIcon('<img src=x onerror=alert(1)>')
    expect(component).toBe(Tv)
  })
})
