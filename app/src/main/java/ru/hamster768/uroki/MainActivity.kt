
package ru.hamster768.uroki

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.hamster768.uroki.ui.screens.HomeScreen
import ru.hamster768.uroki.ui.theme.UrokiTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        UpdateChecker.scheduleDaily(applicationContext)

        setContent {
            UrokiTheme {
                HomeScreen()
            }
        }
    }
}
