import { expect, test, type Page } from '@playwright/test'
import { installFakeServer, sampleProfile } from './fake-server'

async function openConfig(page: Page) {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  await page.getByRole('button', { name: '配置' }).click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()
}

test('从厂商预设创建档案并启用', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await expect(page.getByRole('heading', { name: '选择厂商' })).toBeVisible()

  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await expect(page.getByRole('heading', { name: '新增档案' })).toBeVisible()

  await page.getByLabel('API Key').fill('sk-e2e-test')

  const modelChip = page.getByRole('button', { name: /deepseek-v4-pro/ })
  await expect(modelChip).toBeVisible({ timeout: 8000 })
  await modelChip.click()

  await page.getByRole('button', { name: '保存并启用' }).click()
  await expect(page.getByText('已保存并启用')).toBeVisible()
  await expect(page.getByText('当前生效')).toBeVisible()

  expect(server.profiles()).toHaveLength(1)
  expect(server.profiles()[0]).toMatchObject({
    name: 'DeepSeek',
    endpoint: 'https://api.deepseek.com',
    model: 'deepseek-v4-pro',
  })
  const createRequest = server.requests.find(
    (request) => request.method === 'POST' && request.path === '/api/profiles',
  )
  expect(createRequest?.body).toMatchObject({
    providerId: 'deepseek',
    apiKey: 'sk-e2e-test',
  })
})

test('云端端点缺少 Key 时阻止保存', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(page.getByText('请填写 API Key')).toBeVisible()
  expect(
    server.requests.some(
      (request) => request.method === 'POST' && request.path === '/api/profiles',
    ),
  ).toBe(false)
})

test('本地端点允许空 Key 并自动拉取模型', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^Ollama/ }).click()
  await expect(page.getByRole('button', { name: /qwen2\.5:7b/ })).toBeVisible({
    timeout: 8000,
  })
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(page.getByText('当前生效')).toBeVisible()
  expect(server.profiles()).toHaveLength(1)
  expect(server.profiles()[0]).toMatchObject({
    endpoint: 'http://192.168.1.10:11434/v1',
    model: 'qwen2.5:7b',
  })
})

test('未保存离开时提示，可继续编辑或放弃', async ({ page }) => {
  await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('档案名').fill('临时档案')

  await page.getByRole('button', { name: '返回' }).click()
  const dialog = page.getByRole('alertdialog', { name: '放弃未保存的改动？' })
  await expect(dialog).toBeVisible()

  await dialog.getByRole('button', { name: '继续编辑' }).click()
  await expect(page.getByRole('heading', { name: '新增档案' })).toBeVisible()

  await page.getByRole('button', { name: '返回' }).click()
  await page
    .getByRole('alertdialog', { name: '放弃未保存的改动？' })
    .getByRole('button', { name: '放弃' })
    .click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()
})

test('删除生效档案前必须确认', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [sampleProfile()],
  })
  await openConfig(page)
  await expect(page.getByText('当前生效')).toBeVisible()

  await page.getByRole('button', { name: '编辑' }).click()
  await expect(page.getByRole('heading', { name: '编辑档案' })).toBeVisible()

  await page.getByRole('button', { name: '删除这份档案' }).click()
  const dialog = page.getByRole('alertdialog', { name: '删除配置档案' })
  await expect(dialog).toBeVisible()

  await dialog.getByRole('button', { name: '取消' }).click()
  await expect(page.getByRole('heading', { name: '编辑档案' })).toBeVisible()

  await page.getByRole('button', { name: '删除这份档案' }).click()
  await page
    .getByRole('alertdialog', { name: '删除配置档案' })
    .getByRole('button', { name: '删除' })
    .click()

  await expect(page.getByText('还没有配置档案')).toBeVisible()
  expect(server.profiles()).toHaveLength(0)
})

test('模型目录失败时回退手动输入', async ({ page }) => {
  await installFakeServer(page, {
    modelResponse: () => ({
      models: [],
      cached: false,
      stale: false,
      fetchedAtMillis: 0,
      manualInput: true,
      code: 'MANUAL_INPUT_REQUIRED',
      message: '智谱未提供模型列表接口，请手动输入模型名',
    }),
  })
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^智谱/ }).click()
  await page.getByLabel('API Key').fill('sk-e2e-test')

  await expect(
    page.getByText('智谱未提供模型列表接口，请手动输入模型名'),
  ).toBeVisible({ timeout: 8000 })
  await expect(page.getByLabel('模型名')).toBeVisible()
  await page.getByLabel('模型名').fill('glm-4-plus')
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(page.getByText('已保存并启用')).toBeVisible()
})

test('保存遇到 401 时提示并保留输入', async ({ page }) => {
  const server = await installFakeServer(page, {
    saveStatus: 401,
    saveError: '未认证或会话已过期，请重新扫码',
  })
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('API Key').fill('sk-e2e-test')
  await expect(page.getByRole('button', { name: /deepseek-v4-pro/ })).toBeVisible({
    timeout: 8000,
  })

  await page.getByRole('button', { name: '保存并启用' }).click()
  await expect(page.getByText('未认证或会话已过期，请重新扫码')).toBeVisible()
  await expect(page.getByLabel('API Key')).toHaveValue('sk-e2e-test')
  await expect(page.getByLabel('档案名')).toHaveValue('DeepSeek')
  expect(server.profiles()).toHaveLength(0)
})

