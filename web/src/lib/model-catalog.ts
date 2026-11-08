import type {
  ConnectionTestResult,
  ModelCatalogInput,
  ModelCatalogResult,
} from '../api/types'
import {
  endpointAuthority,
  isLocalEndpoint,
  isPublicHttpEndpoint,
  isValidEndpoint,
} from './models'

export interface ModelCatalogPlanInput {
  profileId: string | null
  savedEndpoint: string | null
  providerId: string | null
  endpoint: string
  apiKey: string
  refresh: boolean
}

export interface ModelCatalogPlan {
  request: ModelCatalogInput | null
  /** 非空时说明为什么不能发起请求，界面直接展示该文案。 */
  blockedReason: string
}

/**
 * 决定模型目录请求使用已保存档案还是临时端点和 Key。
 *
 * 只有端点完全未变化且 Key 留空时才让服务端使用已保存档案；
 * 端点路径变化后旧 Key 不能再随请求发往新地址，必须重新填写。
 */
export function planModelCatalogRequest(input: ModelCatalogPlanInput): ModelCatalogPlan {
  const endpoint = input.endpoint.trim()
  const apiKey = input.apiKey.trim()
  if (!isValidEndpoint(endpoint)) {
    return { request: null, blockedReason: '请输入合法的端点地址' }
  }
  if (isPublicHttpEndpoint(endpoint)) {
    return {
      request: null,
      blockedReason: '公网端点必须使用 https://，HTTP 仅允许局域网或本机地址',
    }
  }

  const savedEndpoint = input.savedEndpoint?.trim() ?? ''
  const sameEndpoint = savedEndpoint !== '' && savedEndpoint === endpoint
  if (input.profileId && !apiKey && sameEndpoint) {
    return {
      request: {
        profileId: input.profileId,
        providerId: input.providerId,
        endpoint: '',
        apiKey: '',
        refresh: input.refresh,
      },
      blockedReason: '',
    }
  }

  if (!apiKey && !isLocalEndpoint(endpoint)) {
    const sameAuthority =
      savedEndpoint !== '' &&
      endpointAuthority(savedEndpoint) === endpointAuthority(endpoint)
    if (input.profileId && sameAuthority) {
      return {
        request: null,
        blockedReason: '端点路径已修改，请重新填写 API Key 后拉取模型',
      }
    }
    return { request: null, blockedReason: '请先填写 API Key' }
  }

  return {
    request: {
      profileId: null,
      providerId: input.providerId,
      endpoint,
      apiKey,
      refresh: input.refresh,
    },
    blockedReason: '',
  }
}

/** 把服务端模型目录错误码转换为可读提示；stale 表示同时保留了过期缓存。 */
export function friendlyModelCatalogMessage(
  code: string | null,
  message: string,
  stale: boolean,
): string {
  const base = modelCatalogErrorText(code, message)
  if (!base) {
    return ''
  }
  return stale ? `拉取失败，已显示上次缓存：${base}` : base
}

function modelCatalogErrorText(code: string | null, message: string): string {
  switch (code) {
    case 'UNAUTHORIZED':
      return 'API Key 认证失败，请检查后重试'
    case 'TIMEOUT':
      return '拉取模型超时，请检查网络或端点'
    case 'NETWORK':
      return '无法连接端点，请检查地址和网络'
    case 'MANUAL_INPUT_REQUIRED':
      return message.trim() || '该厂商不提供模型列表，请手动填写模型'
    case 'EMPTY_CATALOG':
      return message.trim() || '模型目录为空，请手动填写模型'
    case 'TOO_LARGE':
      return message.trim() || '模型目录过大，请手动填写模型'
    case 'BAD_RESPONSE':
      return message.trim() || '模型目录响应异常，请手动填写模型'
    default:
      return message.trim()
  }
}

/** 连接测试复用模型目录接口，不额外引入服务端协议。 */
export function connectionResultFromCatalog(
  result: ModelCatalogResult,
): ConnectionTestResult {
  if (!result.manualInput && result.models.length > 0) {
    return {
      success: true,
      message: `连接成功，已获取 ${result.models.length} 个模型`,
    }
  }
  return {
    success: false,
    message: friendlyModelCatalogMessage(result.code, result.message, false) || '连接测试失败',
  }
}
