import { describe, expect, it, vi } from 'vitest'
import {
  activateProfile,
  deleteProfile,
  fetchModelCatalog,
  listProfiles,
  mapModelCatalog,
  mapProfileList,
  saveProfile,
  testConnection,
} from './profiles'
import { HttpStatusError, type Fetcher } from './status'

const sampleList = {
  profiles: [
    {
      id: 'p-1',
      name: '主力',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      model: 'deepseek-chat',
      maskedApiKey: 'sk-***abcd',
      hasApiKey: true,
      active: false,
      configured: true,
    },
    {
      id: 'p-2',
      name: '本地',
      providerId: 'ollama',
      endpoint: 'http://192.168.1.10:11434/v1',
      model: 'qwen2.5:7b',
      maskedApiKey: null,
      hasApiKey: false,
      active: false,
      configured: false,
    },
  ],
  activeProfileId: 'p-1',
}

const sampleCatalog = {
  models: ['deepseek-chat', 'deepseek-reasoner'],
  cached: true,
  stale: false,
  fetchedAtMillis: 1_700_000_000_000,
  manualInput: false,
  code: null,
  message: null,
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('mapProfileList', () => {
  it('以 activeProfileId 判定生效档案并补齐空掩码', () => {
    const mapped = mapProfileList(sampleList)
    expect(mapped.activeProfileId).toBe('p-1')
    expect(mapped.profiles).toHaveLength(2)
    expect(mapped.profiles[0]).toMatchObject({
      id: 'p-1',
      active: true,
      maskedApiKey: 'sk-***abcd',
      configured: true,
    })
    expect(mapped.profiles[1]).toMatchObject({
      id: 'p-2',
      active: false,
      maskedApiKey: '',
      hasApiKey: false,
    })
  })
})

describe('档案接口', () => {
  it('列表请求同源并携带 Cookie', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleList))
    await expect(listProfiles(fetcher)).resolves.toEqual(sampleList)
    expect(fetcher).toHaveBeenCalledWith(
      '/api/profiles',
      expect.objectContaining({
        credentials: 'same-origin',
        headers: expect.objectContaining({ Accept: 'application/json' }),
      }),
    )
  })

  it('新建档案使用 POST 并发送写入体', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleList))
    await saveProfile(
      {
        name: '新档案',
        providerId: 'deepseek',
        endpoint: 'https://api.deepseek.com',
        apiKey: 'sk-new',
        model: 'deepseek-chat',
      },
      fetcher,
    )
    const [path, init] = fetcher.mock.calls[0]
    expect(path).toBe('/api/profiles')
    expect(init).toMatchObject({
      method: 'POST',
      credentials: 'same-origin',
      headers: expect.objectContaining({ 'Content-Type': 'application/json' }),
    })
    expect(JSON.parse(String(init?.body))).toEqual({
      name: '新档案',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: 'sk-new',
      model: 'deepseek-chat',
    })
  })

  it('更新档案使用 PUT 并编码档案 ID', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleList))
    await saveProfile(
      {
        id: 'p 1',
        name: '改过的档案',
        providerId: null,
        endpoint: 'https://api.deepseek.com',
        apiKey: '',
        model: 'deepseek-chat',
      },
      fetcher,
    )
    const [path, init] = fetcher.mock.calls[0]
    expect(path).toBe('/api/profiles/p%201')
    expect(init).toMatchObject({ method: 'PUT' })
  })

  it('激活和删除使用对应路径与方法', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleList))
    await activateProfile('p-1', fetcher)
    await deleteProfile('p-1', fetcher)
    expect(fetcher.mock.calls[0][0]).toBe('/api/profiles/p-1/activate')
    expect(fetcher.mock.calls[0][1]).toMatchObject({ method: 'POST' })
    expect(fetcher.mock.calls[1][0]).toBe('/api/profiles/p-1')
    expect(fetcher.mock.calls[1][1]).toMatchObject({ method: 'DELETE' })
  })
})

