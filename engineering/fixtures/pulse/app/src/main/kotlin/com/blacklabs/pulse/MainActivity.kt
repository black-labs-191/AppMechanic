package com.blacklabs.pulse

import android.app.Activity
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.TextView

class MainActivity : Activity() {
    private var timer: CountDownTimer? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        val heading = findViewById<TextView>(R.id.heading)
        findViewById<android.view.View>(R.id.action).setOnClickListener {
            timer?.cancel()
            timer = object : CountDownTimer(60000, 1000) {
                override fun onTick(left: Long) { heading.text = "Seconds left: ${left / 1000}" }
                override fun onFinish() { heading.setText(R.string.title) }
            }.start()
        }
    }

    override fun onDestroy() {
        timer?.cancel()
        super.onDestroy()
    }
}
