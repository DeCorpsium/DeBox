package com.debox.app

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.debox.app.ui.App
import com.debox.app.ui.DeBoxTheme
import java.awt.Dimension

fun main() {
    val container = AppContainer()
    application {
        Window(
            onCloseRequest = {
                container.player.release()
                exitApplication()
            },
            title = "DeBox",
            icon = painterResource("icon.png"),
            state = rememberWindowState(width = 1320.dp, height = 840.dp),
        ) {
            window.minimumSize = Dimension(1000, 640)
            DeBoxTheme { App(container) }
        }
    }
}
