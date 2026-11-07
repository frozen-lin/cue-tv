#!/usr/bin/env bash
#
# Phase 0 可行性验证：检查电视连接、影视仓包名、UI 树、截图和中文输入前提。
# 只做只读检查和可选的启动/截图，不安装应用、不切换输入法、不修改系统设置。

set -uo pipefail

TV_IP=""
PORT="5555"
PACKAGE=""
LAUNCH="0"
OUTPUT="docs/phase0-findings.md"

usage() {
    echo "用法: $0 --ip <TV_IP> [--port 5555] [--package <pkg>] [--launch] [--output <file>]"
}

while [ $# -gt 0 ]; do
    case "$1" in
        --ip)
            TV_IP="${2:-}"
            shift 2
            ;;
        --port)
            PORT="${2:-5555}"
            shift 2
            ;;
        --package)
            PACKAGE="${2:-}"
            shift 2
            ;;
        --launch)
            LAUNCH="1"
            shift
            ;;
        --output)
            OUTPUT="${2:-docs/phase0-findings.md}"
            shift 2
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "未知参数: $1"
            usage
            exit 2
            ;;
    esac
done

mkdir -p "$(dirname "$OUTPUT")" docs/phase0-artifacts
: > "$OUTPUT"

log() {
    printf '%s\n' "$*" | tee -a "$OUTPUT"
}

section() {
    log ""
    log "## $*"
}

run_adb() {
    adb "$@" 2>&1 || true
}

show_cmd() {
    local title="$1"
    shift
    section "$title"
    log "命令: adb $*"
    local out
    out="$(run_adb "$@")"
    if [ -z "$out" ]; then
        log "(无输出)"
    else
        log "$out"
    fi
}

log "# Phase 0 验证记录"
log ""
log "生成时间: $(date '+%Y-%m-%d %H:%M:%S')"

if ! command -v adb >/dev/null 2>&1; then
    log "未找到 adb，请先安装 Android Platform Tools 并加入 PATH。"
    exit 1
fi

show_cmd "adb 版本" version

if [ -n "$TV_IP" ]; then
    show_cmd "连接电视" connect "$TV_IP:$PORT"
fi

sleep 1
state="$(run_adb get-state | tr -d '\r')"
section "设备状态"
log "adb get-state: $state"
if [ "$state" != "device" ]; then
    log ""
    log "设备未连接。请确认电视已开启网络 ADB，且与电脑在同一局域网。"
    exit 1
fi

show_cmd "系统版本" shell getprop ro.build.version.sdk
show_cmd "系统发布版本" shell getprop ro.build.version.release
show_cmd "屏幕分辨率" shell wm size
show_cmd "当前输入法" shell settings get secure default_input_method
show_cmd "第三方应用" shell pm list packages -3

packages="$(run_adb shell pm list packages -3)"
candidates="$(printf '%s\n' "$packages" | sed -n 's/^package://p' | grep -iE 'tvbox|himov|movie|video|cinema|ysc|yingshi' || true)"

section "影视仓候选包名"
if [ -z "$candidates" ]; then
    log "(未自动识别，请用 --package 指定，或手动检查上面的第三方应用列表)"
else
    log "$candidates"
fi

target_package="$PACKAGE"
if [ -z "$target_package" ]; then
    count="$(printf '%s\n' "$candidates" | sed '/^$/d' | wc -l | tr -d ' ')"
    if [ "$count" = "1" ]; then
        target_package="$(printf '%s\n' "$candidates" | sed '/^$/d' | head -n 1)"
        log ""
        log "自动选择唯一候选包名: $target_package"
    fi
fi

if [ -n "$target_package" ]; then
    section "包版本"
    log "命令: adb shell dumpsys package $target_package | grep -E 'versionName|versionCode'"
    run_adb shell dumpsys package "$target_package" | grep -E 'versionName|versionCode' | tee -a "$OUTPUT" || true
    show_cmd "启动 Activity" shell cmd package resolve-activity --brief "$target_package"
fi

if [ "$LAUNCH" = "1" ]; then
    if [ -z "$target_package" ]; then
        log ""
        log "未指定 --package，跳过启动。"
    else
        section "启动应用"
        run_adb shell monkey -p "$target_package" -c android.intent.category.LEANBACK_LAUNCHER 1 | tee -a "$OUTPUT"
        sleep 3
        show_cmd "UI 树" shell uiautomator dump /data/local/tmp/tvagent_ui.xml
        show_cmd "UI 树内容" shell cat /data/local/tmp/tvagent_ui.xml
        show_cmd "截图" shell screencap -p /data/local/tmp/tvagent_screen.png
        show_cmd "拉取截图" pull /data/local/tmp/tvagent_screen.png docs/phase0-artifacts/screen.png
    fi
fi

section "后续手动验证"
log "1. 用遥控器进入影视仓搜索页，确认搜索框可获得焦点。"
log "2. 在搜索框输入中文，验证无障碍 ACTION_SET_TEXT 或 ADBKeyboard："
log "   adb shell ime enable com.android.adbkeyboard/.AdbIME"
log "   adb shell ime set com.android.adbkeyboard/.AdbIME"
log "   adb shell am broadcast -a ADB_INPUT_B64 --es msg <Base64(UTF-8)>"
log "   完成后用 adb shell ime set <原输入法> 恢复。"
log "3. 手动完成一次搜索并起播，记录按键序列、失败弹窗和耗时。"
log "4. 检查播放时 uiautomator dump 是否为空、截图是否黑屏。"
log "5. 安装并激活 Shizuku 后，验证授权弹窗能否用遥控器操作。"

log ""
log "报告已写入 $OUTPUT"
