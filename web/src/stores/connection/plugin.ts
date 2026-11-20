import { computed, ref } from 'vue'
import {
  fetchPluginStatus,
  filterExposedFeatures,
  launchPlugin,
  saveDefaultApp as saveDefaultAppRequest,
  type NormalizedPluginStatus,
} from '../../api/plugin'
import type { PluginCapability } from '../../api/types'
import {
  searchError,
  searchKeyword,
  searchResults,
  searchSummary,
  searching,
  toast,
} from './state'

function emptyStatus(): NormalizedPluginStatus {
  return {
    active: false,
    plugin: null,
    capabilities: [],
    installedPlugins: [],
    allPlugins: [],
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

/** 全量已注册插件；控制页图标列表的数据源，含未安装项。 */
export const allPlugins = computed(() => pluginStatus.value.allPlugins)

export const installedPlugins = computed(() => pluginStatus.value.installedPlugins)

export const defaultAppId = computed(() => pluginStatus.value.defaultAppId)

export const defaultAppWarning = computed(() => pluginStatus.value.defaultAppWarning)

export const candidateNotice = computed(() => pluginStatus.value.candidateNotice)

/** 当前展开的目标应用；null 表示只显示图标列表。 */
export const selectedPluginId = ref<string | null>(null)

export const selectedPlugin = computed(
  () => allPlugins.value.find((plugin) => plugin.id === selectedPluginId.value) ?? null,
)

export const selectedFeatures = computed(() =>
  filterExposedFeatures(selectedPlugin.value?.exposedFeatures ?? []),
)

/** 展开目标应用时清掉上一次搜索状态，避免结果串到别的面板。 */
export function selectPlugin(id: string): void {
  if (selectedPluginId.value !== id) {
    searchKeyword.value = ''
    searchResults.value = []
    searchSummary.value = ''
    searchError.value = ''
    searching.value = false
  }
  selectedPluginId.value = id
}

export function closePluginPanel(): void {
  selectedPluginId.value = null
}

/** 切换目标应用即改默认应用，与设置页共用同一份持久化状态。 */
export async function switchTargetApp(id: string): Promise<void> {
  await saveSelectedDefaultApp(id)
  await refreshPluginStatus()
  toast.show('已切换默认应用')
}

/** 按插件 id 启动应用；包名由电视端解析，网页不接触包名。 */
export async function launchTargetApp(id: string): Promise<void> {
  try {
    const result = await launchPlugin(id)
    toast.show(result.success ? '已启动应用' : result.message || '启动应用失败')
  } catch (cause) {
    toast.show(cause instanceof Error ? cause.message : '启动应用失败')
  }
}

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
