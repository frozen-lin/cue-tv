import type { AccessibilityEnableDto, RuntimeStatusDto } from './protocol'
import { classifyHttpError } from '../lib/protocol'

/** 带 HTTP 状态码的错误，便于界面区分认证、权限和频率限制。 */
export class HttpStatusError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'HttpStatusError'
    this.status = status
  }
}

export type Fetcher = (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>

/**
 * 读取设备运行时状态。所有请求同源并携带会话 Cookie。
 * 网络异常统一转换为可读提示，避免把浏览器的英文错误直接展示给用户。
 */
export async function fetchRuntimeStatus(fetcher: Fetcher = fetch): Promise<RuntimeStatusDto> {
  let response: Response
  try {
    response = await fetcher('/api/status', {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    })
  } catch {
    throw new HttpStatusError('无法连接电视，请检查网络后重试', 0)
  }
  if (!response.ok) {
    const body = await response.text().catch(() => '')
    throw new HttpStatusError(classifyHttpError(response.status, body), response.status)
  }
  try {
    return (await response.json()) as RuntimeStatusDto
  } catch {
    throw new HttpStatusError('设备状态响应格式错误', response.status)
  }
}

/**
 * 请求电视启用无障碍服务。
 *
 * 服务端优先直接写安全设置，未授权时回退 Shizuku；失败时仍返回 200，
 * 具体原因在 message 中，便于界面直接展示。
 */
export async function enableAccessibility(
  fetcher: Fetcher = fetch,
): Promise<AccessibilityEnableDto> {
  let response: Response
  try {
    response = await fetcher('/api/accessibility/enable', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    })
  } catch {
    throw new HttpStatusError('无法连接电视，请检查网络后重试', 0)
  }
  if (!response.ok) {
    const body = await response.text().catch(() => '')
    throw new HttpStatusError(classifyHttpError(response.status, body), response.status)
  }
  try {
    return (await response.json()) as AccessibilityEnableDto
  } catch {
    throw new HttpStatusError('无障碍启用响应格式错误', response.status)
  }
}
