import type { Page, Route } from '@playwright/test'
import type { RuntimeStatusDto } from '../src/api/protocol'

export interface FakeProfile {
  id: string
  name: string
  providerId: string | null
  endpoint: string
  model: string
  maskedApiKey: string
  hasApiKey: boolean
  active: boolean
  configured: boolean
}

export interface RecordedRequest {
  method: string
  path: string
  body: Record<string, unknown> | null
}

export interface AsrState {
  provider: string
  hasSecretId: boolean
  hasSecretKey: boolean
}

export interface PairedDevice {
  deviceId: string
  deviceName: string
}

export interface FakeServerOptions {
  profiles?: FakeProfile[]
  /** 覆盖模型目录响应；默认返回三个可选中模型。 */
  modelResponse?: (body: Record<string, unknown>) => Record<string, unknown>
  /** 让档案写入请求返回指定状态码，用于验证 401/403/429 提示。 */
  saveStatus?: number
  saveError?: string
  /** 覆盖 /api/plugin 响应；默认激活 tvbox 插件。 */
  pluginResponse?: () => Record<string, unknown>
  /** /api/plugin 的 HTTP 状态码，用于模拟接口尚未部署。 */
  pluginStatus?: number
  /** 默认应用候选项；后端只下发已安装且可起播的插件。 */
  installedPlugins?: Array<Record<string, unknown>>
  /** 全量目标应用；控制页图标列表的数据源。 */
  allPlugins?: Array<Record<string, unknown>>
  defaultAppId?: string
  defaultAppWarning?: string | null
  /** 后端过滤掉无起播编排应用时下发的说明。 */
  candidateNotice?: string | null
  /** 让默认应用保存请求返回指定状态码，用于验证失败提示。 */
  defaultAppSaveStatus?: number
  defaultAppSaveError?: string
  /** 让配对接口返回指定状态码，用于验证 400/403/429 提示。 */
  pairStatus?: number
  pairError?: string
}

export interface FakeServer {
  requests: RecordedRequest[]
  profiles: () => FakeProfile[]
  asr: () => AsrState
  paired: () => PairedDevice | null
  defaultAppId: () => string | null
}

const DEFAULT_MODELS = ['deepseek-v4-pro', 'deepseek-reasoner', 'qwen2.5:7b']

const STATUS_BODY: RuntimeStatusDto = {
  shizukuState: 'ready',
  accessibilityEnabled: true,
  keepAliveMode: 'pip',
  targetAppDetected: true,
  targetAppPackageName: 'com.fongmi.android.tv',
  targetAppVersion: '3.1.2',
  targetAppActivePackageName: 'com.fongmi.android.tv',
  tvIp: '192.168.1.23',
  llmConfigured: true,
  llmMaskedApiKey: 'sk-***abcd',
  llmBaseUrl: 'https://api.deepseek.com',
  llmModel: 'deepseek-v4-pro',
  agentAvailable: true,
  taskState: 'idle',
  taskDetail: null,
  serverRunning: true,
  updatedAtMillis: 1,
}

/** 激活插件能力声明，与后端契约一致。 */
const TVBOX = {
  id: 'tvbox',
  displayName: '影视仓',
  icon: 'tv',
  capabilities: ['search', 'playback', 'switchSource', 'launchApp'],
  exposedFeatures: ['search', 'play', 'launch'],
  installed: true,
  playable: true,
}

const QIGUA = {
  id: 'qigua',
  displayName: '银河奇异果',
  icon: 'tv',
  capabilities: ['search', 'playback', 'launchApp'],
  exposedFeatures: ['search', 'launch'],
  installed: true,
  playable: false,
}

const ACTIVE_PLUGIN = {
  active: true,
  plugin: TVBOX,
  installedPlugins: [TVBOX, QIGUA],
  allPlugins: [TVBOX, QIGUA],
  defaultAppId: 'tvbox',
  defaultAppWarning: null,
  candidateNotice: '仅列出已安装且具备确定性起播编排的应用；其他应用仍可在语音任务中显式指定。',
}

export function sampleProfile(overrides: Partial<FakeProfile> = {}): FakeProfile {
  return {
    id: 'p-deepseek',
    name: 'DeepSeek 主力',
    providerId: 'deepseek',
    endpoint: 'https://api.deepseek.com',
    model: 'deepseek-v4-pro',
    maskedApiKey: 'sk-***abcd',
    hasApiKey: true,
    active: true,
    configured: true,
    ...overrides,
  }
}

/**
 * 用 Playwright 路由拦截模拟真实档案与模型目录接口。
 *
 * 测试不依赖电视或真实 LLM；所有请求仍在同源页面内完成，
 * 因此能覆盖前端对 HTTP 状态码、manualInput 和缓存字段的处理。
 */
