package com.pulsebar.stats.model

enum class AnchorPosition(val id: String, val label: String) {
    TOP_LEFT("top_left", "Top Left"),
    TOP_CENTER("top_center", "Top Center"),
    TOP_RIGHT("top_right", "Top Right");

    companion object {
        fun fromId(id: String): AnchorPosition =
            entries.firstOrNull { it.id == id } ?: TOP_RIGHT
    }
}

data class OverlaySlot(
    val id: String,
    val name: String,
    val metrics: List<MetricType>,
    val rows: Int = 1,
    val anchor: AnchorPosition = AnchorPosition.TOP_RIGHT,
    val offsetXdp: Float = 6f,
    val offsetYdp: Float = 4f,
    val fontSizeSp: Float = 10.5f,
    val itemGapDp: Float = 4f,
    val letterSpacingEm: Float = -0.02f,
    val padHorizontalDp: Float = 4f,
    val padVerticalDp: Float = 1f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val bgColor: Int = 0xFF000000.toInt(),
    val bgAlpha: Int = 0,
    val boldText: Boolean = true
)
