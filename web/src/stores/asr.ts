import { ref } from 'vue'
import type { AsrConfig, AsrDraft } from '../api/types'
import * as api from '../api/asr'

const config = ref<AsrConfig>({
  provider: 'tencent',
  hasSecretId: false,
  hasSecretKey: false,
})
const loading = ref(false)
const loaded = ref(false)
const error = ref('')

function messageOf(cause: unknown, fallback: string): string {
  return cause instanceof Error ? cause.message : fallback
}

/**
 * 单份语音识别配置仓库。
 *
 * 密钥只写不读，仓库只保存服务端返回的脱敏状态；
 * 读取失败时保留已有状态，界面不会把已配置误显示为未配置。
 */
export function useAsr() {
  async function load(force = false) {
    if (loading.value || (loaded.value && !force)) {
      return
    }
    loading.value = true
    error.value = ''
    try {
      config.value = api.mapAsrConfig(await api.getAsrConfig())
      loaded.value = true
    } catch (cause) {
      error.value = messageOf(cause, '读取语音识别配置失败')
    } finally {
      loading.value = false
    }
  }

  async function save(draft: AsrDraft) {
    error.value = ''
    config.value = api.mapAsrConfig(await api.saveAsrConfig(draft))
    loaded.value = true
  }

  return {
    config,
    loading,
    loaded,
    error,
    load,
    save,
  }
}