export async function installFakeServer(
  page: Page,
  options: FakeServerOptions = {},
): Promise<FakeServer> {
  let profiles = (options.profiles ?? []).map((profile) => ({ ...profile }))
  let sequence = 0
  let asr: AsrState = { provider: 'tencent', hasSecretId: false, hasSecretKey: false }
  let paired: PairedDevice | null = null
  let currentDefaultAppId: string = options.defaultAppId ?? 'tvbox'
  const requests: RecordedRequest[] = []
  const installedPlugins = options.installedPlugins ?? ACTIVE_PLUGIN.installedPlugins

  const pluginBody = (): Record<string, unknown> => {
    const plugin = installedPlugins.find(
      (candidate) => candidate.id === currentDefaultAppId,
    ) ?? null
    const fallback: Record<string, unknown> = {
      active: plugin !== null,
      plugin,
      installedPlugins,
      allPlugins: options.allPlugins ?? installedPlugins,
      defaultAppId: currentDefaultAppId,
      defaultAppWarning: options.defaultAppWarning ?? null,
      candidateNotice: options.candidateNotice ?? ACTIVE_PLUGIN.candidateNotice,
    }
    const overridden = options.pluginResponse?.()
    return overridden ? { ...fallback, ...overridden } : fallback
  }

  const server: FakeServer = {
    requests,
    profiles: () => profiles.map((profile) => ({ ...profile })),
    asr: () => ({ ...asr }),
    paired: () => (paired ? { ...paired } : null),
    defaultAppId: () => currentDefaultAppId,
  }

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname
    const method = request.method()
    const body = parseBody(request.postData())
    requests.push({ method, path, body })

    if (path === '/api/status' && method === 'GET') {
      return json(route, STATUS_BODY)
    }

    if (path === '/api/pair' && method === 'POST') {
      const input = body ?? {}
      const deviceName = String(input.deviceName ?? '').trim()
      if (options.pairStatus) {
        return json(route, { error: options.pairError ?? '配对失败' }, options.pairStatus)
      }
      if (!deviceName) {
        return json(route, { error: '设备名不能为空，且不超过 24 个字符' }, 400)
      }
      paired = { deviceId: 'd-1', deviceName }
      return json(route, { ...paired, credential: 'cred-e2e' })
    }

    if (path === '/api/pair/clear' && method === 'POST') {
      paired = null
      return json(route, { cleared: true })
    }

    if (path === '/api/plugin' && method === 'GET') {
      return json(route, pluginBody(), options.pluginStatus ?? 200)
    }

    if (path === '/api/plugin/default-app' && method === 'PUT') {
      if (options.defaultAppSaveStatus) {
        return json(
          route,
          { error: options.defaultAppSaveError ?? '保存默认应用失败' },
          options.defaultAppSaveStatus,
        )
      }
      const pluginId = String(body?.pluginId ?? '').trim()
      if (!installedPlugins.some((candidate) => candidate.id === pluginId)) {
        return json(route, { error: '所选应用未安装，无法设为默认应用' }, 400)
      }
      currentDefaultAppId = pluginId
      return json(route, pluginBody())
    }

    if (path === '/api/plugin/launch' && method === 'POST') {
      const pluginId = String(body?.pluginId ?? '').trim()
      const target = installedPlugins.find((candidate) => candidate.id === pluginId)
      if (!target) {
        return json(route, { error: '所选应用未安装，无法启动' }, 400)
      }
      return json(route, { success: true, message: '' })
    }

    if (path === '/api/accessibility/enable' && method === 'POST') {
      return json(route, {
        success: true,
        method: 'direct',
        message: '无障碍服务已启用',
      })
    }

    if (path === '/api/models' && method === 'POST') {
      const input = body ?? {}
      const response = options.modelResponse?.(input) ?? {
        models: DEFAULT_MODELS,
        cached: false,
        stale: false,
        fetchedAtMillis: Date.now(),
        manualInput: false,
        code: null,
        message: null,
      }
      return json(route, response)
    }

    if (path === '/api/asr' && method === 'GET') {
      return json(route, { ...asr })
    }

    if (path === '/api/asr' && method === 'PUT') {
      const input = body ?? {}
      const secretId = String(input.secretId ?? '').trim()
      const secretKey = String(input.secretKey ?? '').trim()
      if (!secretId || !secretKey) {
        return json(route, { error: '请填写 SecretId 与 SecretKey' }, 400)
      }
      asr = {
        provider: String(input.provider ?? '').trim() || 'tencent',
        hasSecretId: true,
        hasSecretKey: true,
      }
      return json(route, { ...asr })
    }

    if (path === '/api/profiles' && method === 'GET') {
      return json(route, listResponse(profiles))
    }

    if (path === '/api/profiles' && method === 'POST') {
      if (options.saveStatus) {
        return json(route, { error: options.saveError ?? '保存失败' }, options.saveStatus)
      }
      const input = body ?? {}
      if (
        !String(input.apiKey ?? '').trim() &&
        !isLocalEndpoint(String(input.endpoint ?? ''))
      ) {
        return json(route, { error: '云端端点必须填写 API Key' }, 400)
      }
      const id = `p-${++sequence}`
      profiles = activate(profiles, id, writeProfile(id, input, null))
      return json(route, listResponse(profiles))
    }

    if (path.startsWith('/api/profiles/')) {
      const rest = path.slice('/api/profiles/'.length)
      const id = decodeURIComponent(rest.replace(/\/activate$/, ''))
      const existing = profiles.find((profile) => profile.id === id) ?? null

      if (method === 'PUT') {
        if (options.saveStatus) {
          return json(route, { error: options.saveError ?? '保存失败' }, options.saveStatus)
        }
        if (!existing) {
          return json(route, { error: '档案不存在' }, 404)
        }
        const input = body ?? {}
        const nextEndpoint = String(input.endpoint ?? '').trim()
        const nextKey = String(input.apiKey ?? '').trim()
        const canReuseKey =
          existing.hasApiKey && sameAuthority(existing.endpoint, nextEndpoint)
        if (!nextKey && !isLocalEndpoint(nextEndpoint) && !canReuseKey) {
          const authorityChanged = !sameAuthority(existing.endpoint, nextEndpoint)
          return json(
            route,
            {
              error:
                authorityChanged && existing.hasApiKey
                  ? '更换端点主机或端口时必须重新填写 API Key'
                  : '云端端点必须填写 API Key',
            },
            400,
          )
        }
        profiles = activate(profiles, id, writeProfile(id, input, existing))
        return json(route, listResponse(profiles))
      }

      if (method === 'POST' && rest.endsWith('/activate')) {
        if (!existing) {
          return json(route, { error: '档案不存在' }, 404)
        }
        profiles = profiles.map((profile) => ({
          ...profile,
          active: profile.id === id,
        }))
        return json(route, listResponse(profiles))
      }

      if (method === 'DELETE') {
        const removed = profiles.find((profile) => profile.id === id) ?? null
        profiles = profiles.filter((profile) => profile.id !== id)
        if (removed?.active && profiles.length > 0) {
          profiles = profiles.map((profile, index) => ({
            ...profile,
            active: index === 0,
          }))
        }
        return json(route, listResponse(profiles))
      }
    }

    return json(route, { error: `未模拟的接口：${method} ${path}` }, 404)
  })

  return server
}

