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
    val refresh = R.drawable.ic_huge_refresh
    val presentation = R.drawable.ic_huge_presentation01
    val terminal = R.drawable.ic_huge_terminal
    val screenCapture = R.drawable.ic_huge_scan_image
    val arrowUpRight = R.drawable.ic_huge_arrow_up_right01
    val settings = R.drawable.ic_huge_settings01
    val palette = R.drawable.ic_huge_palette
    val tablet = R.drawable.ic_huge_tablet01
    val headphones = R.drawable.ic_huge_headphones
    val wifi = R.drawable.ic_huge_wifi01
    val speaker = R.drawable.ic_huge_speaker01
    val clipboardPaste = R.drawable.ic_huge_clipboard_paste
    val computer = R.drawable.ic_huge_computer
    val play = R.drawable.ic_huge_play
    val pause = R.drawable.ic_huge_pause
    val close = R.drawable.ic_huge_cancel01
    val expandScreen = R.drawable.ic_huge_maximize_screen
    val fitScreen = R.drawable.ic_huge_minimize_screen
    val all = listOf(
        "Presentation01" to presentation, "Terminal" to terminal, "ScanImage" to screenCapture,
        "ArrowUpRight01" to arrowUpRight, "Settings01" to settings, "Palette" to palette,
        "Wifi01" to wifi, "Tablet01" to tablet, "Headphones" to headphones, "Speaker01" to speaker,
        "Home" to R.drawable.ic_huge_home01, "Back" to R.drawable.ic_huge_arrow_left01,
        "Close" to R.drawable.ic_huge_cancel01, "Menu" to R.drawable.ic_huge_menu01,
        "Bluetooth" to R.drawable.ic_huge_bluetooth, "Refresh" to refresh,
        "Search" to R.drawable.ic_huge_search01, "Add" to R.drawable.ic_huge_add01,
        "Laptop" to R.drawable.ic_huge_laptop, "Phone" to R.drawable.ic_huge_smart_phone01,
        "Computer" to computer, "Keyboard" to R.drawable.ic_huge_keyboard,
        "Cursor" to R.drawable.ic_huge_cursor01, "Play" to play,
        "Pause" to pause, "Stop" to R.drawable.ic_huge_stop,
        "Volume up" to R.drawable.ic_huge_volume_high, "Volume down" to R.drawable.ic_huge_volume_low,
        "Mute" to R.drawable.ic_huge_volume_mute01, "Power" to R.drawable.ic_huge_power,
        "Timer" to R.drawable.ic_huge_timer01, "Copy" to R.drawable.ic_huge_copy01,
        "Delete" to R.drawable.ic_huge_delete01, "Check" to R.drawable.ic_huge_tick01,
        "Warning" to R.drawable.ic_huge_alert02,
        "Up" to R.drawable.ic_huge_arrow_up01, "Down" to R.drawable.ic_huge_arrow_down01,
        "Next" to R.drawable.ic_huge_arrow_right01, "Mouse" to R.drawable.ic_huge_mouse01,
        "ClipboardPaste" to clipboardPaste,
        "MaximizeScreen" to expandScreen, "MinimizeScreen" to fitScreen,
    )
}
