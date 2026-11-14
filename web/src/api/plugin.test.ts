import { describe, expect, it } from 'vitest'
import {
  fetchPluginStatus,
  normalizePluginStatus,
  type PluginStatusDto,
} from './plugin'
import { HttpStatusError } from './status'

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const ACTIVE_BODY: PluginStatusDto = {
  active: true,
  plugin: {
    id: 'tvbox',
    displayName: '影视仓',
    icon: 'tv',
    capabilities: ['search', 'playback', 'switchSource', 'launchApp'],
  },
}

describe('normalizePluginStatus', () => {
  it('保留插件身份与能力声明', () => {
    const status = normalizePluginStatus(ACTIVE_BODY)
    expect(status.active).toBe(true)
    expect(status.plugin).toMatchObject({
      id: 'tvbox',
      displayName: '影视仓',
      icon: 'tv',
    })
    expect(status.capabilities).toEqual([
      'search',
      'playback',
      'switchSource',
      'launchApp',
    ])
  })

  it('未激活时退化为空插件', () => {
    expect(normalizePluginStatus({ active: false, plugin: null })).toEqual({
      active: false,
      plugin: null,
      capabilities: [],
    })
  })

  it('忽略未知能力而不是报错，保证新增能力不改前端', () => {
    const status = normalizePluginStatus({
      active: true,
      plugin: { id: 'tvbox', displayName: '影视仓', icon: 'tv', capabilities: [
        'search',
        'someFutureCapability',
        'playback',
      ] },
    })
    expect(status.capabilities).toEqual(['search', 'playback'])
  })

  it('字段缺失或类型不符时不抛异常', () => {
    expect(normalizePluginStatus(null)).toEqual({
      active: false,
      plugin: null,
      capabilities: [],
    })
    expect(normalizePluginStatus({ active: true, plugin: 'nope' })).toEqual({
      active: false,
      plugin: null,
      capabilities: [],
    })
    expect(
      normalizePluginStatus({ active: true, plugin: { capabilities: 'nope' } }),
    ).toEqual({
      active: false,
      plugin: null,
      capabilities: [],
    })
  })
})

describe('fetchPluginStatus', () => {
  it('读取激活插件', async () => {
    const fetcher = async () => jsonResponse(ACTIVE_BODY)
    await expect(fetchPluginStatus(fetcher)).resolves.toMatchObject({
      active: true,
      plugin: { displayName: '影视仓' },
    })
  })

  it('接口尚未部署（404）时按未激活处理，通用层不受影响', async () => {
    const fetcher = async () => jsonResponse({ error: '未模拟的接口' }, 404)
    await expect(fetchPluginStatus(fetcher)).resolves.toEqual({
      active: false,
      plugin: null,
      capabilities: [],
    })
  })

  it('认证失败仍然抛出，不静默吞掉', async () => {
    const fetcher = async () => jsonResponse({ error: '未认证或会话已过期' }, 401)
    await expect(fetchPluginStatus(fetcher)).rejects.toBeInstanceOf(HttpStatusError)
  })

  it('网络异常转换为可读提示', async () => {
    const fetcher = async () => {
      throw new TypeError('Failed to fetch')
    }
    await expect(fetchPluginStatus(fetcher)).rejects.toThrow('无法连接电视，请检查网络后重试')
  })

  it('响应不是 JSON 时报告格式错误', async () => {
    const fetcher = async () =>
      new Response('<html>not json</html>', { status: 200 })
    await expect(fetchPluginStatus(fetcher)).rejects.toThrow('插件状态响应格式错误')
  })
})