test('端点主机变化后要求重新填写 Key', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [sampleProfile()],
  })
  await openConfig(page)

  await page.getByRole('button', { name: '编辑' }).click()
  await page.getByLabel('端点 base_url').fill('https://api.example.com')
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(
    page.getByText('更换端点主机后必须重新填写 API Key'),
  ).toBeVisible()
  expect(server.requests.some((request) => request.method === 'PUT')).toBe(false)
})

test('手动刷新模型时绕过缓存', async ({ page }) => {
  const server = await installFakeServer(page, {
    modelResponse: () => ({
      models: ['deepseek-v4-pro', 'deepseek-reasoner', 'qwen2.5:7b'],
      cached: true,
      stale: false,
      fetchedAtMillis: Date.now(),
      manualInput: false,
      code: null,
      message: null,
    }),
  })
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('API Key').fill('sk-e2e-test')

  await expect(page.getByText(/缓存 3 个模型/)).toBeVisible({ timeout: 8000 })
  await page.getByRole('button', { name: '刷新' }).click()

  await expect
    .poll(() => server.requests.filter((request) => request.path === '/api/models').length)
    .toBeGreaterThanOrEqual(2)
  const modelRequests = server.requests.filter(
    (request) => request.path === '/api/models',
  )
  expect(modelRequests[0].body).toMatchObject({ refresh: false })
  expect(modelRequests.at(-1)?.body).toMatchObject({ refresh: true })
})

test('编辑已有档案留空 Key 时沿用旧 Key', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [sampleProfile()],
  })
  await openConfig(page)

  await page.getByRole('button', { name: '编辑' }).click()
  await page.getByLabel('档案名').fill('DeepSeek 家用')
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(page.getByText('已保存并启用')).toBeVisible()
  const updateRequest = server.requests.find(
    (request) => request.method === 'PUT' && request.path === '/api/profiles/p-deepseek',
  )
  expect(updateRequest?.body).toMatchObject({ apiKey: '', name: 'DeepSeek 家用' })
  expect(server.profiles()[0]).toMatchObject({
    name: 'DeepSeek 家用',
    maskedApiKey: 'sk-***abcd',
    hasApiKey: true,
  })
})

test('编辑已有档案时用已保存 Key 拉取模型', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [sampleProfile()],
  })
  await openConfig(page)

  await page.getByRole('button', { name: '编辑' }).click()
  await expect(page.getByRole('button', { name: /deepseek-v4-pro/ })).toBeVisible({
    timeout: 8000,
  })

  const modelRequest = server.requests.find(
    (request) => request.path === '/api/models',
  )
  expect(modelRequest?.body).toMatchObject({
    profileId: 'p-deepseek',
    apiKey: '',
    refresh: false,
  })
})

test('点击其他档案切换生效', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [
      sampleProfile(),
      sampleProfile({
        id: 'p-local',
        name: '本地 Ollama',
        providerId: 'ollama',
        endpoint: 'http://192.168.1.10:11434/v1',
        model: 'qwen2.5:7b',
        maskedApiKey: '',
        hasApiKey: false,
        active: false,
        configured: false,
      }),
    ],
  })
  await openConfig(page)

  await page.getByRole('button', { name: /本地 Ollama/ }).click()
  await expect(page.getByText('已切换到「本地 Ollama」')).toBeVisible()
  expect(
    server.requests.some(
      (request) =>
        request.method === 'POST' && request.path === '/api/profiles/p-local/activate',
    ),
  ).toBe(true)
  expect(server.profiles().find((profile) => profile.active)?.id).toBe('p-local')
})

test('保存遇到 429 时提示并保留输入', async ({ page }) => {
  await installFakeServer(page, {
    saveStatus: 429,
    saveError: '请求过于频繁，请稍后再试',
  })
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('API Key').fill('sk-e2e-test')
  await expect(page.getByRole('button', { name: /deepseek-v4-pro/ })).toBeVisible({
    timeout: 8000,
  })

  await page.getByRole('button', { name: '保存并启用' }).click()
  await expect(page.getByText('请求过于频繁，请稍后再试')).toBeVisible()
  await expect(page.getByLabel('API Key')).toHaveValue('sk-e2e-test')
})

test('四个 Tab 可以切换', async ({ page }) => {
  await installFakeServer(page)
  await page.goto('/')

  const nav = page.getByRole('navigation', { name: '主导航' })
  const controlTab = nav.getByRole('button', { name: '控制', exact: true })
  const deviceTab = nav.getByRole('button', { name: '设备', exact: true })
  const configTab = nav.getByRole('button', { name: '配置', exact: true })
  const logTab = nav.getByRole('button', { name: '日志', exact: true })

  await expect(controlTab).toHaveAttribute('aria-current', 'page')

  await deviceTab.click()
  await expect(page.getByRole('heading', { name: '设备' })).toBeVisible()
  await expect(deviceTab).toHaveAttribute('aria-current', 'page')

  await configTab.click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()
  await expect(configTab).toHaveAttribute('aria-current', 'page')

  await logTab.click()
  await expect(page.getByRole('heading', { name: '消息记录' })).toBeVisible()
  await expect(logTab).toHaveAttribute('aria-current', 'page')

  await controlTab.click()
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  await expect(controlTab).toHaveAttribute('aria-current', 'page')
})

