package com.example.f1countdown

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(TextView(this).apply {
            text = "Long-press your home screen, choose Widgets, then add F1 Countdown.\n\nOpening this app refreshes the widget."
            textSize = 18f
            setPadding(48, 200, 48, 48)
        })
        sendBroadcast(Intent(this, F1Widget::class.java).setAction(F1Widget.REFRESH))
    }
}
