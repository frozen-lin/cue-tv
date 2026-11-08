import type {
  ConnectionTestResult,
  LlmProfile,
  LogEntry,
  ModelCatalogInput,
  ProfileDraft,
  ProviderPreset,
  RuntimeItem,
  SearchResult,
} from './types'
import { isLocalEndpoint } from '../lib/models'

const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

export const providerPresets: ProviderPreset[] = [
  {
    id: 'deepseek',
    name: 'DeepSeek',
    group: 'domestic',
    endpoint: 'https://api.deepseek.com',
    recommendedModel: 'deepseek-v4-pro',
    keyUrl: 'https://platform.deepseek.com/api_keys',
    local: false,
  },
  {
    id: 'dashscope',
    name: '阿里百炼',
    group: 'domestic',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    recommendedModel: 'qwen-plus',
    keyUrl: 'https://bailian.console.aliyun.com/',
    local: false,
  },
  {
    id: 'siliconflow',
    name: '硅基流动',
    group: 'domestic',
    endpoint: 'https://api.siliconflow.cn/v1',
    recommendedModel: 'deepseek-ai/DeepSeek-V3',
    keyUrl: 'https://cloud.siliconflow.cn/account/ak',
    local: false,
  },
  {
    id: 'zhipu',
    name: '智谱',
    group: 'domestic',
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    recommendedModel: 'glm-4-plus',
    keyUrl: 'https://open.bigmodel.cn/usercenter/apikeys',
    local: false,
  },
  {
    id: 'moonshot',
    name: 'Moonshot',
    group: 'domestic',
    endpoint: 'https://api.moonshot.cn/v1',
    recommendedModel: 'kimi-latest',
    keyUrl: 'https://platform.moonshot.cn/console/api-keys',
    local: false,
  },
  {
    id: 'minimax',
    name: 'MiniMax',
    group: 'domestic',
    endpoint: 'https://api.minimax.cn/v1',
    recommendedModel: 'MiniMax-M3.1-Flash',
    keyUrl: 'https://platform.minimax.cn/',
    local: false,
  },
  {
    id: 'ollama',
    name: 'Ollama',
    group: 'local',
    endpoint: 'http://192.168.1.10:11434/v1',
    recommendedModel: 'qwen2.5:7b',
    local: true,
  },
  {
    id: 'lmstudio',
    name: 'LM Studio',
    group: 'local',
    endpoint: 'http://192.168.1.10:1234/v1',
    recommendedModel: 'qwen2.5-7b-instruct',
    local: true,
  },
  {
    id: 'vllm',
    name: 'vLLM',
    group: 'local',
    endpoint: 'http://192.168.1.10:8000/v1',
    recommendedModel: 'Qwen/Qwen2.5-7B-Instruct',
    local: true,
  },
  {
    id: 'custom',
    name: '自定义端点',
    group: 'custom',
    endpoint: '',
    recommendedModel: '',
    local: false,
  },
]

const modelsByProvider: Record<string, string[]> = {
  deepseek: ['deepseek-v4-pro', 'deepseek-flash'],
  dashscope: [
    'qwen-plus',
    'qwen-max',
    'qwen-turbo',
    'qwen2.5-72b-instruct',
    'qwen2.5-vl-72b-instruct',
    'text-embedding-v3',
  ],
  siliconflow: [
    'deepseek-ai/DeepSeek-V3',
    'Qwen/Qwen2.5-72B-Instruct',
    'THUDM/glm-4-9b-chat',
    'BAAI/bge-m3',
  ],
  zhipu: ['glm-4-plus', 'glm-4-air', 'glm-4-flash', 'embedding-3'],
  moonshot: ['kimi-latest', 'moonshot-v1-8k', 'moonshot-v1-32k', 'moonshot-v1-128k'],
  minimax: ['MiniMax-M3.1-Flash', 'MiniMax-M3'],
  ollama: ['qwen2.5:7b', 'llama3.2:3b', 'deepseek-r1:7b', 'nomic-embed-text'],
  lmstudio: ['qwen2.5-7b-instruct', 'gemma-2-9b-it'],
  vllm: ['Qwen/Qwen2.5-7B-Instruct'],
  custom: ['gpt-4o', 'gpt-4.1', 'text-embedding-3-small'],
}

const customModels = ['gpt-4o', 'gpt-4.1', 'claude-sonnet-4-5', 'text-embedding-3-small']

const initialProfiles: LlmProfile[] = [
  {
    id: 'p-deepseek',
    name: 'DeepSeek 主力',
    providerId: 'deepseek',
    endpoint: 'https://api.deepseek.com',
    maskedApiKey: 'sk-****9f2a',
    hasApiKey: true,
    model: 'deepseek-v4-pro',
    active: true,
    updatedAt: Date.now() - 86_400_000,
  },
  {
    id: 'p-ollama',
    name: '本地 Ollama',
    providerId: 'ollama',
    endpoint: 'http://192.168.1.10:11434/v1',
    maskedApiKey: '',
    hasApiKey: false,
    model: 'qwen2.5:7b',
    active: false,
    updatedAt: Date.now() - 3_600_000,
  },
  {
    id: 'p-dashscope',
    name: '百炼备用',
    providerId: 'dashscope',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    maskedApiKey: 'sk-****3c71',
    hasApiKey: true,
    model: 'qwen-plus',
    active: false,
    updatedAt: Date.now() - 172_800_000,
  },
]

