/**
 * 原生手机壳桥。
 *
 * Cue App 的 WebView 通过 addJavascriptInterface 暴露 window.CuePhone；
 * 浏览器里这个对象不存在，网页行为保持不变。它的用途只有一个：会话失效时
 * 把用户带回原生配对面板，避免页面提示「请重新扫码」却没有任何入口。
 */

export const NATIVE_SHELL_BRIDGE_NAME = 'CuePhone'

export interface NativeShellBridge {
  showPairing?: () => void
}

/** 可注入宿主，便于单测；默认取真实 window（非浏览器环境为空对象）。 */
export type NativeShellHost = {
  [NATIVE_SHELL_BRIDGE_NAME]?: NativeShellBridge
}

function defaultHost(): Partial<NativeShellHost> {
  return typeof window === 'undefined' ? {} : (window as Partial<NativeShellHost>)
}

/** 当前页面是否运行在原生手机壳中。 */
export function findNativeShell(host: Partial<NativeShellHost> = defaultHost()): NativeShellBridge | null {
  const bridge = host[NATIVE_SHELL_BRIDGE_NAME]
  if (!bridge || typeof bridge.showPairing !== 'function') {
    return null
  }
  return bridge
}

/** 请求原生壳显示配对面板；非原生环境返回 false。 */
export function requestNativePairing(host: Partial<NativeShellHost> = defaultHost()): boolean {
  const shell = findNativeShell(host)
  if (!shell) {
    return false
  }
  shell.showPairing?.()
  return true
}
