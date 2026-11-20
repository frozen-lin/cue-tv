import type { PluginCapability } from './types'
import { isPluginCapability } from './types'
import { classifyHttpError } from '../lib/protocol'
import { requestJson } from './http'
import { HttpStatusError, type Fetcher } from './status'

/** 插件公开摘要；字段由后端契约下发，前端不新增应用知识。 */
export interface ActivePluginDto {
  id: string
  displayName: string
  /** 受控图标标识（不是 HTML），前端必须映射到内置组件渲染。 */
  icon: string
  capabilities: string[]
}

/** /api/plugin 响应；不暴露包名与搜索端口。 */
export interface PluginStatusDto {
  active: boolean
  plugin: ActivePluginDto | null
  installedPlugins?: ActivePluginDto[]
  defaultAppId?: string | null
  defaultAppWarning?: string | null
  candidateNotice?: string | null
}

export interface NormalizedPluginStatus {
  active: boolean
  plugin: ActivePluginDto | null
  /** 过滤掉未知取值后的能力列表，保证「新增能力不改前端」。 */
  capabilities: PluginCapability[]
  /** 全部已安装插件；设置页的默认应用候选项。 */
  installedPlugins: ActivePluginDto[]
  defaultAppId: string | null
  defaultAppWarning: string | null
  /** 后端过滤掉无起播编排应用时的说明。 */
  candidateNotice: string | null
}

/**
 * 读取插件与默认应用状态。
 *
 * 接口尚未部署时 404 视为「未激活插件」，其余错误仍然抛出，
 * 避免把认证与故障静默吞掉。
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
    return emptyStatus()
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

/** 保存默认应用；服务端返回最新状态，调用方据此刷新界面。 */
export async function saveDefaultApp(
  pluginId: string,
  fetcher: Fetcher = fetch,
): Promise<NormalizedPluginStatus> {
  const dto = await requestJson<PluginStatusDto>(
    fetcher,
    '/api/plugin/default-app',
    {
      method: 'PUT',
      body: { pluginId },
      responseError: '插件响应格式错误',
    },
  )
  return normalizePluginStatus(dto)
}

/** 容错解析：字段缺失或类型不符时退化为「未激活」，不抛异常。 */
export function normalizePluginStatus(raw: unknown): NormalizedPluginStatus {
  const body = isRecord(raw) ? raw : {}
  const installedPlugins = Array.isArray(body.installedPlugins)
    ? body.installedPlugins.map(normalizePlugin).filter((plugin): plugin is ActivePluginDto => plugin !== null)
    : []
  const candidate = normalizePlugin(body.plugin)
  const active = body.active === true && candidate !== null
  const plugin = active ? candidate : null
  const defaultAppId = typeof body.defaultAppId === 'string' && body.defaultAppId.trim()
    ? body.defaultAppId.trim()
    : plugin?.id ?? installedPlugins[0]?.id ?? null
  return {
    active,
    plugin,
    capabilities: plugin ? filterCapabilities(plugin.capabilities) : [],
    installedPlugins,
    defaultAppId,
    defaultAppWarning: typeof body.defaultAppWarning === 'string' && body.defaultAppWarning
      ? body.defaultAppWarning
      : null,
    candidateNotice: typeof body.candidateNotice === 'string' && body.candidateNotice
      ? body.candidateNotice
      : null,
  }
}

function emptyStatus(): NormalizedPluginStatus {
  return {
    active: false,
    plugin: null,
    capabilities: [],
    installedPlugins: [],
    defaultAppId: null,
    defaultAppWarning: null,
    candidateNotice: null,
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function normalizePlugin(raw: unknown): ActivePluginDto | null {
  if (!isRecord(raw)) {
    return null
  }
  const id = typeof raw.id === 'string' ? raw.id : ''
  const displayName = typeof raw.displayName === 'string' ? raw.displayName : ''
  if (!id && !displayName) {
    return null
  }
  const capabilities = Array.isArray(raw.capabilities)
    ? raw.capabilities.filter((item): item is string => typeof item === 'string')
    : []
  return {
    id,
    displayName,
    icon: typeof raw.icon === 'string' ? raw.icon : '',
    capabilities,
  }
}

function filterCapabilities(raw: string[]): PluginCapability[] {
  return raw.filter(isPluginCapability)
}
