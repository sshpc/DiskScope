package com.example.storageanalyzer.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import android.text.TextPaint
import android.text.TextUtils
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.util.FileUtils
import com.example.storageanalyzer.util.FormatUtils
import kotlin.math.max
import kotlin.math.min

/** 矩形区域 */
data class TRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    fun contains(px: Float, py: Float): Boolean =
        px >= x && px < x + w && py >= y && py < y + h
}

/** Treemap 单元格 */
data class TreemapCell(
    val node: FileNode,
    val rect: TRect,
    val color: Color,
    val clickable: Boolean,
)

/**
 * 空间占用可视化（Squarified Treemap）：
 * 面积与文件/目录大小成正比，点击可下钻。
 */
@Composable
fun TreemapView(
    node: FileNode,
    modifier: Modifier = Modifier,
    onNodeClick: (FileNode) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }

        val cells = remember(node, widthPx, heightPx) {
            computeCells(node, widthPx, heightPx)
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cells) {
                    detectTapGestures { offset ->
                        cells
                            .firstOrNull { it.rect.contains(offset.x, offset.y) }
                            ?.let { cell ->
                                if (cell.clickable) onNodeClick(cell.node)
                            }
                    }
                }
        ) {
            cells.forEach { cell ->
                drawRoundRect(
                    color = cell.color,
                    topLeft = Offset(cell.rect.x + 1.5f, cell.rect.y + 1.5f),
                    size = Size(cell.rect.w - 3f, cell.rect.h - 3f),
                    cornerRadius = CornerRadius(6f, 6f),
                )
            }
        }
    }
}

private const val MAX_CELLS = 40

/** 计算当前目录子节点的 treemap 布局（只取前 40 个 + “其他”聚合，控制内存与绘制开销） */
internal fun computeCells(node: FileNode, width: Float, height: Float): List<TreemapCell> {
    if (width <= 1f || height <= 1f) return emptyList()
    val entries = node.children
        .filter { it.size > 0 }
        .sortedByDescending { it.size }
    if (entries.isEmpty()) return emptyList()

    val top = entries.take(MAX_CELLS)
    val rest = entries.drop(MAX_CELLS)
    val items: List<Pair<FileNode, Boolean>> = if (rest.isNotEmpty()) {
        val others = FileNode(
            name = "其他",
            isDirectory = true,
            parent = node,
            lastModified = 0L,
            fileSize = rest.sumOf { it.size },
        )
        top.map { it to true } + (others to false)
    } else {
        top.map { it to true }
    }

    val totalArea = (width * height).toDouble()
    val totalWeight = items.sumOf { it.first.size.toDouble() }
    if (totalWeight <= 0) return emptyList()

    val scaled = items.map { it.first.size * totalArea / totalWeight }
    val rects = squarify(scaled, TRect(0f, 0f, width, height))

    return items.zip(rects).mapIndexedNotNull { index, (item, rect) ->
        if (rect.w < 3f || rect.h < 3f) return@mapIndexedNotNull null
        TreemapCell(
            node = item.first,
            rect = rect,
            color = cellColor(item.first, index),
            clickable = item.second,
        )
    }
}

/** 目录用蓝色系深浅区分层级，文件按类型着色 */
private fun cellColor(node: FileNode, index: Int): Color {
    if (!node.isDirectory) {
        return FileUtils.fileTypeOf(node).color().copy(alpha = 0.82f)
    }
    // 蓝色系：按序号交错亮度，保持专业工具风格
    val base = 0xFF2E6FBF
    val shift = ((index % 5) * 0x0E0E0EL + (index / 5) * 0x101010L)
    var c = base + shift
    if (c > 0xFF6FA8E0L) c = 0xFF6FA8E0L
    return Color(c.toInt()).copy(alpha = 0.85f)
}

