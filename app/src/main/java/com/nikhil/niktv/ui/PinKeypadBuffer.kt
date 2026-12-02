package com.nikhil.niktv.ui

/** Key bursts can arrive before Compose receives the parent's new value. Append
 * to immediate input state, then reconcile external clears/password changes. */
internal class PinKeypadBuffer(pin: String, confirmation: String?) {
    private var pin = pin
    private var confirmation = confirmation
    fun synchronize(pin: String, confirmation: String?) {
        this.pin = pin
        this.confirmation = confirmation
    }
    fun current(field: Int): String = if (field == 1 && confirmation != null) confirmation.orEmpty() else pin
    fun replace(field: Int, value: String): String {
        val next = value.filter { it in '0'..'9' }.take(4)
        if (field == 1 && confirmation != null) confirmation = next else pin = next
        return next
    }
}
