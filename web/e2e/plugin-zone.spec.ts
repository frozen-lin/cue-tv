import { expect, test, type Page } from '@playwright/test'
import { installFakeServer } from './fake-server'

async function openControl(page: Page) {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
}

test('激活插件时展示插件区块与能力徽标', async ({ page }) => {
  const server = await installFakeServer(page)
  await openControl(page)

  const zone = page.locator('section').filter({ has: page.getByRole('heading', { name: '影视仓' }) }).first()
  await expect(zone.getByRole('heading', { name: '影视仓' })).toBeVisible()
  const badges = zone.locator('ul li')
  await expect(badges).toHaveCount(4)
  await expect(badges.filter({ hasText: '换源' })).toBeVisible()

  await expect(
    server.requests.some(
      (request) => request.method === 'GET' && request.path === '/api/plugin',
    ),
  ).toBe(true)
})

test('未激活插件时插件区块整体不出现，通用层仍可用', async ({ page }) => {
  await installFakeServer(page, {
    pluginResponse: () => ({ active: false, plugin: null }),
  })
  await openControl(page)

  await expect(page.getByRole('heading', { name: '影视仓' })).toHaveCount(0)
  await expect(page.getByLabel('对电视说')).toBeVisible()

  await page.getByLabel('对电视说').fill('回到主页')
  await expect(page.getByLabel('对电视说')).toHaveValue('回到主页')
})

test('接口未部署时按未激活处理，不阻塞设备页', async ({ page }) => {
  await installFakeServer(page, { pluginStatus: 404 })

  await openControl(page)
  await expect(page.getByRole('heading', { name: '影视仓' })).toHaveCount(0)

  await page.getByRole('button', { name: '设备', exact: true }).click()
  await expect(page.getByRole('heading', { name: '设备' })).toBeVisible()
})

test('未知能力不会让插件区块报错', async ({ page }) => {
  await installFakeServer(page, {
    pluginResponse: () => ({
      active: true,
      plugin: {
        id: 'tvbox',
        displayName: '影视仓',
        icon: 'unknown-icon',
        capabilities: ['search', 'brandNewCapability'],
      },
    }),
  })
  await openControl(page)

  await expect(page.getByRole('heading', { name: '影视仓' })).toBeVisible()
  await expect(page.getByText('brandNewCapability')).toHaveCount(0)
})
