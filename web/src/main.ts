import { createApp } from 'vue'
import '@fontsource-variable/inter'
import './style.css'
import App from './App.vue'
import { installVoiceBridge } from './lib/voiceBridge'

// 原生手机 App 的语音识别结果通过这个桥注入网页。
installVoiceBridge()

createApp(App).mount('#app')
