package app.tvguard.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import app.tvguard.R

class LastErrorActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_last_error)

        val lastErrorStore = app.lastErrorStore
        findViewById<TextView>(R.id.error_text).text = lastErrorStore.read()
        findViewById<View>(R.id.clear_error).setOnClickListener {
            lastErrorStore.clear()
            finish()
        }
    }
}
