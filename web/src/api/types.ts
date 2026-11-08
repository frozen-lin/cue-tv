export type TabId = 'control' | 'device' | 'config' | 'log'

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
  updatedAt: number
}

export interface ProfileDraft {
  id?: string
  name: string
  providerId: string | null
  endpoint: string
  apiKey: string
  model: string
}

export interface ModelCatalogInput {
  providerId: string | null
  endpoint: string
  apiKey: string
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

export type TaskState = 'idle' | 'running' | 'success' | 'failed'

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
  resolution: string
  episode: string
}

export interface PlaybackState {
  title: string
  episode: string
  source: string
  state: 'playing' | 'paused'
}

export type LogDirection = 'send' | 'recv' | 'system'

export interface LogEntry {
  id: string
  at: number
  direction: LogDirection
  text: string
}
