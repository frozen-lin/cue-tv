import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { AsrConfigDto } from '../api/asr'

const api = vi.hoisted(() => ({
  getAsrConfig: vi.fn(),
  saveAsrConfig: vi.fn(),
}))

vi.mock('../api/asr', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/asr')>()
  return {
    ...actual,
    getAsrConfig: api.getAsrConfig,
    saveAsrConfig: api.saveAsrConfig,
  }
})

const configured: AsrConfigDto = {
  provider: 'tencent',
  hasSecretId: true,
  hasSecretKey: true,
}

async function createStore() {
  vi.resetModules()
  const { useAsr } = await import('./asr')
  return useAsr()
}

beforeEach(() => {
  api.getAsrConfig.mockReset()
  api.saveAsrConfig.mockReset()
})

describe('语音识别配置仓库', () => {
  it('读取后保存脱敏状态', async () => {
    const store = await createStore()
    api.getAsrConfig.mockResolvedValueOnce(configured)

    await store.load()

    expect(store.config.value).toEqual({
      provider: 'tencent',
      hasSecretId: true,
      hasSecretKey: true,
    })
    expect(store.error.value).toBe('')
  })

  it('重复读取会短路，强制刷新才再请求', async () => {
    const store = await createStore()
    api.getAsrConfig.mockResolvedValue(configured)

    await store.load()
    await store.load()

    expect(api.getAsrConfig).toHaveBeenCalledTimes(1)

    api.getAsrConfig.mockResolvedValueOnce({ provider: 'tencent', hasSecretId: true, hasSecretKey: false })
    await store.load(true)

    expect(api.getAsrConfig).toHaveBeenCalledTimes(2)
    expect(store.config.value.hasSecretKey).toBe(false)
  })

  it('读取失败时保留已有状态并记录错误', async () => {
    const store = await createStore()
    api.getAsrConfig.mockResolvedValueOnce(configured)
    await store.load()

    api.getAsrConfig.mockRejectedValueOnce(new Error('未认证或会话已过期，请重新扫码'))
    await store.load(true)

    expect(store.config.value.hasSecretId).toBe(true)
    expect(store.error.value).toBe('未认证或会话已过期，请重新扫码')
  })

  it('保存后以服务端返回的状态为准', async () => {
    const store = await createStore()
    api.saveAsrConfig.mockResolvedValueOnce(configured)

    await store.save({ provider: 'tencent', secretId: 'id-value', secretKey: 'key-value' })

    expect(api.saveAsrConfig).toHaveBeenCalledWith({
      provider: 'tencent',
      secretId: 'id-value',
      secretKey: 'key-value',
    })
    expect(store.config.value).toEqual({
      provider: 'tencent',
      hasSecretId: true,
      hasSecretKey: true,
    })
  })

  it('保存失败时抛出错误，由界面提示', async () => {
    const store = await createStore()
    api.saveAsrConfig.mockRejectedValueOnce(new Error('保存失败，请重试'))

    await expect(
      store.save({ provider: 'tencent', secretId: 'id', secretKey: 'key' }),
    ).rejects.toThrow('保存失败，请重试')
  })
})
