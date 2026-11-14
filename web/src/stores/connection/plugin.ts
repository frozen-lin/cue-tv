import { computed, ref } from 'vue'
import { fetchPluginStatus, type NormalizedPluginStatus } from '../../api/plugin'
import type { PluginCapability } from '../../api/types'
import { toast } from './state'

/** 插件区块只在有激活插件时出现；未激活不是「隐藏」，而是该区块不存在。 */
export const pluginStatus = ref<NormalizedPluginStatus>({
  active: false,
  plugin: null,
  capabilities: [],
})

export const pluginLoading = ref(false)
export const pluginError = ref('')

export const activePlugin = computed(() => (pluginStatus.value.active ? pluginStatus.value.plugin : null))

export const pluginCapabilities = computed<PluginCapability[]>(() => pluginStatus.value.capabilities)

let lastPluginError = ''

/**
 * 读取激活插件能力声明。
 *
 * 失败时清空插件状态：通用层不依赖插件，接口异常不能把设备控制与 Agent 任务一起拖垮。
 */
export async function refreshPluginStatus(): Promise<void> {
  pluginLoading.value = true
  pluginError.value = ''
  try {
    const status = await fetchPluginStatus()
    pluginStatus.value = status
    lastPluginError = ''
  } catch (cause) {
    pluginStatus.value = { active: false, plugin: null, capabilities: [] }
    const message = cause instanceof Error ? cause.message : '读取插件能力失败'
    pluginError.value = message
    // 与运行状态轮询一致：同一错误只提示一次，避免反复弹 toast。
    if (message !== lastPluginError) {
      toast.show(message)
    }
    lastPluginError = message
  } finally {
    pluginLoading.value = false
  }
}