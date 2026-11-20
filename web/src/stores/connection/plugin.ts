import { computed, ref } from 'vue'
import {
  fetchPluginStatus,
  saveDefaultApp as saveDefaultAppRequest,
  type NormalizedPluginStatus,
} from '../../api/plugin'
import type { PluginCapability } from '../../api/types'
import { toast } from './state'

function emptyStatus(): NormalizedPluginStatus {
  return {
    active: false,
    plugin: null,
    capabilities: [],
    installedPlugins: [],
    defaultAppId: null,
    defaultAppWarning: null,
    candidateNotice: null,
  }
}

/** 插件区块只在有目标插件时出现；未激活不是「隐藏」，而是该区块不存在。 */
export const pluginStatus = ref<NormalizedPluginStatus>(emptyStatus())

export const pluginLoading = ref(false)
export const pluginError = ref('')
export const defaultAppSaving = ref(false)
export const defaultAppError = ref('')

export const activePlugin = computed(() => (pluginStatus.value.active ? pluginStatus.value.plugin : null))

export const pluginCapabilities = computed<PluginCapability[]>(() => pluginStatus.value.capabilities)

export const installedPlugins = computed(() => pluginStatus.value.installedPlugins)

export const defaultAppId = computed(() => pluginStatus.value.defaultAppId)

export const defaultAppWarning = computed(() => pluginStatus.value.defaultAppWarning)

export const candidateNotice = computed(() => pluginStatus.value.candidateNotice)

let lastPluginError = ''

/** 读取插件与默认应用状态；失败时清空插件状态，通用层不受影响。 */
export async function refreshPluginStatus(): Promise<void> {
  pluginLoading.value = true
  pluginError.value = ''
  try {
    pluginStatus.value = await fetchPluginStatus()
    lastPluginError = ''
  } catch (cause) {
    pluginStatus.value = emptyStatus()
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

/** 保存默认应用成功后直接采用服务端返回的最新状态。 */
export async function saveSelectedDefaultApp(pluginId: string): Promise<void> {
  defaultAppSaving.value = true
  defaultAppError.value = ''
  try {
    pluginStatus.value = await saveDefaultAppRequest(pluginId)
  } catch (cause) {
    const message = cause instanceof Error ? cause.message : '保存默认应用失败'
    defaultAppError.value = message
    toast.show(message)
    throw cause
  } finally {
    defaultAppSaving.value = false
  }
}
