package com.nikhil.niktv.model

/** A second rejection ends this search activation; other categories remain pending. */
internal class SessionRecoveryRejectedException(cause: Throwable) : IllegalStateException(
    "The provider session could not be renewed. Unfinished searches remain available to retry.", cause)

internal class SearchAuthenticationRecovery {
    @Volatile private var rejected: SessionRecoveryRejectedException? = null
    fun check() { rejected?.let { throw it } }
    fun reject(cause: Throwable): SessionRecoveryRejectedException =
        SessionRecoveryRejectedException(cause).also { rejected = it }
}
