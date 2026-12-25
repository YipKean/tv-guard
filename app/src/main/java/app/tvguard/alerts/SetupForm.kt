package app.tvguard.alerts

import app.tvguard.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Why the setup page stopped taking values. */
enum class SetupEnd { SAVED, NOT_STORED, TOO_MANY_WRONG_CODES, CLOSED }

/** What the phone is told, as a resource ID. [canRetry] means that the form is shown again. */
enum class SetupAnswer(val status: String, val messageFor: (Channel) -> Int, val canRetry: Boolean = false) {
    SAVED("200 OK", { R.string.phone_saved }),
    WRONG_CODE("403 Forbidden", { R.string.phone_wrong_code }, canRetry = true),
    WRONG_FORMAT("400 Bad Request", { it.formatMessage }, canRetry = true),
    NOT_STORED("500 Internal Server Error", { R.string.phone_not_stored }),
    CLOSED("403 Forbidden", { R.string.phone_closed }),
}

/** Decides what happens with the values a phone sends. Used for one code, and never again after it ends. */
class SetupForm(val channel: Channel, private val code: String, private val store: (String) -> Boolean) {
    private var wrongCodeCount = 0
    private val mutableEnd = MutableStateFlow<SetupEnd?>(null)

    /** Null while values are accepted. */
    val end: StateFlow<SetupEnd?> = mutableEnd.asStateFlow()

    @Synchronized
    fun submit(givenCode: String, values: List<String>): SetupAnswer {
        if (end.value != null) return SetupAnswer.CLOSED
        // The TV shows the code in two groups.
        if (givenCode.filterNot(Char::isWhitespace) != code) return refuseCode()

        val secret = channel.secretIn(values) ?: return SetupAnswer.WRONG_FORMAT
        val isStored = store(secret)
        mutableEnd.value = if (isStored) SetupEnd.SAVED else SetupEnd.NOT_STORED
        return if (isStored) SetupAnswer.SAVED else SetupAnswer.NOT_STORED
    }

    /** Waits for a value that is being saved, then refuses every other one. */
    @Synchronized
    fun close() {
        if (end.value == null) mutableEnd.value = SetupEnd.CLOSED
    }

    private fun refuseCode(): SetupAnswer {
        wrongCodeCount++
        if (wrongCodeCount < MAX_WRONG_CODES) return SetupAnswer.WRONG_CODE
        mutableEnd.value = SetupEnd.TOO_MANY_WRONG_CODES
        return SetupAnswer.CLOSED
    }

    companion object {
        const val MAX_WRONG_CODES = 5
    }
}
