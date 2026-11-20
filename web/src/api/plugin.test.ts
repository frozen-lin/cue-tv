import { describe, expect, it } from 'vitest'
import {
  filterExposedFeatures,
  launchPlugin,
  fetchPluginStatus,
  normalizePluginStatus,
  saveDefaultApp,
  type ActivePluginDto,
  type PluginStatusDto,
} from './plugin'
import { HttpStatusError } from './status'

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

const TVBOX: ActivePluginDto = {
  id: 'tvbox',
  displayName: '影视仓',
  icon: 'tv',
  capabilities: ['search', 'playback', 'switchSource', 'launchApp'],
  exposedFeatures: ['search', 'play', 'launch'],
  installed: true,
  playable: true,
}

const MGTV: ActivePluginDto = {
  id: 'mgtv',
  displayName: '芒果TV',
  icon: 'tv',
  capabilities: ['search', 'playback', 'launchApp'],
  exposedFeatures: ['search', 'launch'],
  installed: true,
  playable: false,
}

const ACTIVE_BODY: PluginStatusDto = {
  active: true,
  plugin: TVBOX,
  installedPlugins: [TVBOX, MGTV],
  allPlugins: [TVBOX, MGTV],
  defaultAppId: 'tvbox',
  defaultAppWarning: null,
  candidateNotice: '仅列出已安装且具备确定性起播编排的应用。',
}

const EMPTY = {
  active: false,
  plugin: null,
  capabilities: [],
  installedPlugins: [],
  allPlugins: [],
  defaultAppId: null,
  defaultAppWarning: null,
  candidateNotice: null,
}

describe('normalizePluginStatus', () => {
  it('保留插件身份、能力声明与已安装列表', () => {
    const status = normalizePluginStatus(ACTIVE_BODY)

    expect(status.active).toBe(true)
    expect(status.plugin).toMatchObject({ id: 'tvbox', displayName: '影视仓', icon: 'tv' })
    expect(status.capabilities).toEqual(['search', 'playback', 'switchSource', 'launchApp'])
    expect(status.installedPlugins.map((plugin) => plugin.id)).toEqual(['tvbox', 'mgtv'])
    expect(status.defaultAppId).toBe('tvbox')
    expect(status.defaultAppWarning).toBeNull()
    expect(status.candidateNotice).toContain('确定性起播编排')
  })

  it('保留全量插件及后端暴露的操作入口', () => {
    const status = normalizePluginStatus({
      ...ACTIVE_BODY,
      allPlugins: [
        TVBOX,
        { ...MGTV, exposedFeatures: ['search', 'futureFeature'], installed: false, playable: false },
      ],
    })

    expect(status.allPlugins).toHaveLength(2)
    expect(status.allPlugins[0].exposedFeatures).toEqual(['search', 'play', 'launch'])
    expect(status.allPlugins[1].installed).toBe(false)
    expect(status.allPlugins[1].playable).toBe(false)
    expect(filterExposedFeatures(status.allPlugins[1].exposedFeatures)).toEqual(['search'])
  })

  it('旧服务端缺少全量字段时回退到已安装列表', () => {
    const status = normalizePluginStatus({ ...ACTIVE_BODY, allPlugins: undefined })
    expect(status.allPlugins.map((plugin) => plugin.id)).toEqual(['tvbox', 'mgtv'])
  })

  it('默认应用未安装时保留警告与选择值', () => {
    const status = normalizePluginStatus({
      ...ACTIVE_BODY,
      defaultAppId: 'qigua',
      defaultAppWarning: '所选默认应用未安装，已暂时使用其他已安装应用。',
    })

    expect(status.defaultAppId).toBe('qigua')
    expect(status.defaultAppWarning).toContain('未安装')
  })

  it('未激活时退化为空插件', () => {
    expect(normalizePluginStatus({ active: false, plugin: null })).toEqual(EMPTY)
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
    expect(normalizePluginStatus(null)).toEqual(EMPTY)
    expect(normalizePluginStatus({ active: true, plugin: 'nope' })).toEqual(EMPTY)
    expect(
      normalizePluginStatus({ active: true, plugin: { capabilities: 'nope' } }),
    ).toEqual(EMPTY)
  })

  it('旧服务端缺少新字段时回退到当前插件', () => {
    const status = normalizePluginStatus({
      active: true,
      plugin: { id: 'tvbox', displayName: '影视仓', icon: 'tv', capabilities: [] },
    })

    expect(status.defaultAppId).toBe('tvbox')
    expect(status.installedPlugins).toEqual([])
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
    await expect(fetchPluginStatus(fetcher)).resolves.toEqual(EMPTY)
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

describe('saveDefaultApp', () => {
  it('以 PUT 提交插件 id 并按服务端状态归一化', async () => {
    let url = ''
    let init: RequestInit | undefined
    const fetcher = async (input: RequestInfo | URL, options?: RequestInit) => {
      url = String(input)
      init = options
      return jsonResponse({ ...ACTIVE_BODY, defaultAppId: 'mgtv' })
    }

    const status = await saveDefaultApp('mgtv', fetcher)

    expect(url).toBe('/api/plugin/default-app')
    expect(init?.method).toBe('PUT')
    expect(JSON.parse(String(init?.body))).toEqual({ pluginId: 'mgtv' })
    expect(status.defaultAppId).toBe('mgtv')
  })

  it('保存失败抛出可读错误', async () => {
    const fetcher = async () =>
      jsonResponse({ error: '未认证或会话已过期，请重新扫码' }, 401)

    await expect(saveDefaultApp('mgtv', fetcher)).rejects.toThrow('未认证或会话已过期')
  })


  it('按插件 id 请求启动，且不向接口发送包名', async () => {
    let url = ''
    let init: RequestInit | undefined
    const fetcher = async (input: RequestInfo | URL, options?: RequestInit) => {
      url = String(input)
      init = options
      return jsonResponse({ success: true, message: '' })
    }

    await expect(launchPlugin('tvbox', fetcher)).resolves.toMatchObject({ success: true })
    expect(url).toBe('/api/plugin/launch')
    expect(init?.method).toBe('POST')
    expect(JSON.parse(String(init?.body))).toEqual({ pluginId: 'tvbox' })
  })
})
