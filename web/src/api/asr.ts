import type { AsrConfig, AsrDraft } from './types'
import { requestJson } from './http'
import { type Fetcher } from './status'

/** 服务端 ASR 配置摘要，不包含密钥明文。 */
export interface AsrConfigDto {
  provider: string
  hasSecretId?: boolean
  hasSecretKey?: boolean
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
  return requestJson<AsrConfigDto>(fetcher, '/api/asr', {
    responseError: '语音识别配置响应格式错误',
  })
}

/** 密钥只写不读；服务端保存后只返回脱敏状态。 */
export async function saveAsrConfig(
  draft: AsrDraft,
  fetcher: Fetcher = fetch,
): Promise<AsrConfigDto> {
  return requestJson<AsrConfigDto>(fetcher, '/api/asr', {
    method: 'PUT',
    responseError: '语音识别配置响应格式错误',
    body: {
      provider: draft.provider,
      secretId: draft.secretId.trim(),
      secretKey: draft.secretKey.trim(),
    },
  })
}
