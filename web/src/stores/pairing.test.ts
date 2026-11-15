import { beforeEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({
  submitPairing: vi.fn(),
  clearPairing: vi.fn(),
}))

vi.mock('../api/pairingApi', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/pairingApi')>()
  return {
    ...actual,
    submitPairing: api.submitPairing,
    clearPairing: api.clearPairing,
  }
})

async function createStore() {
  vi.resetModules()
  const { usePairing } = await import('./pairing')
  return usePairing()
}

beforeEach(() => {
  api.submitPairing.mockReset()
  api.clearPairing.mockReset()
})

describe('扫码进入配对页', () => {
  it('带令牌时进入配对页并填入默认设备名', async () => {
    const store = await createStore()

    expect(store.openFromUrl('?pair=tok-1')).toBe(true)
    expect(store.active.value).toBe(true)
    expect(store.token.value).toBe('tok-1')
    expect(store.deviceName.value).toMatch(/^手机 \d+$/)
  })

  it('没有令牌时保持主界面', async () => {
    const store = await createStore()

    expect(store.openFromUrl('')).toBe(false)
    expect(store.active.value).toBe(false)
  })
})

describe('提交设备名', () => {
  it('成功后退出配对页并记下本机已配对', async () => {
    const store = await createStore()
    store.openFromUrl('?pair=tok-1')
    store.deviceName.value = ' 客厅手机 '
    api.submitPairing.mockResolvedValueOnce({
      deviceId: 'd-1',
      deviceName: '客厅手机',
      credential: 'cred-1',
    })

    const ok = await store.submit()

    expect(ok).toBe(true)
    expect(api.submitPairing).toHaveBeenCalledWith('tok-1', '客厅手机')
    expect(store.active.value).toBe(false)
    expect(store.error.value).toBe('')
  })

  it('设备名为空时不发请求并给出提示', async () => {
    const store = await createStore()
    store.openFromUrl('?pair=tok-1')
    store.deviceName.value = '   '

    const ok = await store.submit()

    expect(ok).toBe(false)
    expect(api.submitPairing).not.toHaveBeenCalled()
    expect(store.error.value).toBe('请先填写设备名')
    expect(store.active.value).toBe(true)
  })

  it('令牌失效时留在配对页并显示服务端提示', async () => {
    const store = await createStore()
    store.openFromUrl('?pair=tok-1')
    api.submitPairing.mockRejectedValueOnce(new Error('配对失败：令牌已被使用，请重新扫码'))

    const ok = await store.submit()

    expect(ok).toBe(false)
    expect(store.error.value).toBe('配对失败：令牌已被使用，请重新扫码')
    expect(store.active.value).toBe(true)
  })
})

describe('清除本机配对', () => {
  it('请求服务端清 Cookie 后回到配对页', async () => {
    const store = await createStore()
    api.clearPairing.mockResolvedValueOnce(undefined)

    await store.clearLocalPairing()

    expect(api.clearPairing).toHaveBeenCalledOnce()
    expect(store.active.value).toBe(true)
    expect(store.token.value).toBe('')
  })

  it('清除失败时留在原界面并抛出错误', async () => {
    const store = await createStore()
    api.clearPairing.mockRejectedValueOnce(new Error('仅允许在局域网内访问，或来源站点不被允许'))

    await expect(store.clearLocalPairing()).rejects.toThrow('仅允许在局域网内访问')

    expect(store.active.value).toBe(false)
  })
})
