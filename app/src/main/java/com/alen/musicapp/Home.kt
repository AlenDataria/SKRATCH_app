package com.alen.musicapp

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The mixes YouTube suggests on the signed-in home page, shown in Search.
// Loaded at app start (not when Search opens) so they are ready by the time the user swipes there.
object Home {
    private val _mixes = MutableStateFlow<List<MixRef>?>(null)
    val mixes: StateFlow<List<MixRef>?> = _mixes.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun refresh(context: Context, scope: CoroutineScope) {
        if (!Account.loggedIn.value || !_loading.compareAndSet(false, true)) return
        _error.value = null
        scope.launch {
            try {
                _mixes.value = withContext(Dispatchers.IO) { YouTube.homeMixes(context) }
            } catch (e: Exception) {
                _error.value = (e.message ?: e.toString()).take(300)
            } finally {
                _loading.value = false
            }
        }
    }

    fun clear() {
        _mixes.value = null
        _error.value = null
    }
}