test('Tab 切换后保留控制页未提交的输入', async ({ page }) => {
  await installFakeServer(page)
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()

  const nav = page.getByRole('navigation', { name: '主导航' })
  await page.getByLabel('对电视说').fill('搜索庆余年并播放')
  await nav.getByRole('button', { name: '设备', exact: true }).click()
  await expect(page.getByRole('heading', { name: '设备' })).toBeVisible()

  await nav.getByRole('button', { name: '控制', exact: true }).click()
  await expect(page.getByLabel('对电视说')).toHaveValue('搜索庆余年并播放')
})

test('自定义端点创建档案', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^自定义端点/ }).click()
  await expect(page.getByLabel('端点 base_url')).toHaveValue('')

  await page.getByLabel('端点 base_url').fill('https://api.example.com/v1')
  await page.getByLabel('API Key').fill('sk-e2e-test')

  const modelChip = page.getByRole('button', { name: /deepseek-v4-pro/ })
  await expect(modelChip).toBeVisible({ timeout: 8000 })
  await modelChip.click()
  await page.getByRole('button', { name: '保存并启用' }).click()

  await expect(page.getByText('已保存并启用')).toBeVisible()
  expect(server.profiles()).toHaveLength(1)
  expect(server.profiles()[0]).toMatchObject({
    providerId: null,
    endpoint: 'https://api.example.com/v1',
    model: 'deepseek-v4-pro',
  })
  const createRequest = server.requests.find(
    (request) => request.method === 'POST' && request.path === '/api/profiles',
  )
  expect(createRequest?.body).toMatchObject({ providerId: null })
})

test('删除生效档案后自动切换到下一份', async ({ page }) => {
  const server = await installFakeServer(page, {
    profiles: [
      sampleProfile(),
      sampleProfile({
        id: 'p-local',
        name: '本地 Ollama',
        providerId: 'ollama',
        endpoint: 'http://192.168.1.10:11434/v1',
        model: 'qwen2.5:7b',
        maskedApiKey: '',
        hasApiKey: false,
        active: false,
        configured: false,
      }),
    ],
  })
  await openConfig(page)
  await expect(page.getByRole('heading', { name: 'DeepSeek 主力' })).toBeVisible()

  await page.getByRole('button', { name: '编辑' }).first().click()
  await page.getByRole('button', { name: '删除这份档案' }).click()
  await page
    .getByRole('alertdialog', { name: '删除配置档案' })
    .getByRole('button', { name: '删除' })
    .click()

  await expect(page.getByText('已删除「DeepSeek 主力」')).toBeVisible()
  await expect(page.getByRole('heading', { name: '本地 Ollama' })).toBeVisible()
  expect(server.profiles()).toHaveLength(1)
  expect(server.profiles()[0]).toMatchObject({ id: 'p-local', active: true })
})

test('未保存改动时刷新页面会触发浏览器确认', async ({ page }) => {
  await installFakeServer(page)
  await openConfig(page)

  await page.getByRole('button', { name: '新增档案' }).first().click()
  await page.getByRole('button', { name: /^DeepSeek/ }).click()
  await page.getByLabel('档案名').fill('临时档案')

  const dialogTypes: string[] = []
  page.on('dialog', async (dialog) => {
    dialogTypes.push(dialog.type())
    await dialog.accept()
  })

  // 接受浏览器确认后才会真正刷新，说明未保存改动被拦截过。
  await page.reload()
  await expect.poll(() => dialogTypes).toContain('beforeunload')

  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
})

test('保存语音识别密钥后显示已配置且刷新后保留', async ({ page }) => {
  const server = await installFakeServer(page)
  await openConfig(page)

  await expect(page.getByText('语音识别')).toBeVisible()
  await expect(page.getByText('未配置')).toBeVisible()

  await page.getByLabel('SecretId').fill('id-value')
  await page.getByLabel('SecretKey').fill('key-value')
  await page.getByRole('button', { name: '保存', exact: true }).click()

  await expect(page.getByText('已保存语音识别配置')).toBeVisible()
  await expect(page.getByText('已配置')).toBeVisible()
  expect(server.asr()).toMatchObject({ hasSecretId: true, hasSecretKey: true })

  const put = server.requests.find(
    (request) => request.method === 'PUT' && request.path === '/api/asr',
  )
  expect(put?.body).toMatchObject({
    provider: 'tencent',
    secretId: 'id-value',
    secretKey: 'key-value',
  })

  await page.reload()
  await expect(page.getByRole('heading', { name: '控制' })).toBeVisible()
  await page.getByRole('button', { name: '配置' }).click()
  await expect(page.getByRole('heading', { name: '模型配置' })).toBeVisible()
  await expect(page.getByText('已配置')).toBeVisible()
})
