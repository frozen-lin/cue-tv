import type { Component } from 'vue'
import {
  Clapperboard,
  Repeat,
  Search,
  Tv,
  type LucideIcon,
} from 'lucide-vue-next'
import type { PluginCapability } from '../api/types'

/** 受控图标标识到内置组件的映射；未知标识一律回退，不渲染后端字符串。 */
const PLUGIN_ICONS: Record<string, LucideIcon> = {
  tv: Tv,
  search: Search,
  playback: Clapperboard,
  switchSource: Repeat,
  app: Clapperboard,
}

export const DEFAULT_PLUGIN_ICON: LucideIcon = Tv

/**
 * 插件区块头部的能力徽标，顺序固定，仅展示前端已支持的能力。
 * 后端新增能力时这里不变，未支持的取值会被忽略而不是报错。
 */
export const CAPABILITY_BADGES: ReadonlyArray<{
  id: PluginCapability
  label: string
  icon: LucideIcon
}> = [
  { id: 'search', label: '搜索', icon: Search },
  { id: 'playback', label: '播放', icon: Clapperboard },
  { id: 'switchSource', label: '换源', icon: Repeat },
  { id: 'launchApp', label: '启动应用', icon: Tv },
]

/** 按固定顺序返回已激活且前端支持的能力徽标。 */
export function capabilityBadges(capabilities: readonly PluginCapability[]) {
  const active = new Set(capabilities)
  return CAPABILITY_BADGES.filter((badge) => active.has(badge.id))
}

/** 后端下发的图标标识映射为内置组件；禁止把字符串直接插入 DOM。 */
export function pluginIcon(icon: string): Component {
  return PLUGIN_ICONS[icon] ?? DEFAULT_PLUGIN_ICON
}
