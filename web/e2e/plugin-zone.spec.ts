import { expect, test, type Page } from '@playwright/test'
import { installFakeServer } from './fake-server'

async function openControl(page: Page) {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
}

function zone(page: Page) {
  return page
    .locator('section')
    .filter({ has: page.getByRole('heading', { name: '目标应用' }) })
    .first()
}

const TVBOX = {
  id: 'tvbox',
  displayName: '影视仓',
  icon: 'tv',
  capabilities: ['search', 'playback', 'switchSource', 'launchApp', 'history'],
  exposedFeatures: ['search', 'play', 'launch', 'history'],
  installed: true,
  playable: true,
}

const MGTV = {
  id: 'mgtv',
  displayName: '芒果TV',
  icon: 'tv',
  capabilities: ['search', 'playback'],
  exposedFeatures: ['search'],
  installed: true,
  playable: true,
}

const KTCPP = {
  id: 'ktcp',
  displayName: '酷喵',
  icon: 'tv',
  capabilities: [],
  exposedFeatures: [],
  installed: false,
  playable: false,
}

test('图标列表展示全量目标应用并标记安装状态', async ({ page }) => {
  const server = await installFakeServer(page, {
    allPlugins: [TVBOX, MGTV, KTCPP],
  })
  await openControl(page)

  const section = zone(page)
  await expect(section.getByRole('button', { name: '查看影视仓' })).toBeVisible()
  await expect(section.getByRole('button', { name: '查看芒果TV' })).toBeVisible()
  await expect(section.getByRole('button', { name: '查看酷喵' })).toContainText('未安装')
  await expect(section.getByText('当前默认应用：影视仓')).toBeVisible()
  await expect(
    server.requests.some(
      (request) => request.method === 'GET' && request.path === '/api/plugin',
    ),
  ).toBe(true)
})

test('历史入口按后端暴露的功能显示', async ({ page }) => {
  await installFakeServer(page, { allPlugins: [TVBOX, MGTV] })
  await openControl(page)

  const section = zone(page)
  await section.getByRole('button', { name: '查看影视仓' }).click()
  await expect(section.getByRole('button', { name: '历史记录' })).toBeVisible()

  await section.getByRole('button', { name: '查看芒果TV' }).click()
  await expect(section.getByRole('button', { name: '历史记录' })).toHaveCount(0)
})
test('点击图标展开后端暴露的功能，点击其他区域收起', async ({ page }) => {
  await installFakeServer(page, { allPlugins: [TVBOX, KTCPP] })
  await openControl(page)

  const section = zone(page)
  const searchBox = section.getByRole('searchbox', { name: '在影视仓中搜索' })
  await expect(searchBox).toHaveCount(0)

  await section.getByRole('button', { name: '查看影视仓' }).click()
  await expect(searchBox).toBeVisible()
  await expect(section.getByRole('button', { name: '启动应用' })).toBeVisible()
  await expect(section.getByRole('button', { name: '播放第一个结果' })).toHaveCount(0)

  await section.getByRole('heading', { name: '目标应用' }).click()
  await expect(searchBox).toHaveCount(0)
})

test('未安装应用可看说明但不可设为默认', async ({ page }) => {
  await installFakeServer(page, { allPlugins: [TVBOX, KTCPP] })
  await openControl(page)

  const section = zone(page)
  await section.getByRole('button', { name: '查看酷喵' }).click()
  await expect(section.getByText('电视上还没有安装这个应用，无法在这里使用。')).toBeVisible()
  await expect(section.getByRole('button', { name: '设为默认应用' })).toHaveCount(0)
  await expect(section.getByRole('button', { name: '启动应用' })).toHaveCount(0)
})

test('切换目标应用即保存默认应用', async ({ page }) => {
  const server = await installFakeServer(page, {
    allPlugins: [TVBOX, MGTV],
    installedPlugins: [TVBOX, MGTV],
    defaultAppId: 'tvbox',
  })
  await openControl(page)

  const section = zone(page)
  await section.getByRole('button', { name: '查看芒果TV' }).click()
  await section.getByRole('button', { name: '设为默认应用' }).click()

  await expect
    .poll(() =>
      server.requests.some(
        (request) =>
          request.method === 'PUT' &&
          request.path === '/api/plugin/default-app' &&
          request.body?.pluginId === 'mgtv',
      ),
    )
    .toBe(true)
  await expect(section.getByText('当前默认应用：芒果TV')).toBeVisible()
})

test('接口未部署时图标列表不出现，通用层仍可用', async ({ page }) => {
  await installFakeServer(page, { pluginStatus: 404 })
  await openControl(page)

  await expect(page.getByRole('heading', { name: '目标应用' })).toHaveCount(0)
  await expect(page.getByLabel('对电视说')).toBeVisible()
})

test('未知能力不会让图标列表报错', async ({ page }) => {
  await installFakeServer(page, {
    allPlugins: [
      {
        ...TVBOX,
        icon: 'unknown-icon',
        capabilities: ['search', 'brandNewCapability'],
      },
    ],
  })
  await openControl(page)

  await expect(zone(page).getByRole('button', { name: '查看影视仓' })).toBeVisible()
  await expect(page.getByText('brandNewCapability')).toHaveCount(0)
})
