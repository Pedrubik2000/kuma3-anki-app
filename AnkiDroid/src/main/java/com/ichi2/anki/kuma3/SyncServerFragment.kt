// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.ichi2.anki.R
import com.ichi2.anki.databinding.FragmentKuma3SyncServerBinding
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.utils.bottomCornerClearance
import com.ichi2.anki.utils.hideKeyboard
import com.ichi2.themes.Themes
import dev.androidbroadcast.vbpd.viewBinding

/**
 * First run: asks for the address of the user's own sync server, before the login.
 *
 * Saves it with [SyncServer.use] and answers with [REQUEST_KEY]. It stays below the login screen,
 * so the address can be corrected after a cancelled login.
 */
class SyncServerFragment : Fragment(R.layout.fragment_kuma3_sync_server) {
    private val binding by viewBinding(FragmentKuma3SyncServerBinding::bind)
    private val draft: Draft by activityViewModels()

    /** What was typed: outlives going back to the welcome screen, rotation and the app being killed */
    class Draft(
        private val state: SavedStateHandle,
    ) : ViewModel() {
        var address: String
            get() = state["address"] ?: Prefs.customSyncUri.orEmpty()
            set(value) {
                state["address"] = value
            }
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        setupEdgeToEdge(view)
        setDarkStatusBarIcons(!Themes.isNightTheme)
        binding.toolbar.setNavigationOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        binding.later.text = getString(R.string.kuma3_sync_server_later, getString(R.string.custom_sync_server_title))
        binding.address.setText(draft.address)
        binding.address.doAfterTextChanged {
            // restoring the view sets the same text again: keep the error then
            if (it.toString() == draft.address) return@doAfterTextChanged
            draft.address = it.toString()
            binding.addressLayout.error = null
        }
        binding.address.setOnEditorActionListener { _, _, _ ->
            submit()
            true
        }
        binding.next.setOnClickListener { submit() }
    }

    override fun onDestroyView() {
        // the welcome screen has a dark gradient below the status bar
        setDarkStatusBarIcons(false)
        super.onDestroyView()
    }

    private fun submit() {
        when (val address = SyncServer.parse(binding.address.text.toString())) {
            is SyncServer.Address.Invalid -> {
                binding.addressLayout.error = getString(address.reason)
                binding.address.requestFocus()
            }
            is SyncServer.Address.Valid -> {
                hideKeyboard()
                binding.address.setText(address.url)
                SyncServer.use(address.url)
                setFragmentResult(REQUEST_KEY, Bundle.EMPTY)
            }
        }
    }

    private fun setDarkStatusBarIcons(dark: Boolean) {
        val window = requireActivity().window
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = dark
    }

    private fun setupEdgeToEdge(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            // on the root: the scroll view gets smaller, and scrolls to the field
            root.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = maxOf(bars.bottom, keyboard.bottom, insets.bottomCornerClearance(root)),
            )
            insets
        }
    }

    companion object {
        const val REQUEST_KEY = "kuma3SyncServer"

        fun open(fragmentManager: FragmentManager) =
            fragmentManager.commit {
                setReorderingAllowed(true)
                replace(R.id.fragment_container, SyncServerFragment())
                addToBackStack(null)
            }
    }
}
