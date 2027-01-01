package com.xfm.typecho

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.xfm.typecho.ui.AppNav
import com.xfm.typecho.ui.theme.TypechoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TypechoTheme {
                AppNav()
            }
        }
    }
}
