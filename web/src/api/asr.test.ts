import { describe, expect, it, vi } from 'vitest'
import { getAsrConfig, mapAsrConfig, saveAsrConfig } from './asr'
import { HttpStatusError, type Fetcher } from './status'

const configured = {
  provider: 'tencent',
  hasSecretId: true,
  hasSecretKey: true,
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('mapAsrConfig', () => {
  it('映射已配置状态', () => {
    expect(mapAsrConfig(configured)).toEqual({
      provider: 'tencent',
      hasSecretId: true,
      hasSecretKey: true,
    })
  })

  it('缺少字段时按未配置处理且 provider 回落腾讯云', () => {
    expect(mapAsrConfig(null)).toEqual({
      provider: 'tencent',
      hasSecretId: false,
      hasSecretKey: false,
    })
    expect(mapAsrConfig({ provider: '  ' })).toEqual({
      provider: 'tencent',
      hasSecretId: false,
      hasSecretKey: false,
    })
  })
})

describe('语音识别配置接口', () => {
  it('读取使用 GET 且同源携带 Cookie', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(configured))

    await expect(getAsrConfig(fetcher)).resolves.toEqual(configured)
    expect(fetcher).toHaveBeenCalledWith(
      '/api/asr',
      expect.objectContaining({
        method: 'GET',
        credentials: 'same-origin',
        headers: expect.objectContaining({ Accept: 'application/json' }),
      }),
    )
  })

  it('保存使用 PUT 并去除密钥首尾空白', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(configured))

    await saveAsrConfig(
      { provider: 'tencent', secretId: '  id-value  ', secretKey: '  key-value  ' },
      fetcher,
    )

    const [path, init] = fetcher.mock.calls[0]
    expect(path).toBe('/api/asr')
    expect(init).toMatchObject({
      method: 'PUT',
      credentials: 'same-origin',
      headers: expect.objectContaining({ 'Content-Type': 'application/json' }),
    })
    expect(JSON.parse(String(init?.body))).toEqual({
      provider: 'tencent',
      secretId: 'id-value',
      secretKey: 'key-value',
    })
  })

  it('未认证时抛出带状态码的错误', async () => {
    const fetcher = vi.fn<Fetcher>(
      async () => jsonResponse({ error: '未认证或会话已过期，请重新扫码' }, 401),
    )

    await expect(getAsrConfig(fetcher)).rejects.toMatchObject({
      message: '未认证或会话已过期，请重新扫码',
      status: 401,
    })
  })

  it('网络异常转换为可读提示', async () => {
    const fetcher = vi.fn<Fetcher>(async () => {
      throw new Error('offline')
    })

    await expect(
      saveAsrConfig({ provider: 'tencent', secretId: 'a', secretKey: 'b' }, fetcher),
    ).rejects.toThrowError(HttpStatusError)
  })
})