let db: LlmProfile[] = initialProfiles.map((profile) => ({ ...profile }))

export function resetMockData() {
  db = initialProfiles.map((profile) => ({ ...profile }))
}

export function presetById(id: string | null): ProviderPreset | null {
  return providerPresets.find((preset) => preset.id === id) ?? null
}

export async function listProfiles(): Promise<LlmProfile[]> {
  await delay(220)
  return db.map((profile) => ({ ...profile }))
}

export async function saveProfile(draft: ProfileDraft): Promise<LlmProfile> {
  await delay(480)
  if (draft.apiKey === 'bad') {
    throw new Error('认证失败，请检查 API Key')
  }
  const existing = draft.id ? db.find((profile) => profile.id === draft.id) : undefined
  const profile: LlmProfile = {
    id: existing?.id ?? `p-${Date.now()}`,
    name: draft.name.trim() || '未命名档案',
    providerId: draft.providerId,
    endpoint: draft.endpoint.trim(),
    maskedApiKey: draft.apiKey.trim() ? maskKey(draft.apiKey) : (existing?.maskedApiKey ?? ''),
    hasApiKey: Boolean(draft.apiKey.trim()) || Boolean(existing?.hasApiKey),
    model: draft.model.trim(),
    active: true,
    updatedAt: Date.now(),
  }
  db = db.map((item) => ({ ...item, active: false }))
  db = existing
    ? db.map((item) => (item.id === existing.id ? profile : item))
    : [profile, ...db]
  return { ...profile }
}

export async function activateProfile(id: string): Promise<void> {
  await delay(180)
  db = db.map((profile) => ({ ...profile, active: profile.id === id }))
}

export async function deleteProfile(id: string): Promise<void> {
  await delay(260)
  const removed = db.find((profile) => profile.id === id)
  db = db.filter((profile) => profile.id !== id)
  if (removed?.active && db.length > 0) {
    db = db.map((profile, index) => ({ ...profile, active: index === 0 }))
  }
}

export async function fetchModels(input: ModelCatalogInput): Promise<string[]> {
  await delay(720)
  if (input.apiKey === 'bad') {
    throw new Error('认证失败，请检查 API Key')
  }
  if (input.endpoint.includes('fail')) {
    throw new Error('无法连接端点，请检查地址和网络')
  }
  if (!input.apiKey.trim() && !isLocalEndpoint(input.endpoint)) {
    throw new Error('请先填写 API Key')
  }
  return [...(modelsByProvider[input.providerId ?? ''] ?? customModels)]
}

export async function testConnection(input: ModelCatalogInput): Promise<ConnectionTestResult> {
  await delay(860)
  if (input.apiKey === 'bad') {
    return { success: false, message: '认证失败，请检查 API Key' }
  }
  if (input.endpoint.includes('timeout')) {
    return { success: false, message: '请求超时，请检查网络或端点' }
  }
  if (!input.apiKey.trim() && !isLocalEndpoint(input.endpoint)) {
    return { success: false, message: '请先填写 API Key' }
  }
  return { success: true, message: '连接成功，模型可用' }
}

export async function searchMedia(keyword: string): Promise<SearchResult[]> {
  await delay(620)
  const base = keyword.trim() || '庆余年'
  return [
    {
      id: 'r-1',
      title: `${base} 第二季`,
      source: '量子资源',
      resolution: '4K',
      episode: '全 36 集',
    },
    {
      id: 'r-2',
      title: `${base} 第一季`,
      source: '非凡资源',
      resolution: '1080P',
      episode: '全 46 集',
    },
    {
      id: 'r-3',
      title: `${base} 特别版`,
      source: '最大资源',
      resolution: '1080P',
      episode: '全 12 集',
    },
    {
      id: 'r-4',
      title: `${base} 纪录片`,
      source: '量子资源',
      resolution: '720P',
      episode: '全 6 集',
    },
  ]
}

export const mockRuntimeItems: RuntimeItem[] = [
  { id: 'shizuku', label: 'Shizuku', value: '已就绪', level: 'ok' },
  { id: 'accessibility', label: '无障碍', value: '已开启', level: 'ok' },
  { id: 'target', label: '影视仓', value: 'v3.1.2', level: 'ok' },
  { id: 'network', label: '局域网', value: '192.168.1.23', level: 'info' },
]

export const mockLogs: LogEntry[] = [
  {
    id: 'l-1',
    at: Date.now() - 120_000,
    direction: 'recv',
    text: '已开始播放《庆余年 第二季》第 1 集',
  },
  {
    id: 'l-2',
    at: Date.now() - 130_000,
    direction: 'send',
    text: '打开影视仓搜索庆余年并播放',
  },
  {
    id: 'l-3',
    at: Date.now() - 600_000,
    direction: 'system',
    text: 'Shizuku 已连接，控制通道就绪',
  },
  {
    id: 'l-4',
    at: Date.now() - 900_000,
    direction: 'system',
    text: '手机已配对，控制会话建立',
  },
]

function maskKey(raw: string): string {
  const key = raw.trim()
  if (key.length <= 4) return '****'
  if (key.length <= 8) return `${key.slice(0, 2)}****`
  return `${key.slice(0, 3)}****${key.slice(-4)}`
}
