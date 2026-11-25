import type { DeviceCapabilitiesDto } from '../api/protocol'

/** 网页遥控按钮到设备按键名的映射。 */
export const KEY_ACTIONS: Record<string, string> = {
  up: 'DPAD_UP',
  down: 'DPAD_DOWN',
  left: 'DPAD_LEFT',
  right: 'DPAD_RIGHT',
  center: 'DPAD_CENTER',
  back: 'BACK',
  home: 'HOME',
}

/** 网页按钮到播放控制动作的映射。 */
export const PLAYBACK_ACTIONS: Record<string, string> = {
  playpause: 'play_pause',
  volup: 'volume_up',
  voldown: 'volume_down',
  fastforward: 'fast_forward',
}

/** 设备页与日志使用的中文动作名。 */
export const ACTION_LABELS: Record<string, string> = {
  up: '方向 上',
  down: '方向 下',
  left: '方向 左',
  right: '方向 右',
  center: '确认',
  back: '返回',
  home: '回到主页',
  playpause: '暂停 / 继续',
  volup: '音量加',
  voldown: '音量减',
  fastforward: '快进',
  launch: '启动目标应用',
  plugin_history: '打开历史记录',
  observe: '读取界面',
  screenshot: '截取电视画面',
  dump: '读取界面节点树',
  media: '读取媒体状态',
  status: '重新检测设备状态',
}

export const PLAYBACK_ACTION_LABELS: Record<string, string> = {
  play_pause: '暂停 / 继续',
  volume_up: '音量加',
  volume_down: '音量减',
  fast_forward: '快进',
  back: '返回',
}

/** 设备状态未到达前的保守能力集合。 */
export const EMPTY_CAPABILITIES: DeviceCapabilitiesDto = {
  observe: false,
  tap: false,
  setText: false,
  pressKey: false,
  launchApp: false,
  screenshot: false,
  mediaState: false,
  dumpUi: false,
  swipe: false,
}
