import { expect, test } from '@playwright/test'
import { installFakeServer } from './fake-server'

test('设备页收起诊断区，调试入口进入子页面并可返回', async ({ page }) => {
  await installFakeServer(page)
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()

  await page.getByRole('button', { name: '设备' }).click()
  await expect(page.getByRole('heading', { name: '设备' })).toBeVisible()

  // 原有区块仍在
  for (const name of ['运行状态', '无障碍服务', '手机 App', '控制通道', '遥控']) {
    await expect(page.getByRole('heading', { name })).toBeVisible()
  }

  // 诊断及其之后的信息已搬走
  await expect(page.getByRole('heading', { name: '诊断' })).toHaveCount(0)
  await expect(page.getByRole('heading', { name: '媒体状态' })).toHaveCount(0)
  await expect(page.getByRole('heading', { name: '截图' })).toHaveCount(0)
  await expect(page.getByRole('heading', { name: '界面节点' })).toHaveCount(0)

  // 进入调试
  await page.getByRole('button', { name: '进入调试' }).click()
  await expect(page.getByRole('heading', { name: '调试', level: 1 })).toBeVisible()
  for (const name of ['诊断', '媒体状态', '截图', '界面节点']) {
    await expect(page.getByRole('heading', { name })).toBeVisible()
  }

  // 返回设备页
  await page.getByLabel('返回').click()
  await expect(page.getByRole('heading', { name: '调试', level: 1 })).toHaveCount(0)
  await expect(page.getByRole('button', { name: '进入调试' })).toBeVisible()
})