function listResponse(profiles: FakeProfile[]) {
  return {
    profiles: profiles.map((profile) => ({ ...profile })),
    activeProfileId: profiles.find((profile) => profile.active)?.id ?? null,
  }
}

function activate(
  profiles: FakeProfile[],
  id: string,
  written: FakeProfile,
): FakeProfile[] {
  const exists = profiles.some((profile) => profile.id === id)
  const next = exists
    ? profiles.map((profile) => (profile.id === id ? written : profile))
    : [written, ...profiles]
  return next.map((profile) => ({
    ...profile,
    active: profile.id === id,
  }))
}

function writeProfile(
  id: string,
  body: Record<string, unknown>,
  existing: FakeProfile | null,
): FakeProfile {
  const apiKey = String(body.apiKey ?? '').trim()
  return {
    id,
    name: String(body.name ?? '').trim() || '未命名档案',
    providerId: (body.providerId as string | null | undefined) ?? null,
    endpoint: String(body.endpoint ?? '').trim(),
    model: String(body.model ?? '').trim(),
    maskedApiKey: apiKey
      ? maskKey(apiKey)
      : (existing?.maskedApiKey ?? ''),
    hasApiKey: Boolean(apiKey) || Boolean(existing?.hasApiKey),
    active: true,
    configured: true,
  }
}

function maskKey(raw: string): string {
  if (raw.length <= 4) {
    return '****'
  }
  if (raw.length <= 8) {
    return `${raw.slice(0, 2)}****`
  }
  return `${raw.slice(0, 3)}****${raw.slice(-4)}`
}

function sameAuthority(first: string, second: string): boolean {
  try {
    const a = new URL(first)
    const b = new URL(second)
    return a.protocol === b.protocol && a.host === b.host
  } catch {
    return false
  }
}

function isLocalEndpoint(endpoint: string): boolean {
  try {
    const host = new URL(endpoint).hostname.toLowerCase().replace(/^\[|\]$/g, '')
    if (host === 'localhost' || host.endsWith('.local')) {
      return true
    }
    if (host === '::1' || host.startsWith('fe80:')) {
      return true
    }
    return /^(10|127)\./.test(host) ||
      /^192\.168\./.test(host) ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(host)
  } catch {
    return false
  }
}

function parseBody(raw: string | null): Record<string, unknown> | null {
  if (!raw) {
    return null
  }
  try {
    const parsed: unknown = JSON.parse(raw)
    return typeof parsed === 'object' && parsed !== null
      ? (parsed as Record<string, unknown>)
      : null
  } catch {
    return null
  }
}

async function json(route: Route, body: unknown, status = 200) {
  await route.fulfill({
    status,
    contentType: 'application/json; charset=utf-8',
    body: JSON.stringify(body),
  })
}
