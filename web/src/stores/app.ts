import { ref } from 'vue'
import type { TabId } from '../api/types'
import { useConnection } from './connection'

const activeTab = ref<TabId>('control')

/**
 * 页面级状态：Tab 切换 + 真实连接仓库。
 * 控制、设备、日志三个 Tab 共用同一个 WebSocket 连接。
 */
export function useApp() {
  const connection = useConnection()

  function setTab(tab: TabId) {
    activeTab.value = tab
  }

  return {
    activeTab,
    setTab,
    ...connection,
  }
}
