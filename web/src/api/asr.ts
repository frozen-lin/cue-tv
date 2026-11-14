import type { AsrConfig, AsrDraft } from './types'
import { classifyHttpError } from '../lib/protocol'
import { HttpStatusError, type Fetcher } from './status'

/** 服务端 ASR 配置摘要，不包含密钥明文。 */
export interface AsrConfigDto {
  provider: string
  hasSecretId?: boolean
  hasSecretKey?: boolean
}

interface RequestOptions {
  method?: string
  body?: unknown
}

/**
 * 统一请求封装：同源 Cookie、JSON 请求体、认证/权限/限流错误映射。
 * 与档案接口保持同一套口径，避免语音识别接口单独处理错误。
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
    throw new HttpStatusError('语音识别配置响应格式错误', response.status)
  }
}

/** 服务端摘要映射为界面模型；provider 缺省回落到腾讯云。 */
export function mapAsrConfig(dto: AsrConfigDto | null | undefined): AsrConfig {
  return {
    provider: dto?.provider?.trim() || 'tencent',
    hasSecretId: Boolean(dto?.hasSecretId),
    hasSecretKey: Boolean(dto?.hasSecretKey),
  }
}

export async function getAsrConfig(fetcher: Fetcher = fetch): Promise<AsrConfigDto> {
  return requestJson<AsrConfigDto>(fetcher, '/api/asr')
}

/** 密钥只写不读；服务端保存后只返回脱敏状态。 */
export async function saveAsrConfig(
  draft: AsrDraft,
  fetcher: Fetcher = fetch,
): Promise<AsrConfigDto> {
  return requestJson<AsrConfigDto>(fetcher, '/api/asr', {
    method: 'PUT',
    body: {
      provider: draft.provider,
      secretId: draft.secretId.trim(),
      secretKey: draft.secretKey.trim(),
    },
  })
}
