package com.verity.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

class VerityAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: VerityAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    fun describeScreen(): String {
        val root = rootInActiveWindow ?: return ""
        val lines = mutableListOf<String>()
        collectNodes(root, lines, 0)
        return lines.take(45).joinToString("\n")
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || out.size >= 45 || depth > 14) return
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val label = if (txt.isNotEmpty()) txt else desc
        if (label.isNotEmpty() && (node.isClickable || node.isEditable || txt.length <= 60)) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val cx = rect.centerX()
            val cy = rect.centerY()
            val kind = when {
                node.isEditable -> "input"
                node.isClickable -> "btn"
                else -> "text"
            }
            out.add("[$kind] "$label" @($cx,$cy)")
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), out, depth + 1)
        }
    }

    fun captureScreenshotBase64(callback: (String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hwBmp = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            screenshot.hardwareBuffer.close()
                            if (hwBmp == null) {
                                callback(null)
                                return
                            }
                            val softBmp = hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                            hwBmp.recycle()
                            val maxW = 720
                            val scale = if (softBmp.width > maxW) maxW.toFloat() / softBmp.width else 1f
                            val scaled = Bitmap.createScaledBitmap(
                                softBmp,
                                (softBmp.width * scale).toInt(),
                                (softBmp.height * scale).toInt(),
                                true
                            )
                            softBmp.recycle()
                            val baos = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 70, baos)
                            scaled.recycle()
                            callback(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                        } catch (_: Exception) {
                            callback(null)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        callback(null)
                    }
                }
            )
        } catch (_: Exception) {
            callback(null)
        }
    }

    fun tapTarget(target: String, x: Int, y: Int): Boolean {
        val root = rootInActiveWindow
        if (root != null && target.isNotBlank()) {
            val matched = findNodeByText(root, target)
            if (matched != null) {
                if (matched.isClickable && matched.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                val r = Rect()
                matched.getBoundsInScreen(r)
                return dispatchTap(r.centerX().toFloat(), r.centerY().toFloat())
            }
        }
        if (x > 0 && y > 0) {
            return dispatchTap(x.toFloat(), y.toFloat())
        }
        return false
    }

    private fun findNodeByText(node: AccessibilityNodeInfo?, target: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString().orEmpty()
        val d = node.contentDescription?.toString().orEmpty()
        if (t.contains(target, ignoreCase = true) || d.contains(target, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val res = findNodeByText(node.getChild(i), target)
            if (res != null) return res
        }
        return null
    }

    fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }
        // Fallback через буфер обмена и вставку
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("VerityCode", text))
        return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val res = findFirstEditable(node.getChild(i))
            if (res != null) return res
        }
        return null
    }

    fun drawShape(shape: String, customPoints: List<Pair<Float, Float>>? = null) {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val r = dm.widthPixels * 0.25f

        val strokes = mutableListOf<Path>()

        if (!customPoints.isNullOrEmpty() && customPoints.size >= 2) {
            val p = Path().apply {
                moveTo(customPoints[0].first, customPoints[0].second)
                for (i in 1 until customPoints.size) {
                    lineTo(customPoints[i].first, customPoints[i].second)
                }
            }
            strokes.add(p)
        } else {
            when (shape.lowercase()) {
                "heart" -> {
                    val p = Path()
                    for (i in 0..60) {
                        val t = (i / 60f) * (2f * Math.PI.toFloat())
                        val hx = 16f * sin(t) * sin(t) * sin(t)
                        val hy = -(13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t))
                        val sx = cx + hx * (r / 18f)
                        val sy = cy + hy * (r / 18f)
                        if (i == 0) p.moveTo(sx, sy) else p.lineTo(sx, sy)
                    }
                    strokes.add(p)
                }
                "star" -> {
                    val p = Path()
                    val outer = r
                    val inner = r * 0.42f
                    for (i in 0..10) {
                        val rad = if (i % 2 == 0) outer else inner
                        val angle = Math.toRadians((i * 36 - 90).toDouble())
                        val sx = cx + (rad * cos(angle)).toFloat()
                        val sy = cy + (rad * sin(angle)).toFloat()
                        if (i == 0) p.moveTo(sx, sy) else p.lineTo(sx, sy)
                    }
                    strokes.add(p)
                }
                else -> {
                    // Смайлик (круг + 2 глаза + улыбка)
                    val circle = Path()
                    for (i in 0..36) {
                        val a = Math.toRadians((i * 10).toDouble())
                        val sx = cx + (r * cos(a)).toFloat()
                        val sy = cy + (r * sin(a)).toFloat()
                        if (i == 0) circle.moveTo(sx, sy) else circle.lineTo(sx, sy)
                    }
                    strokes.add(circle)

                    val eyeL = Path().apply {
                        moveTo(cx - r * 0.35f, cy - r * 0.3f)
                        lineTo(cx - r * 0.35f, cy - r * 0.1f)
                    }
                    val eyeR = Path().apply {
                        moveTo(cx + r * 0.35f, cy - r * 0.3f)
                        lineTo(cx + r * 0.35f, cy - r * 0.1f)
                    }
                    val smile = Path()
                    for (i in 0..18) {
                        val a = Math.toRadians((20 + i * 7.8))
                        val sx = cx + (r * 0.55f * cos(a)).toFloat()
                        val sy = cy + (r * 0.55f * sin(a)).toFloat()
                        if (i == 0) smile.moveTo(sx, sy) else smile.lineTo(sx, sy)
                    }
                    strokes.add(eyeL)
                    strokes.add(eyeR)
                    strokes.add(smile)
                }
            }
        }

        var delay = 0L
        val builder = GestureDescription.Builder()
        for (path in strokes) {
            builder.addStroke(GestureDescription.StrokeDescription(path, delay, 450))
            delay += 500L
        }
        dispatchGesture(builder.build(), null, null)
    }
}
