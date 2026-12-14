package com.kingzcheung.xime.sticker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.kingzcheung.xime.util.FileLogger

/**
 * 图片表情 QQ 侧「自动选当前聊天 + 人工点发送」：
 *  1. 输入法把图片通过 ACTION_SEND 分享给 QQ 的 JumpActivity；
 *  2. QQ 弹「选择聊天」页，本服务严格定位带「当前聊天」标记的那一整行并点它（走 ACTION_CLICK 或按实时 bounds 的合成手势）；
 *  3. QQ 进入「发送给」确认页后，本服务**不再自动点 send_btn**，最终发送键交给人工。
 *
 * 只在分享发起后的时间窗口内工作，且只操作 com.tencent.mobileqq，不读聊天内容。
 *
 * 2026-12-09 第二轮修订（一加 PJZ110 / QQ 9.3.90 真机）：
 *  - 「当前聊天」定位由「contains」改成「strictly endsWith + 尺寸/形态/分组 + 唯一」的多重条件；
 *    避免误点顶部「最近转发」横向条里带同名徽标的窄 chip。
 *    条件：contentDescription（或 text）以中文/英文逗号 + "当前聊天" 结尾；宽度 ≥ 85% 屏宽；
 *          高度 ≥ 100px；className 含 Button 或节点 clickable/longClickable；
 *          位于"最近聊天"分组表头下方；候选必须恰好为 1，否则宁可不点、交人工。
 *  - **移除自动点 send_btn 逻辑**（此前一次误定位 + 自动点发送 → 误发消息）。
 *    选完当前聊天立即停止本服务的一切自动化，最终发送由用户手动点。
 *  - 保留：手势兜底、pendingStartAt 静态时间戳、自轮询、诊断日志。
 */
