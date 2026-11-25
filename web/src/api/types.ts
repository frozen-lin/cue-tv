export type TabId = 'control' | 'device' | 'config' | 'log'

/**
 * 插件特性能力标识，与后端 /api/plugin 的 capabilities 字符串枚举一致。
 * 后端可能新增取值，前端遇到未知值直接忽略，不报错。
 */
export type PluginCapability = 'search' | 'playback' | 'switchSource' | 'launchApp' | 'history'

const PLUGIN_CAPABILITIES: readonly PluginCapability[] = [
  'search',
  'playback',
  'switchSource',
  'launchApp',
  'history',
]

/** 判断字符串是否为已支持的插件能力；未知能力一律按未支持处理。 */
export function isPluginCapability(value: string): value is PluginCapability {
  return (PLUGIN_CAPABILITIES as readonly string[]).includes(value)
}
/**
 * 用户可见操作入口，由后端 exposedFeatures 下发。
 * 与 capabilities（Agent 能力）语义不同，前端只按这里决定渲染哪些操作。
 */
export type ExposedFeature = 'search' | 'play' | 'launch' | 'history'

const EXPOSED_FEATURES: readonly ExposedFeature[] = ['search', 'play', 'launch', 'history']

/** 未知操作入口一律忽略，保证后端新增取值不改前端。 */
export function isExposedFeature(value: string): value is ExposedFeature {
  return (EXPOSED_FEATURES as readonly string[]).includes(value)
}

export type ProviderGroup = 'domestic' | 'local' | 'custom'

export interface ProviderPreset {
  id: string
  name: string
  group: ProviderGroup
  endpoint: string
  recommendedModel: string
  keyUrl?: string
  local: boolean
}

export interface LlmProfile {
  id: string
  name: string
  providerId: string | null
  endpoint: string
  maskedApiKey: string
  hasApiKey: boolean
  model: string
  active: boolean
  configured: boolean
}

export interface ProfileDraft {
  id?: string
  name: string
  providerId: string | null
  endpoint: string
  apiKey: string
  model: string
}

export interface AsrConfig {
  provider: string
  hasSecretId: boolean
  hasSecretKey: boolean
}

export interface AsrDraft {
  provider: string
  secretId: string
  secretKey: string
}

export interface ModelCatalogInput {
  /** 已保存档案 ID；非空时服务端使用档案中的端点和 Key。 */
  profileId?: string | null
  providerId: string | null
  endpoint: string
  apiKey: string
  workspaceId?: string | null
  /** 为 true 时绕过服务端 10 分钟缓存。 */
  refresh?: boolean
}

export interface ModelCatalogResult {
  models: string[]
  cached: boolean
  stale: boolean
  fetchedAtMillis: number
  manualInput: boolean
  code: string | null
  message: string
}

export interface ConnectionTestResult {
  success: boolean
  message: string
}

export type RuntimeLevel = 'ok' | 'warn' | 'error' | 'info'

export interface RuntimeItem {
  id: string
  label: string
  value: string
  level: RuntimeLevel
}

export type TaskState = 'idle' | 'running' | 'playback' | 'cancelled' | 'done' | 'error'

export interface AgentStep {
  id: string
  label: string
  detail: string
  state: 'running' | 'success' | 'failed'
}

export interface AgentTask {
  text: string
  state: TaskState
  detail: string
  steps: AgentStep[]
}

export interface SearchResult {
  id: string
  title: string
  source: string
  /** 协议返回的备注；旧 mock 数据可能没有。 */
  note?: string
  /** 以下字段仅用于兼容旧 mock 原型，真实协议不再提供。 */
  resolution?: string
  episode?: string
  nodeId?: string | null
}

export interface PlaybackState {
  title: string
  episode: string
  source: string
  state: 'loading' | 'playing' | 'paused' | 'error'
  detail: string
  error: string
  /** 快进能力：null 表示尚未确认，false 表示暂不可用。 */
  fastForwardSupported: boolean | null
}

export type LogDirection = 'send' | 'recv' | 'system'

export interface LogEntry {
  id: string
  at: number
  direction: LogDirection
  text: string
}
