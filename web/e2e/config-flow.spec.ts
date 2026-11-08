import { expect, test } from '@playwright/test'

test('从厂商预设创建档案并启用', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()

  await page.getByRole('button', { name: '配置' }).click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await expect(page.getByRole('heading', { name: '选择厂商' })).toBeVisible()

  await page.getByRole('button', { name: /^DeepSeek api\.deepseek\.com/ }).click()
  await expect(page.getByRole('heading', { name: '新增档案' })).toBeVisible()

  await page.getByLabel('API Key').fill('sk-test-key-123456')

  const modelChip = page.getByRole('button', { name: /deepseek-v4-pro/ })
  await expect(modelChip).toBeVisible({ timeout: 8000 })
  await modelChip.click()

  await page.getByRole('button', { name: '保存并启用' }).click()
  await expect(page.getByText('已保存并启用')).toBeVisible()
  await expect(page.getByText('当前生效')).toBeVisible()
})

test('四个 Tab 可以切换', async ({ page }) => {
  await page.goto('/')

  await page.getByRole('button', { name: '设备' }).click()
  await expect(page.getByRole('heading', { name: '设备' })).toBeVisible()

  await page.getByRole('button', { name: '配置' }).click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()

  await page.getByRole('button', { name: '日志' }).click()
  await expect(page.getByRole('heading', { name: '消息记录' })).toBeVisible()

  await page.getByRole('button', { name: '控制' }).click()
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
})
