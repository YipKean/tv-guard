package app.tvguard.ui

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.TextView
import app.tvguard.R
import app.tvguard.TvGuardApp

class LastErrorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_last_error)

        val lastErrorStore = (application as TvGuardApp).lastErrorStore
        findViewById<TextView>(R.id.error_text).text = lastErrorStore.read()
        findViewById<View>(R.id.clear_error).setOnClickListener {
            lastErrorStore.clear()
            finish()
        }
    }
}
