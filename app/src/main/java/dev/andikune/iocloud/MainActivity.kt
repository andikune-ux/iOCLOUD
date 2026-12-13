package dev.andikune.iocloud

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.andikune.iocloud.ui.IoCloudApp
import dev.andikune.iocloud.ui.theme.IoCloudTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IoCloudTheme {
                IoCloudApp()
            }
        }
    }
}