class StickerAutoSendService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var startedAt = 0L
    @Volatile private var chatChosen = false
    @Volatile private var running = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        FileLogger.i(TAG, "connected")
        // 若在连接之前分享就已发起，补开窗口。
        val pending = pendingStartAt.get()
        if (pending > 0L && System.currentTimeMillis() - pending <= WINDOW_MS) arm(pending)
    }

    override fun onDestroy() {
        instance = null
        stop()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != QQ_PKG) return
        val pending = pendingStartAt.get()
        if (pending <= 0L) return
        if (System.currentTimeMillis() - pending > WINDOW_MS) { stop(); return }
        if (!running) arm(pending)
    }

    override fun onInterrupt() {}

    /** 开启轮询循环，窗口起点用 shareAt（分享发起时刻）。 */
    private fun arm(shareAt: Long) {
        startedAt = shareAt
        chatChosen = false
        FileLogger.i(TAG, "arm shareAt=$shareAt")
        if (!running) {
            running = true
            main.removeCallbacks(stepRunnable)
            main.postDelayed(stepRunnable, 150)
        }
    }

    private fun stop() {
        running = false
        chatChosen = false
        startedAt = 0L
        main.removeCallbacks(stepRunnable)
    }

    private val stepRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (!withinWindow()) {
                FileLogger.i(TAG, "window expired, stop")
                stop()
                return
            }
            val finished = step()
            if (finished) {
                finish()
                return
            }
            main.postDelayed(this, 300)
        }
    }

    private fun withinWindow(): Boolean =
        startedAt > 0L && System.currentTimeMillis() - startedAt <= WINDOW_MS

    /** @return true 表示流程已完成（点完当前聊天就结束，绝不自动点发送）。 */
    private fun step(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != QQ_PKG) return false

        // 已经点过一次当前聊天 → 绝不再点任何东西（发送键交给人工）。
        if (chatChosen) return true

        // 严格定位「当前聊天」行；不确定就不点，交给人工从选择页操作。
        val current = findCurrentChat(root)
        if (current != null) {
            val ok = tapNode(current)
            chatChosen = true
            FileLogger.i(TAG, "stage=choose tap current chat ok=$ok desc=${current.contentDescription} bounds=${boundsOf(current)}; 停止自动化，最终发送交给人工")
            return true
        }
        // 没定位到唯一候选时，只 dump 一次结构样本便于版本适配排查。
        if (!dumpedOnce) {
            dumpedOnce = true
            FileLogger.i(TAG, "no unambiguous '当前聊天' row; sample=" + sampleNodes(root))
        }
        return false
    }

    private var dumpedOnce = false

    /**
     * 「当前聊天」严格定位（2026-12-09 修订）。全部条件同时成立才算候选：
     *  1. contentDescription（无则 text）**必须以中文/英文逗号 + "当前聊天" 结尾**。
     *     QQ 真实标记形如 "小吴吴，当前聊天"。这样排除：
     *       a) 独立的小徽标 "当前聊天"（没有前置名字+逗号）；
     *       b) 变体文案 "当前会话"/"正在聊天"；
     *       c) 只包含 "当前聊天" 但前后有其他无关文本的杂项节点。
     *  2. 必须是**整行宽度**：bounds.width() ≥ 0.85 * 屏幕宽度、height ≥ 100px。
     *     排除顶部「最近转发」横向条里的窄 chip（实测 width≈207/1440）。
     *  3. 必须是**可点击行形态**：className 含 "Button" 或节点自身 isClickable/isLongClickable。
     *     排除普通 TextView 徽标、ImageView 头像。
     *  4. 若「最近聊天」分组表头存在，候选必须**位于表头下方**（再兜一层，防「最近转发」里出现同名徽标）。
     *  5. 候选数量必须**恰好为 1**；否则宁可不点、交人工。
     */
    private fun findCurrentChat(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenW = resources.displayMetrics.widthPixels
        val minRowW = (screenW * 0.85f).toInt()
        val all = ArrayList<AccessibilityNodeInfo>()
        for (node in flatten(root)) {
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val txt = node.text?.toString().orEmpty().trim()
            val label = if (desc.isNotEmpty()) desc else txt
            if (!label.endsWith("，当前聊天") && !label.endsWith(",当前聊天")) continue
            val cls = node.className?.toString().orEmpty()
            if (!(cls.contains("Button") || node.isClickable || node.isLongClickable)) continue
            val r = Rect(); node.getBoundsInScreen(r)
            if (r.width() < minRowW || r.height() < 100) continue
            all.add(node)
        }
        if (all.isEmpty()) return null
        // 「最近聊天」分组表头下方 —— 若表头存在但候选全在表头之上（比如都落在「最近转发」条），直接放弃。
        val headerBottom = sectionHeaderBottom(root, "最近聊天")
        val finalists = if (headerBottom > 0) all.filter {
            val r = Rect(); it.getBoundsInScreen(r); r.top >= headerBottom
        } else all
        if (finalists.size != 1) {
            FileLogger.i(TAG, "当前聊天 候选 ambiguous: all=${all.size} finalists=${finalists.size}; 交人工")
            return null
        }
        return pickClickableAncestorOrSelf(finalists[0])
    }

    /**
     * 找节点自身或最多 6 层内的非全屏可点击祖先。找不到就返回原节点（tapNode 会用 gesture 兜底）。
     * 真机上「当前聊天」行 Button 自身 clickable=false、父链里只有全屏容器，会走到原节点 → gesture 打中心点。
     */
    private fun pickClickableAncestorOrSelf(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var p: AccessibilityNodeInfo? = node
        var clickable: AccessibilityNodeInfo? = null
        for (i in 0 until 6) {
            if (p == null) break
            if (p.isClickable && p.isEnabled && !isFullscreen(p)) clickable = p
            p = p.parent
        }
        return clickable ?: node
    }

    /** 「最近聊天」分组标题（FrameLayout，desc="最近聊天"）的下沿 y；不存在返回 0。 */
    private fun sectionHeaderBottom(root: AccessibilityNodeInfo, name: String): Int {
        for (node in flatten(root)) {
            val cd = node.contentDescription?.toString().orEmpty().trim()
            val tx = node.text?.toString().orEmpty().trim()
            if (cd != name && tx != name) continue
            val r = Rect(); node.getBoundsInScreen(r)
            if (r.height() in 20..300 && r.width() < resources.displayMetrics.widthPixels * 0.6f) return r.bottom
        }
        return 0
    }

    /** 先试 ACTION_CLICK；若节点不可点或点击返回 false，用 dispatchGesture 在中心合成一次点击。 */
    private fun tapNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        return gestureTap(node)
    }

    private fun gestureTap(node: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val x = r.exactCenterX()
        val y = r.exactCenterY()
        return try {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 80L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    FileLogger.i(TAG, "gesture completed at ($x,$y)")
                }

                override fun onCancelled(g: GestureDescription?) {
                    FileLogger.i(TAG, "gesture CANCELLED at ($x,$y)")
                }
            }, null)
        } catch (e: Throwable) {
            FileLogger.e(TAG, "gestureTap error: ${e.message}")
            false
        }
    }

    private fun isFullscreen(node: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        val metrics = resources.displayMetrics
        return r.width() >= metrics.widthPixels * 0.9f && r.height() >= metrics.heightPixels * 0.9f
    }

    private fun boundsOf(node: AccessibilityNodeInfo): String {
        val r = Rect(); node.getBoundsInScreen(r); return "[${r.left},${r.top}][${r.right},${r.bottom}]"
    }

    private fun sampleNodes(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        var n = 0
        for (node in flatten(root)) {
            val label = (node.contentDescription?.toString().orEmpty()) + (node.text?.toString().orEmpty())
            if (label.isNotEmpty() || node.isClickable) {
                sb.append("{").append(label).append("/").append(node.isClickable).append("} ")
                if (++n >= 12) break
            }
        }
        return sb.toString()
    }

    private fun flatten(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (node == null) return emptyList()
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 18) return
            out.add(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(node, 0)
        return out
    }

    private fun finish() {
        FileLogger.i(TAG, "finish")
        stop()
        pendingStartAt.set(0L)
    }

    companion object {
        private const val TAG = "StickerAutoSend"
        private const val QQ_PKG = "com.tencent.mobileqq"
        private const val WINDOW_MS = 12_000L

        @Volatile
        private var instance: StickerAutoSendService? = null

        /** 分享发起时刻（进程内静态，实例未就绪时也不会丢）。 */
        private val pendingStartAt = java.util.concurrent.atomic.AtomicLong(0L)

        fun isEnabled(context: Context): Boolean {
            val expected = "${context.packageName}/${StickerAutoSendService::class.java.name}"
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        /** 分享 Intent 发出后调用，记录窗口起点并尽力唤醒服务。 */
        fun onShareStarted() {
            val now = System.currentTimeMillis()
            pendingStartAt.set(now)
            instance?.arm(now)
        }
    }
}
