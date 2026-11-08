import { test } from '@playwright/test'
import { installFakeServer, sampleProfile } from './fake-server'

const output = '../.taste-skill/prototype'

test('capture prototype screens', async ({ page }) => {
  await installFakeServer(page, { profiles: [sampleProfile()] })

  await page.goto('/')
  await page.screenshot({ path: `${output}/control.png`, fullPage: true })

  await page.getByRole('button', { name: '设备' }).click()
  await page.screenshot({ path: `${output}/device.png`, fullPage: true })

  await page.getByRole('button', { name: '配置' }).click()
  await page.getByText('当前生效').waitFor({ timeout: 5000 })
  await page.screenshot({ path: `${output}/config.png`, fullPage: true })

  await page.getByRole('button', { name: '日志' }).click()
  await page.screenshot({ path: `${output}/log.png`, fullPage: true })

  await page.getByRole('button', { name: '配置' }).click()
  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.screenshot({ path: `${output}/providers.png`, fullPage: true })

  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('API Key').fill('sk-e2e-test')
  await page.getByRole('button', { name: /deepseek-v4-pro/ }).waitFor({ timeout: 8000 })
  await page.screenshot({ path: `${output}/edit.png`, fullPage: true })
})
