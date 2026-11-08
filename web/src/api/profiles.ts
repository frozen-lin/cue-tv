import type {
  ConnectionTestResult,
  LlmProfile,
  ModelCatalogInput,
  ModelCatalogResult,
  ProfileDraft,
} from './types'
import { classifyHttpError } from '../lib/protocol'
import { connectionResultFromCatalog } from '../lib/model-catalog'
import { HttpStatusError, type Fetcher } from './status'

/** 服务端档案摘要，不包含 API Key 明文。 */
export interface ProfileSummaryDto {
  id: string
  name: string
  providerId?: string | null
  endpoint: string
  model: string
  maskedApiKey?: string | null
  hasApiKey?: boolean
  active?: boolean
  configured?: boolean
}

export interface ProfileListDto {
  profiles?: ProfileSummaryDto[]
  activeProfileId?: string | null
}

export interface ModelCatalogResponseDto {
  models?: string[]
  cached?: boolean
  stale?: boolean
  fetchedAtMillis?: number
  manualInput?: boolean
  code?: string | null
  message?: string | null
}

export interface MappedProfileList {
  profiles: LlmProfile[]
  activeProfileId: string | null
}

interface RequestOptions {
  method?: string
  body?: unknown
}

/**
 * 统一请求封装：同源 Cookie、JSON 请求体、认证/权限/限流错误映射。
 * 网络异常和响应格式错误都转换为可读的中文提示。
 */
async function requestJson<T>(
  fetcher: Fetcher,
  path: string,
  options: RequestOptions = {},
): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  let body: string | undefined
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.body)
  }

  let response: Response
  try {
    response = await fetcher(path, {
      method: options.method ?? 'GET',
      credentials: 'same-origin',
      headers,
      body,
    })
  } catch {
    throw new HttpStatusError('无法连接电视，请检查网络后重试', 0)
  }

  if (!response.ok) {
    const text = await response.text().catch(() => '')
    throw new HttpStatusError(classifyHttpError(response.status, text), response.status)
  }

  try {
    return (await response.json()) as T
  } catch {
    throw new HttpStatusError('配置响应格式错误', response.status)
  }
}

/** 服务端摘要映射为界面模型；activeProfileId 是生效档案的唯一来源。 */
export function mapProfileList(dto: ProfileListDto | null | undefined): MappedProfileList {
  const activeProfileId = dto?.activeProfileId ?? null
  const rawProfiles = Array.isArray(dto?.profiles) ? dto.profiles : []
  const profiles = rawProfiles.map((profile) => ({
    id: profile.id,
    name: profile.name,
    providerId: profile.providerId ?? null,
    endpoint: profile.endpoint ?? '',
    model: profile.model ?? '',
    maskedApiKey: profile.maskedApiKey ?? '',
    hasApiKey: Boolean(profile.hasApiKey),
    active:
      activeProfileId !== null ? profile.id === activeProfileId : Boolean(profile.active),
    configured: Boolean(profile.configured),
  }))
  return { profiles, activeProfileId }
}

export async function listProfiles(fetcher: Fetcher = fetch): Promise<ProfileListDto> {
  return requestJson<ProfileListDto>(fetcher, '/api/profiles')
}

/** 创建使用 POST，更新使用 PUT；服务端保存后会立即激活该档案。 */
export async function saveProfile(
  draft: ProfileDraft,
  fetcher: Fetcher = fetch,
): Promise<ProfileListDto> {
  const body = {
    name: draft.name,
    providerId: draft.providerId,
    endpoint: draft.endpoint,
    apiKey: draft.apiKey,
    model: draft.model,
  }
  if (draft.id) {
    return requestJson<ProfileListDto>(
      fetcher,
      `/api/profiles/${encodeURIComponent(draft.id)}`,
      { method: 'PUT', body },
    )
  }
  return requestJson<ProfileListDto>(fetcher, '/api/profiles', { method: 'POST', body })
}

export async function activateProfile(
  id: string,
  fetcher: Fetcher = fetch,
): Promise<ProfileListDto> {
  return requestJson<ProfileListDto>(
    fetcher,
    `/api/profiles/${encodeURIComponent(id)}/activate`,
    { method: 'POST' },
  )
}

export async function deleteProfile(
  id: string,
  fetcher: Fetcher = fetch,
): Promise<ProfileListDto> {
  return requestJson<ProfileListDto>(fetcher, `/api/profiles/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

export function mapModelCatalog(
  dto: ModelCatalogResponseDto | null | undefined,
): ModelCatalogResult {
  const source = dto ?? {}
  return {
    models: Array.isArray(source.models)
      ? source.models.filter(
          (model): model is string => typeof model === 'string' && model.trim().length > 0,
        )
      : [],
    cached: Boolean(source.cached),
    stale: Boolean(source.stale),
    fetchedAtMillis:
      typeof source.fetchedAtMillis === 'number' && Number.isFinite(source.fetchedAtMillis)
        ? source.fetchedAtMillis
        : 0,
    manualInput: Boolean(source.manualInput),
    code: typeof source.code === 'string' ? source.code : null,
    message: typeof source.message === 'string' ? source.message : '',
  }
}

/**
 * 拉取模型目录。
 *
 * 上游失败时服务端仍返回 HTTP 200，调用方必须根据 manualInput/code/message
 * 决定是否回退手输，不能只看状态码。
 */
export async function fetchModelCatalog(
  input: ModelCatalogInput,
  fetcher: Fetcher = fetch,
): Promise<ModelCatalogResult> {
  const body: Record<string, unknown> = {
    providerId: input.providerId,
    endpoint: input.endpoint,
    apiKey: input.apiKey,
    refresh: Boolean(input.refresh),
  }
  if (input.profileId) {
    body.profileId = input.profileId
  }
  if (input.workspaceId) {
    body.workspaceId = input.workspaceId
  }
  const dto = await requestJson<ModelCatalogResponseDto>(fetcher, '/api/models', {
    method: 'POST',
    body,
  })
  return mapModelCatalog(dto)
}

/** 连接测试复用模型目录接口，强制刷新以避开缓存。 */
export async function testConnection(
  input: ModelCatalogInput,
  fetcher: Fetcher = fetch,
): Promise<ConnectionTestResult> {
  const result = await fetchModelCatalog({ ...input, refresh: true }, fetcher)
  return connectionResultFromCatalog(result)
}
