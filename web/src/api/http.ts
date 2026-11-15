import { classifyHttpError } from '../lib/protocol'
import { HttpStatusError, type Fetcher } from './status'

export interface RequestOptions {
  method?: string
  body?: unknown
  /** 响应不是 JSON 时的提示；默认「配置响应格式错误」。 */
  responseError?: string
  /** 覆盖错误文案映射；配对接口的 403 表示二维码失效，语义与配置接口不同。 */
  errorMapper?: (status: number, body: string) => string
}

/**
 * 统一 JSON 请求封装：同源 Cookie、JSON 请求体、认证/权限/限流错误映射。
 * 网络异常和响应格式错误都转换为可读的中文提示。
 */
export async function requestJson<T>(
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
    const mapper = options.errorMapper ?? classifyHttpError
    throw new HttpStatusError(mapper(response.status, text), response.status)
  }

  try {
    return (await response.json()) as T
  } catch {
    throw new HttpStatusError(options.responseError ?? '配置响应格式错误', response.status)
  }
}
