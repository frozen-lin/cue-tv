package com.ohmytv.core.device

/**
 * 观测失败的稳定文案。
 *
 * 自绘界面（SurfaceView 一类）能成功 dump，但整棵树里没有任何可读节点；
 * 这既不是设备故障也不是动作失败，需要和真正的读取失败区分开。
 */
object UiObservationErrors {
    const val NO_ACCESSIBLE_NODES: String = "当前界面没有可读的 UI 节点"
}
