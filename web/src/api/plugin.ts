import type { PluginCapability } from './types'
import { isPluginCapability } from './types'
import { classifyHttpError } from '../lib/protocol'
import { HttpStatusError, type Fetcher } from './status'

/** 激活插件的公开摘要；字段由后端契约下发，前端不新增应用知识。 */
export interface ActivePluginDto {
  id: string
  displayName: string
  /** 受控图标标识（不是 HTML），前端必须映射到内置组件渲染。 */
  icon: string
  capabilities: string[]
}

/** /api/plugin 响应；active=false 时 plugin 为 null。 */
export interface PluginStatusDto {
  active: boolean
  plugin: ActivePluginDto | null
}

export interface NormalizedPluginStatus {
  active: boolean
  plugin: ActivePluginDto | null
  /** 过滤掉未知取值后的能力列表，保证「新增能力不改前端」。 */
  capabilities: PluginCapability[]
}

/**
 * 读取激活插件的能力声明。
 *
 * 接口可能尚未部署（车道 F 未落地）：404 视为「未激活插件」，
 * 其余错误仍然抛出，避免把认证与故障静默吞掉。
 */
export async function fetchPluginStatus(
  fetcher: Fetcher = fetch,
): Promise<NormalizedPluginStatus> {
  let response: Response
  try {
    response = await fetcher('/api/plugin', {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    })
  } catch {
    throw new HttpStatusError('无法连接电视，请检查网络后重试', 0)
  }
  if (response.status === 404) {
    return { active: false, plugin: null, capabilities: [] }
  }
  if (!response.ok) {
    const body = await response.text().catch(() => '')
    throw new HttpStatusError(classifyHttpError(response.status, body), response.status)
  }
  let raw: unknown
  try {
    raw = await response.json()
  } catch {
    throw new HttpStatusError('插件状态响应格式错误', response.status)
  }
  return normalizePluginStatus(raw)
}

/** 容错解析：字段缺失或类型不符时退化为「未激活」，不抛异常。 */
export function normalizePluginStatus(raw: unknown): NormalizedPluginStatus {
  if (typeof raw !== 'object' || raw === null) {
    return { active: false, plugin: null, capabilities: [] }
  }
  const body = raw as Record<string, unknown>
  const pluginRaw = body.plugin
  if (body.active !== true || typeof pluginRaw !== 'object' || pluginRaw === null) {
    return { active: false, plugin: null, capabilities: [] }
  }
  const plugin = pluginRaw as Record<string, unknown>
  const id = typeof plugin.id === 'string' ? plugin.id : ''
  const displayName = typeof plugin.displayName === 'string' ? plugin.displayName : ''
  const icon = typeof plugin.icon === 'string' ? plugin.icon : ''
  if (!id && !displayName) {
    return { active: false, plugin: null, capabilities: [] }
  }
  const rawCapabilities = Array.isArray(plugin.capabilities) ? plugin.capabilities : []
  const capabilities = rawCapabilities
    .filter((item): item is string => typeof item === 'string')
    .filter(isPluginCapability)
  return {
    active: true,
    plugin: { id, displayName, icon, capabilities: rawCapabilities.filter(Boolean) as string[] },
    capabilities,
  }
}
