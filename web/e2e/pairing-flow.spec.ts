import { expect, test } from '@playwright/test'
import { installFakeServer } from './fake-server'

test('扫码后输入设备名完成配对', async ({ page }) => {
  const server = await installFakeServer(page)

  await page.goto('/?pair=tok-e2e')
  await expect(page.getByRole('heading', { name: '配对这台手机' })).toBeVisible()

  const nameInput = page.getByLabel('设备名')
  await expect(nameInput).toHaveValue('手机 1')
  await nameInput.fill('客厅手机')
  await page.getByRole('button', { name: '完成配对' }).click()

  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  expect(server.paired()).toMatchObject({ deviceName: '客厅手机' })
  const pairRequest = server.requests.find(
    (request) => request.method === 'POST' && request.path === '/api/pair',
  )
  expect(pairRequest?.body).toMatchObject({ token: 'tok-e2e', deviceName: '客厅手机' })
})

test('二维码令牌失效时留在配对页并提示重新扫码', async ({ page }) => {
  await installFakeServer(page, {
    pairStatus: 403,
    pairError: '配对失败：令牌已过期，请重新扫码',
  })

  await page.goto('/?pair=stale-token')
  await page.getByRole('button', { name: '完成配对' }).click()

  await expect(page.getByText('配对失败：令牌已过期，请重新扫码')).toBeVisible()
  await expect(page.getByRole('heading', { name: '配对这台手机' })).toBeVisible()
})

test('清除本机配对后回到配对页', async ({ page }) => {
  const server = await installFakeServer(page)

  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  await page.getByRole('button', { name: '设备' }).click()
  await page.getByRole('button', { name: '清除本机配对' }).click()

  await expect(page.getByText('本机配对已清除，请扫描电视上的二维码重新配对。')).toBeVisible()
  expect(
    server.requests.some(
      (request) => request.method === 'POST' && request.path === '/api/pair/clear',
    ),
  ).toBe(true)
  // 清除本机配对不请求电视端设备列表。
  expect(server.requests.some((request) => request.path.includes('/api/devices'))).toBe(false)
})
