import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { ProfileListDto } from '../api/profiles'

const api = vi.hoisted(() => ({
  listProfiles: vi.fn(),
  saveProfile: vi.fn(),
  activateProfile: vi.fn(),
  deleteProfile: vi.fn(),
}))

vi.mock('../api/profiles', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/profiles')>()
  return {
    ...actual,
    listProfiles: api.listProfiles,
    saveProfile: api.saveProfile,
    activateProfile: api.activateProfile,
    deleteProfile: api.deleteProfile,
  }
})

const active = {
  id: 'p-1',
  name: '主力',
  providerId: 'deepseek',
  endpoint: 'https://api.deepseek.com',
  model: 'deepseek-chat',
  maskedApiKey: 'sk-***abcd',
  hasApiKey: true,
  active: true,
  configured: true,
}

const other = {
  ...active,
  id: 'p-2',
  name: '备用',
  active: false,
}

const list: ProfileListDto = {
  profiles: [active, other],
  activeProfileId: 'p-1',
}

async function createStore() {
  vi.resetModules()
  const { useProfiles } = await import('./profiles')
  return useProfiles()
}

beforeEach(() => {
  api.listProfiles.mockReset()
  api.saveProfile.mockReset()
  api.activateProfile.mockReset()
  api.deleteProfile.mockReset()
})

describe('配置档案仓库', () => {
  it('读取失败时保留已有列表', async () => {
    const store = await createStore()
    api.listProfiles.mockResolvedValueOnce(list)
    await store.load()
    expect(store.profiles.value).toHaveLength(2)

    api.listProfiles.mockRejectedValueOnce(new Error('未认证或会话已过期，请重新扫码'))
    await store.load(true)

    expect(store.profiles.value).toHaveLength(2)
    expect(store.error.value).toBe('未认证或会话已过期，请重新扫码')
  })

  it('更新保存时优先按档案 ID 返回结果', async () => {
    const store = await createStore()
    api.listProfiles.mockResolvedValueOnce(list)
    await store.load()

    const updated = { ...active, name: '改过的档案', model: 'deepseek-reasoner' }
    api.saveProfile.mockResolvedValueOnce({
      profiles: [other, updated],
      activeProfileId: 'p-2',
    })

    const saved = await store.save({
      id: 'p-1',
      name: '改过的档案',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: '',
      model: 'deepseek-reasoner',
    })

    expect(saved.id).toBe('p-1')
    expect(saved.name).toBe('改过的档案')
  })

  it('新建保存时回退到服务端返回的生效档案', async () => {
    const store = await createStore()
    api.listProfiles.mockResolvedValueOnce(list)
    await store.load()

    const created = { ...active, id: 'p-3', name: '新档案' }
    api.saveProfile.mockResolvedValueOnce({
      profiles: [created, active, other],
      activeProfileId: 'p-3',
    })

    const saved = await store.save({
      name: '新档案',
      providerId: null,
      endpoint: 'https://api.example.com',
      apiKey: 'sk-new',
      model: 'model-x',
    })

    expect(saved.id).toBe('p-3')
    expect(saved.name).toBe('新档案')
  })

  it('保存成功但列表为空时用草稿兜底，不误报失败', async () => {
    const store = await createStore()
    api.saveProfile.mockResolvedValueOnce({ profiles: [], activeProfileId: null })

    const saved = await store.save({
      name: '新档案',
      providerId: null,
      endpoint: 'https://api.example.com',
      apiKey: 'sk-new',
      model: 'model-x',
    })

    expect(saved.name).toBe('新档案')
    expect(saved.active).toBe(true)
  })

  it('写操作失败时不清空已有列表', async () => {
    const store = await createStore()
    api.listProfiles.mockResolvedValueOnce(list)
    await store.load()

    api.activateProfile.mockRejectedValueOnce(new Error('请求过于频繁，请稍后再试'))
    await expect(store.activate('p-2')).rejects.toThrow('请求过于频繁')

    expect(store.profiles.value).toHaveLength(2)
    expect(store.activeProfile.value?.id).toBe('p-1')
  })
})
