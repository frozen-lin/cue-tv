/**
 * 供原生手机 App 注入语音识别结果的桥。
 *
 * 原生 App 的 WebView 通过 evaluateJavascript 调用 window.cueSetInput(text)，
 * 这里把它转成自定义事件交给控制页输入框，避免与具体组件实例耦合。
 * 未安装 App 时该函数不会被调用，网页行为不变。
 */

export const SET_INPUT_EVENT = 'ohmytv:set-input'

/** 桥接所需的宿主能力，浏览器里就是 window。 */
export interface VoiceBridgeHost {
  cueSetInput?: (text: string) => void
  dispatchEvent: (event: Event) => boolean
}

export function installVoiceBridge(
  host: VoiceBridgeHost = window as unknown as VoiceBridgeHost,
): void {
  // 旧版网页只注册过旧钩子名时，这里补上新版钩子；已存在实现则不覆盖。
  if (typeof host.cueSetInput === 'function') {
    return
  }
  host.cueSetInput = (text: string) => {
    const value = typeof text === 'string' ? text.trim() : ''
    if (!value) {
      return
    }
    host.dispatchEvent(new CustomEvent<string>(SET_INPUT_EVENT, { detail: value }))
  }
}