/** Squarified treemap 布局（权重需预先缩放为面积） */
internal fun squarify(weights: List<Double>, rect: TRect): List<TRect> {
    val out = ArrayList<TRect>(weights.size)
    val pending = ArrayDeque(weights)
    var r = rect
    while (pending.isNotEmpty()) {
        val horizontal = r.w >= r.h
        val side = (if (horizontal) r.h else r.w).toDouble()
        if (side <= 0.0) break

        val row = ArrayList<Double>()
        var worst = Double.MAX_VALUE
        while (pending.isNotEmpty()) {
            val next = pending.first()
            row.add(next)
            val ratio = worstRatio(row, side)
            if (row.size == 1 || ratio <= worst) {
                pending.removeFirst()
                worst = ratio
            } else {
                row.removeAt(row.size - 1)
                break
            }
        }

        val total = row.sum()
        var thickness = if (side > 0) (total / side).toFloat() else 0f
        if (horizontal) {
            thickness = min(thickness, r.w)
        } else {
            thickness = min(thickness, r.h)
        }
        var offset = 0f
        for (w in row) {
            val len = if (thickness > 0) (w / thickness).toFloat() else 0f
            if (horizontal) {
                out.add(TRect(r.x, r.y + offset, thickness, min(len, r.h)))
            } else {
                out.add(TRect(r.x + offset, r.y, min(len, r.w), thickness))
            }
            offset += len
        }
        if (horizontal) {
            r = TRect(r.x + thickness, r.y, max(r.w - thickness, 0f), r.h)
        } else {
            r = TRect(r.x, r.y + thickness, r.w, max(r.h - thickness, 0f))
        }
    }
    return out
}

private fun worstRatio(row: List<Double>, side: Double): Double {
    val s = row.sum()
    if (s <= 0 || side <= 0) return Double.MAX_VALUE
    val mx = row.max()
    val mn = row.min().takeIf { it > 0 } ?: return Double.MAX_VALUE
    val s2 = s * s
    val l2 = side * side
    return maxOf(l2 * mx / s2, s2 / (l2 * mn))
}

/** 带文字标签的 Treemap（在 Canvas 上绘制名称与大小） */
@Composable
fun LabeledTreemapView(
    node: FileNode,
    modifier: Modifier = Modifier,
    onNodeClick: (FileNode) -> Unit,
) {
    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
        val cells = remember(node, widthPx, heightPx) {
            computeCells(node, widthPx, heightPx)
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cells) {
                    detectTapGestures { offset ->
                        cells
                            .firstOrNull { it.rect.contains(offset.x, offset.y) }
                            ?.let { c -> if (c.clickable) onNodeClick(c.node) }
                    }
                }
        ) {
            val paint = TextPaint().apply {
                isAntiAlias = true
                textSize = 12.sp.toPx()
            }
            cells.forEach { cell ->
                drawRoundRect(
                    color = cell.color,
                    topLeft = Offset(cell.rect.x + 1.5f, cell.rect.y + 1.5f),
                    size = Size(cell.rect.w - 3f, cell.rect.h - 3f),
                    cornerRadius = CornerRadius(6f, 6f),
                )
                drawCellLabel(cell, paint)
            }
        }
    }
}

private fun DrawScope.drawCellLabel(cell: TreemapCell, paint: TextPaint) {
    val rect = cell.rect
    // 面积足够大才绘制标签
    if (rect.w < 64f || rect.h < 40f) return

    val pad = 10f
    val maxTextWidth = rect.w - pad * 2
    if (maxTextWidth <= 20f) return

    val labelColor =
        if (cell.color.luminance() > 0.5f) android.graphics.Color.BLACK
        else android.graphics.Color.WHITE

    paint.color = labelColor

    val nameText = TextUtils.ellipsize(
        cell.node.name,
        paint,
        maxTextWidth,
        TextUtils.TruncateAt.END,
    ).toString()

    val sizeText = FormatUtils.formatSize(cell.node.size)

    val textHeight = paint.textSize
    val nameY = rect.y + pad + textHeight
    val sizeY = nameY + textHeight * 1.4f
    val bottomLimit = rect.y + rect.h - 4f

    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawText(nameText, rect.x + pad, min(nameY, bottomLimit), paint)
        if (sizeY < bottomLimit) {
            val small = TextPaint(paint).apply {
                textSize = this.textSize * 0.9f
                isFakeBoldText = false
            }
            val sizeLabel = TextUtils.ellipsize(
                sizeText, small, maxTextWidth, TextUtils.TruncateAt.END
            ).toString()
            canvas.nativeCanvas.drawText(sizeLabel, rect.x + pad, sizeY, small)
        }
    }
}
