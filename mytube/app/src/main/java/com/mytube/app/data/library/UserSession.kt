package com.mytube.app.data.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Who owns the local library rows. The Firebase uid when signed in, otherwise [LOCAL_OWNER]
 * (no account / Firebase not configured).
 */
@Singleton
class UserSession @Inject constructor() {
    private val _ownerId = MutableStateFlow(LOCAL_OWNER)
    val ownerId: StateFlow<String> = _ownerId.asStateFlow()

    val current: String get() = _ownerId.value
    val isSignedIn: Boolean get() = _ownerId.value != LOCAL_OWNER

    fun setOwner(uid: String?) {
        _ownerId.value = uid ?: LOCAL_OWNER
    }

    companion object {
        const val LOCAL_OWNER = "local"
    }
}
