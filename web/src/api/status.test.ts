import { describe, expect, it, vi } from 'vitest'
import { enableAccessibility, fetchRuntimeStatus, HttpStatusError } from './status'

const sample = {
  shizukuState: 'ready',
  accessibilityEnabled: true,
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

describe('fetchRuntimeStatus', () => {
  it('同源读取状态', async () => {
    const fetcher = vi.fn(async () => new Response(JSON.stringify(sample), { status: 200 }))
    await expect(fetchRuntimeStatus(fetcher)).resolves.toMatchObject({
      shizukuState: 'ready',
      tvIp: '192.168.1.23',
    })
    expect(fetcher).toHaveBeenCalledWith(
      '/api/status',
      expect.objectContaining({ credentials: 'same-origin' }),
    )
  })

  it('401 提示重新扫码', async () => {
    const fetcher = vi.fn(async () => new Response('{}', { status: 401 }))
    await expect(fetchRuntimeStatus(fetcher)).rejects.toMatchObject({
      name: 'HttpStatusError',
      status: 401,
      message: '未认证或会话已过期，请重新扫码',
    })
  })

  it('403 提示局域网或来源限制', async () => {
    const fetcher = vi.fn(async () => new Response('{}', { status: 403 }))
    await expect(fetchRuntimeStatus(fetcher)).rejects.toBeInstanceOf(HttpStatusError)
    await expect(fetchRuntimeStatus(fetcher)).rejects.toMatchObject({
      status: 403,
      message: expect.stringContaining('局域网'),
    })
  })

  it('429 提示频率限制', async () => {
    const fetcher = vi.fn(async () => new Response('{}', { status: 429 }))
    await expect(fetchRuntimeStatus(fetcher)).rejects.toMatchObject({
      status: 429,
      message: expect.stringContaining('过于频繁'),
    })
  })

  it('响应不是 JSON 时给出可读错误', async () => {
    const fetcher = vi.fn(async () => new Response('<html>error</html>', { status: 200 }))
    await expect(fetchRuntimeStatus(fetcher)).rejects.toMatchObject({
      message: '设备状态响应格式错误',
    })
  })

  it('网络异常转换为可读错误', async () => {
    const fetcher = vi.fn(async () => {
      throw new TypeError('Failed to fetch')
    })
    await expect(fetchRuntimeStatus(fetcher)).rejects.toMatchObject({
      message: '无法连接电视，请检查网络后重试',
    })
  })
})

describe('enableAccessibility', () => {
  it('POST 启用无障碍并返回结果', async () => {
    const fetcher = vi.fn(async () =>
      new Response(
        JSON.stringify({ success: true, method: 'direct', message: '已启用' }),
        { status: 200 },
      ),
    )
    await expect(enableAccessibility(fetcher)).resolves.toMatchObject({
      success: true,
      method: 'direct',
    })
    expect(fetcher).toHaveBeenCalledWith(
      '/api/accessibility/enable',
      expect.objectContaining({ method: 'POST', credentials: 'same-origin' }),
    )
  })

  it('失败时返回 success false 与提示', async () => {
    const fetcher = vi.fn(async () =>
      new Response(JSON.stringify({ success: false, message: '请授权' }), { status: 200 }),
    )
    await expect(enableAccessibility(fetcher)).resolves.toMatchObject({
      success: false,
      message: '请授权',
    })
  })

  it('503 提示服务不可用', async () => {
    const fetcher = vi.fn(async () => new Response('{}', { status: 503 }))
    await expect(enableAccessibility(fetcher)).rejects.toMatchObject({
      status: 503,
      message: '服务暂不可用，请稍后再试',
    })
  })

  it('网络异常转换为可读错误', async () => {
    const fetcher = vi.fn(async () => {
      throw new TypeError('Failed to fetch')
    })
    await expect(enableAccessibility(fetcher)).rejects.toMatchObject({
      message: '无法连接电视，请检查网络后重试',
    })
  })
})
