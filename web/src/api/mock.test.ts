import { beforeEach, describe, expect, it } from 'vitest'
import {
  activateProfile,
  deleteProfile,
  listProfiles,
  resetMockData,
  saveProfile,
} from './mock'

beforeEach(resetMockData)

describe('配置档案 mock 仓库', () => {
  it('保存后成为唯一生效档案', async () => {
    const saved = await saveProfile({
      name: '测试档案',
      providerId: 'deepseek',
      endpoint: 'https://api.deepseek.com',
      apiKey: 'sk-test-123456',
      model: 'deepseek-v4-pro',
    })
    const profiles = await listProfiles()
    expect(profiles.filter((profile) => profile.active)).toHaveLength(1)
    expect(profiles.find((profile) => profile.active)?.id).toBe(saved.id)
  })

  it('删除生效档案后自动切换第一份', async () => {
    const profiles = await listProfiles()
    const active = profiles.find((profile) => profile.active)
    expect(active).toBeDefined()
    await deleteProfile(active!.id)
    const next = await listProfiles()
    expect(next).toHaveLength(profiles.length - 1)
    expect(next.filter((profile) => profile.active)).toHaveLength(1)
  })

  it('切换档案只保留一个生效', async () => {
    const profiles = await listProfiles()
    const target = profiles.find((profile) => !profile.active)
    expect(target).toBeDefined()
    await activateProfile(target!.id)
    const next = await listProfiles()
    expect(next.filter((profile) => profile.active)).toHaveLength(1)
    expect(next.find((profile) => profile.active)?.id).toBe(target!.id)
  })
})
