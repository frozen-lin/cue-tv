import type { ProviderPreset } from '../api/types'

/**
 * 内置厂商预设。
 *
 * 这里是前端静态目录，不是 mock 接口；端点与推荐模型按 2026-11-08 核查结果维护。
 */
export const providerPresets: ProviderPreset[] = [
  {
    id: 'deepseek',
    name: 'DeepSeek',
    group: 'domestic',
    endpoint: 'https://api.deepseek.com',
    recommendedModel: 'deepseek-v4-pro',
    keyUrl: 'https://platform.deepseek.com/api_keys',
    local: false,
  },
  {
    id: 'dashscope',
    name: '阿里百炼',
    group: 'domestic',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    recommendedModel: 'qwen-plus',
    keyUrl: 'https://bailian.console.aliyun.com/',
    local: false,
  },
  {
    id: 'siliconflow',
    name: '硅基流动',
    group: 'domestic',
    endpoint: 'https://api.siliconflow.cn/v1',
    recommendedModel: 'deepseek-ai/DeepSeek-V3',
    keyUrl: 'https://cloud.siliconflow.cn/account/ak',
    local: false,
  },
  {
    id: 'zhipu',
    name: '智谱',
    group: 'domestic',
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    recommendedModel: 'glm-4-plus',
    keyUrl: 'https://open.bigmodel.cn/usercenter/apikeys',
    local: false,
  },
  {
    id: 'moonshot',
    name: 'Moonshot',
    group: 'domestic',
    endpoint: 'https://api.moonshot.cn/v1',
    recommendedModel: 'kimi-latest',
    keyUrl: 'https://platform.moonshot.cn/console/api-keys',
    local: false,
  },
  {
    id: 'minimax',
    name: 'MiniMax',
    group: 'domestic',
    endpoint: 'https://api.minimax.cn/v1',
    recommendedModel: 'MiniMax-M3.1-Flash',
    keyUrl: 'https://platform.minimax.cn/',
    local: false,
  },
  {
    id: 'ark',
    name: '火山方舟',
    group: 'domestic',
    endpoint: 'https://ark.cn-beijing.volces.com/api/v3',
    recommendedModel: 'doubao-seed-2-1-pro-260915',
    keyUrl: 'https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey',
    local: false,
  },
  {
    id: 'ollama',
    name: 'Ollama',
    group: 'local',
    endpoint: 'http://192.168.1.10:11434/v1',
    recommendedModel: 'qwen2.5:7b',
    local: true,
  },
  {
    id: 'lmstudio',
    name: 'LM Studio',
    group: 'local',
    endpoint: 'http://192.168.1.10:1234/v1',
    recommendedModel: 'qwen2.5-7b-instruct',
    local: true,
  },
  {
    id: 'vllm',
    name: 'vLLM',
    group: 'local',
    endpoint: 'http://192.168.1.10:8000/v1',
    recommendedModel: 'Qwen/Qwen2.5-7B-Instruct',
    local: true,
  },
  {
    id: 'custom',
    name: '自定义端点',
    group: 'custom',
    endpoint: '',
    recommendedModel: '',
    local: false,
  },
]

export function presetById(id: string | null): ProviderPreset | null {
  return providerPresets.find((preset) => preset.id === id) ?? null
}
