import { expect, test, type Page } from '@playwright/test'
import { installFakeServer } from './fake-server'

async function openConfig(page: Page) {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  await page.getByRole('button', { name: '配置' }).click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()
}

test('从已安装应用中选择默认应用并保存', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  const select = page.getByLabel('默认播放应用')
  await expect(select).toHaveValue('tvbox')
  await expect(select.locator('option')).toHaveText(['影视仓', '银河奇异果'])
  await expect(page.getByText('仅列出已安装且具备确定性起播编排的应用')).toBeVisible()

  await select.selectOption('qigua')
  await page.getByRole('button', { name: '保存默认应用' }).click()

  await expect(page.getByText('已保存默认应用')).toBeVisible()
  await expect(select).toHaveValue('qigua')
  expect(server.defaultAppId()).toBe('qigua')
  const saved = server.requests.find(
    (request) =>
      request.method === 'PUT' && request.path === '/api/plugin/default-app',
  )
  expect(saved?.body).toEqual({ pluginId: 'qigua' })

  await page.getByRole('button', { name: '控制', exact: true }).click()
  await expect(page.getByText('当前默认应用：银河奇异果')).toBeVisible()
})

test('默认应用未安装时显示警告并仍可改选', async ({ page }) => {
  await installFakeServer(page, {
    defaultAppId: 'qigua',
    defaultAppWarning: '所选默认应用未安装，已暂时使用其他已安装应用。',
    pluginResponse: () => ({
      active: true,
      plugin: { id: 'tvbox', displayName: '影视仓', icon: 'tv', capabilities: [] },
    }),
  })
  await openConfig(page)

  await expect(page.getByText('所选默认应用未安装，已暂时使用其他已安装应用。')).toBeVisible()
  await page.getByLabel('默认播放应用').selectOption('tvbox')
  await expect(page.getByRole('button', { name: '保存默认应用' })).toBeEnabled()
})

test('保存默认应用失败时显示明确错误', async ({ page }) => {
  const server = await installFakeServer(page, {
    defaultAppSaveStatus: 401,
    defaultAppSaveError: '未认证或会话已过期，请重新扫码',
  })
  await openConfig(page)

  await page.getByLabel('默认播放应用').selectOption('qigua')
  await page.getByRole('button', { name: '保存默认应用' }).click()

  const section = page.locator('section').filter({ has: page.getByLabel('默认播放应用') })
  await expect(section.getByText('未认证或会话已过期，请重新扫码')).toBeVisible()
  expect(server.defaultAppId()).toBe('tvbox')
})