describe('档案接口错误映射', () => {
  it('401 提示重新扫码', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse({ error: '未认证' }, 401))
    await expect(listProfiles(fetcher)).rejects.toMatchObject({
      name: 'HttpStatusError',
      status: 401,
      message: '未认证或会话已过期，请重新扫码',
    })
  })

  it('403 提示局域网或来源限制', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse({ error: '禁止' }, 403))
    await expect(listProfiles(fetcher)).rejects.toMatchObject({
      status: 403,
      message: expect.stringContaining('局域网'),
    })
  })

  it('429 提示频率限制', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse({ error: '限流' }, 429))
    await expect(listProfiles(fetcher)).rejects.toMatchObject({
      status: 429,
      message: expect.stringContaining('过于频繁'),
    })
  })

  it('400 优先展示服务端错误文案', async () => {
    const fetcher = vi.fn<Fetcher>(async () =>
      jsonResponse({ error: '更换端点主机或端口时必须重新填写 API Key' }, 400),
    )
    await expect(saveProfile({ name: '', providerId: null, endpoint: '', apiKey: '', model: '' }, fetcher)).rejects.toMatchObject({
      status: 400,
      message: '更换端点主机或端口时必须重新填写 API Key',
    })
  })

  it('网络异常转换为可读错误', async () => {
    const fetcher = vi.fn<Fetcher>(async () => {
      throw new TypeError('Failed to fetch')
    })
    const error = await listProfiles(fetcher).catch((cause: unknown) => cause)
    expect(error).toBeInstanceOf(HttpStatusError)
    expect(error).toMatchObject({
      status: 0,
      message: '无法连接电视，请检查网络后重试',
    })
  })

  it('响应不是 JSON 时给出可读错误', async () => {
    const fetcher = vi.fn<Fetcher>(async () => new Response('<html>error</html>', { status: 200 }))
    await expect(listProfiles(fetcher)).rejects.toMatchObject({
      message: '配置响应格式错误',
    })
  })
})

describe('模型目录接口', () => {
  it('发送临时端点和 Key，不启用缓存刷新时 refresh 为 false', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleCatalog))
    const mapped = await fetchModelCatalog(
      {
        profileId: null,
        providerId: 'deepseek',
        endpoint: 'https://api.deepseek.com',
        apiKey: 'sk-test',
        refresh: false,
      },
      fetcher,
    )
    const [path, init] = fetcher.mock.calls[0]
    expect(path).toBe('/api/models')
    expect(init).toMatchObject({ method: 'POST' })
    expect(JSON.parse(String(init?.body))).toEqual({
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: 'sk-test',
      refresh: false,
    })
    expect(mapped).toEqual({
      models: ['deepseek-chat', 'deepseek-reasoner'],
      cached: true,
      stale: false,
      fetchedAtMillis: 1_700_000_000_000,
      manualInput: false,
      code: null,
      message: '',
    })
  })

  it('使用已保存档案时发送 profileId 和 refresh', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleCatalog))
    await fetchModelCatalog(
      {
        profileId: 'p-1',
        providerId: 'deepseek',
        endpoint: '',
        apiKey: '',
        refresh: true,
      },
      fetcher,
    )
    expect(JSON.parse(String(fetcher.mock.calls[0][1]?.body))).toEqual({
      profileId: 'p-1',
      providerId: 'deepseek',
      endpoint: '',
      apiKey: '',
      refresh: true,
    })
  })

  it('上游失败仍返回 HTTP 200 时按 manualInput 映射', () => {
    const mapped = mapModelCatalog({
      models: ['old-model'],
      cached: true,
      stale: true,
      fetchedAtMillis: 1,
      manualInput: true,
      code: 'NETWORK',
      message: '模型目录网络请求失败',
    })
    expect(mapped).toMatchObject({
      models: ['old-model'],
      stale: true,
      manualInput: true,
      code: 'NETWORK',
      message: '模型目录网络请求失败',
    })
  })

  it('缺失字段使用安全默认值', () => {
    expect(mapModelCatalog({})).toEqual({
      models: [],
      cached: false,
      stale: false,
      fetchedAtMillis: 0,
      manualInput: false,
      code: null,
      message: '',
    })
  })

  it('模型目录 401 也按明确文案抛出', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse({ error: '未认证' }, 401))
    await expect(
      fetchModelCatalog(
        { providerId: null, endpoint: 'https://api.deepseek.com', apiKey: 'sk-test' },
        fetcher,
      ),
    ).rejects.toMatchObject({ status: 401 })
  })
})

describe('连接测试', () => {
  it('拉取到模型时返回成功', async () => {
    const fetcher = vi.fn<Fetcher>(async () => jsonResponse(sampleCatalog))
    await expect(
      testConnection(
        { providerId: 'deepseek', endpoint: 'https://api.deepseek.com', apiKey: 'sk-test' },
        fetcher,
      ),
    ).resolves.toEqual({ success: true, message: '连接成功，已获取 2 个模型' })
  })

  it('需要手动输入时返回失败原因', async () => {
    const fetcher = vi.fn<Fetcher>(async () =>
      jsonResponse({
        models: [],
        manualInput: true,
        code: 'MANUAL_INPUT_REQUIRED',
        message: '智谱未提供模型列表接口，请手动输入模型名',
      }),
    )
    await expect(
      testConnection(
        { providerId: 'zhipu', endpoint: 'https://open.bigmodel.cn/api/paas/v4', apiKey: 'sk-test' },
        fetcher,
      ),
    ).resolves.toEqual({
      success: false,
      message: '智谱未提供模型列表接口，请手动输入模型名',
    })
  })
})
