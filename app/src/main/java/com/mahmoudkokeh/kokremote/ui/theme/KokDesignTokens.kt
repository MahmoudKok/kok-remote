package com.mahmoudkokeh.kokremote.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.mahmoudkokeh.kokremote.R

object KokSpacing {
    val xs = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

object KokShapes {
    val small = RoundedCornerShape(8.dp)
    val medium = RoundedCornerShape(12.dp)
    val large = RoundedCornerShape(16.dp)
    val extraLarge = RoundedCornerShape(24.dp)
    val pill = RoundedCornerShape(50)
}

object KokIconSize {
    val small = 16.dp
    val standard = 24.dp
    val large = 32.dp
    val feature = 40.dp
    val hero = 48.dp
}

object KokIcons {
    val all = listOf(
        "Home" to R.drawable.ic_huge_home01, "Back" to R.drawable.ic_huge_arrow_left01,
        "Close" to R.drawable.ic_huge_cancel01, "Menu" to R.drawable.ic_huge_menu01,
        "Bluetooth" to R.drawable.ic_huge_bluetooth, "Refresh" to R.drawable.ic_huge_refresh,
        "Search" to R.drawable.ic_huge_search01, "Add" to R.drawable.ic_huge_add01,
        "Laptop" to R.drawable.ic_huge_laptop, "Phone" to R.drawable.ic_huge_smart_phone01,
        "Computer" to R.drawable.ic_huge_computer, "Keyboard" to R.drawable.ic_huge_keyboard,
        "Cursor" to R.drawable.ic_huge_cursor01, "Play" to R.drawable.ic_huge_play,
        "Pause" to R.drawable.ic_huge_pause, "Stop" to R.drawable.ic_huge_stop,
        "Volume up" to R.drawable.ic_huge_volume_high, "Volume down" to R.drawable.ic_huge_volume_low,
        "Mute" to R.drawable.ic_huge_volume_mute01, "Power" to R.drawable.ic_huge_power,
        "Timer" to R.drawable.ic_huge_timer01, "Copy" to R.drawable.ic_huge_copy01,
        "Delete" to R.drawable.ic_huge_delete01, "Check" to R.drawable.ic_huge_tick01,
        "Warning" to R.drawable.ic_huge_alert02,
        "Up" to R.drawable.ic_huge_arrow_up01, "Down" to R.drawable.ic_huge_arrow_down01,
        "Next" to R.drawable.ic_huge_arrow_right01, "Mouse" to R.drawable.ic_huge_mouse01,
    )
}
