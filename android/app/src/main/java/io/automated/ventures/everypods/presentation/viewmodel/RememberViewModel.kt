package io.automated.ventures.everypods.presentation.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

/**
 * Creates a ViewModel for [key] and clears it when [key] changes or the composition ends.
 * For ViewModels bound to something shorter-lived than the activity's own ViewModelStore,
 * such as a bound service. Null while [key] is null.
 */
@Composable
inline fun <K : Any, reified VM : ViewModel> rememberViewModelFor(key: K?, crossinline create: (K) -> VM): VM? =
    remember(key) {
        key?.let { k ->
            val store = ViewModelStore()
            val factory = viewModelFactory { initializer { create(k) } }
            RememberedViewModel(store, ViewModelProvider(store, factory)[VM::class.java])
        }
    }?.viewModel

/** Clears [store] when Compose drops it, including when the composition that made it never applied. */
@PublishedApi
internal class RememberedViewModel<VM : ViewModel>(
    private val store: ViewModelStore,
    val viewModel: VM,
) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = store.clear()
    override fun onAbandoned() = store.clear()
}
