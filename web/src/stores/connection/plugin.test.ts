import { beforeEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({
  fetchPluginStatus: vi.fn(),
  saveDefaultApp: vi.fn(),
}))

vi.mock('./state', async (importOriginal) => {
  const actual = await importOriginal<typeof import('./state')>()
  return { ...actual, toast: { show: vi.fn() } }
})

vi.mock('../../api/plugin', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/plugin')>()
  return {
    ...actual,
    fetchPluginStatus: api.fetchPluginStatus,
    saveDefaultApp: api.saveDefaultApp,
  }
})

function status(defaultAppId: string) {
  return {
    active: true,
    plugin: { id: defaultAppId, displayName: defaultAppId, icon: 'tv', capabilities: [] },
    capabilities: [],
    installedPlugins: [
      { id: 'tvbox', displayName: '影视仓', icon: 'tv', capabilities: [] },
      { id: 'mgtv', displayName: '芒果TV', icon: 'tv', capabilities: [] },
    ],
    defaultAppId,
    defaultAppWarning: null,
    candidateNotice: null,
  }
}

async function createStore() {
  vi.resetModules()
  const store = await import('./plugin')
  return store
}

beforeEach(() => {
  api.fetchPluginStatus.mockReset()
  api.saveDefaultApp.mockReset()
})

describe('插件状态仓库', () => {
  it('保存默认应用后以服务端返回的状态为准', async () => {
    const store = await createStore()
    api.fetchPluginStatus.mockResolvedValueOnce(status('tvbox'))
    api.saveDefaultApp.mockResolvedValueOnce(status('mgtv'))

    await store.refreshPluginStatus()
    await store.saveSelectedDefaultApp('mgtv')

    expect(api.saveDefaultApp).toHaveBeenCalledWith('mgtv')
    expect(store.defaultAppId.value).toBe('mgtv')
    expect(store.activePlugin.value?.id).toBe('mgtv')
    expect(store.defaultAppError.value).toBe('')
  })

  it('保存失败时保留原选择并记录错误', async () => {
    const store = await createStore()
    api.fetchPluginStatus.mockResolvedValueOnce(status('tvbox'))
    api.saveDefaultApp.mockRejectedValueOnce(new Error('未认证或会话已过期'))

    await store.refreshPluginStatus()
    await expect(store.saveSelectedDefaultApp('mgtv')).rejects.toThrow('未认证或会话已过期')

    expect(store.defaultAppId.value).toBe('tvbox')
    expect(store.defaultAppError.value).toBe('未认证或会话已过期')
  })

  it('刷新时同步未安装警告', async () => {
    const store = await createStore()
    api.fetchPluginStatus.mockResolvedValueOnce({
      ...status('tvbox'),
      defaultAppWarning: '所选默认应用未安装，已暂时使用其他已安装应用。',
    })

    await store.refreshPluginStatus()

    expect(store.defaultAppWarning.value).toContain('未安装')
  })
})
