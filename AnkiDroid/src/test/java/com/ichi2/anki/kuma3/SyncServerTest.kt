// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.app.Activity.RESULT_CANCELED
import android.app.Activity.RESULT_OK
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.textfield.TextInputLayout
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.IntroductionActivity
import com.ichi2.anki.R
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.SyncPreferences
import com.ichi2.anki.account.AccountActivity
import com.ichi2.anki.account.LoginFragment
import com.ichi2.anki.deckPicker
import com.ichi2.anki.getEndpoint
import com.ichi2.anki.kuma3.SyncServer.Address
import com.ichi2.testutils.launchFragmentInContainer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests [SyncServer] and [SyncServerFragment], the question for an own sync server on the first run */
@RunWith(AndroidJUnit4::class)
class SyncServerTest : RobolectricTest() {
    private lateinit var controller: ActivityController<IntroductionActivity>
    private val activity get() = controller.get()

    @Test
    fun `addresses are trimmed and completed`() {
        val valid =
            mapOf(
                "https://anki.example.com" to "https://anki.example.com/",
                "  anki.example.com\n" to "https://anki.example.com/",
                "anki.example.com:8080" to "https://anki.example.com:8080/",
                "HTTPS://Anki.Example.com/" to "https://anki.example.com/",
                "http://192.0.2.1:8080" to "http://192.0.2.1:8080/",
                "anki.example.com/anki" to "https://anki.example.com/anki/",
                "https://anki.example.com/anki/" to "https://anki.example.com/anki/",
            )
        for ((typed, url) in valid) assertEquals(Address.Valid(url), SyncServer.parse(typed), typed)
    }

    @Test
    fun `bad addresses are explained`() {
        val invalid =
            mapOf(
                " " to R.string.kuma3_sync_server_error_empty,
                "ftp://anki.example.com" to R.string.kuma3_sync_server_error_scheme,
                "https://" to R.string.kuma3_sync_server_error_address,
                "my server" to R.string.kuma3_sync_server_error_address,
                "anki.example.com:port" to R.string.kuma3_sync_server_error_address,
            )
        for ((typed, reason) in invalid) assertEquals(Address.Invalid(reason), SyncServer.parse(typed), typed)
    }

    @Test
    fun `AnkiWeb needs one tap and changes no setting`() {
        startIntroduction()
        click(R.id.sync_profile)
        assertLoginOpened()
        assertNull(getEndpoint())
        assertFalse(getPreferences().contains(SyncPreferences.CUSTOM_SYNC_URI))
        assertFalse(getPreferences().contains(SyncPreferences.CUSTOM_SYNC_ENABLED))
    }

    @Test
    fun `an own server is set before the login opens`() {
        startIntroduction()
        openServerPage()
        assertNull(shadowOf(activity).nextStartedActivity, "the address is asked for first")
        type("anki.example.com")
        click(R.id.next)
        assertLoginOpened()
        assertEquals("https://anki.example.com/", getEndpoint())
        // the settings page reads these
        assertEquals("https://anki.example.com/", getPreferences().getString(SyncPreferences.CUSTOM_SYNC_URI, null))
        assertTrue(getPreferences().getBoolean(SyncPreferences.CUSTOM_SYNC_ENABLED, false))
    }

    @Test
    fun `the keyboard's action continues`() {
        startIntroduction()
        openServerPage()
        type("anki.example.com")
        address.onEditorAction(EditorInfo.IME_ACTION_GO)
        assertLoginOpened()
    }

    @Test
    fun `a bad address stays on the page and saves nothing`() {
        startIntroduction()
        openServerPage()
        type("ftp://anki.example.com")
        click(R.id.next)
        assertError(R.string.kuma3_sync_server_error_scheme)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertNull(getEndpoint())

        type("anki.example.com")
        assertNull(activity.findViewById<TextInputLayout>(R.id.address_layout).error, "typing clears the error")
    }

    @Test
    fun `going back keeps what was typed`() {
        startIntroduction()
        openServerPage()
        type("anki.exam")
        goBack()
        assertNotNull(activity.findViewById<View>(R.id.get_started), "back on the welcome screen")
        assertNull(getEndpoint(), "nothing is saved without Continue")

        openServerPage()
        assertEquals("anki.exam", address.text.toString())
    }

    @Test
    fun `rotating keeps the address and the error`() {
        startIntroduction()
        openServerPage()
        type("my server")
        click(R.id.next)
        controller.recreate()
        advanceRobolectricLooper()
        assertEquals("my server", address.text.toString())
        assertError(R.string.kuma3_sync_server_error_address)
    }

    @Test
    fun `the app being killed keeps what was typed`() {
        startIntroduction()
        openServerPage()
        type("anki.exam")
        goBack()
        val state = Bundle()
        controller
            .pause()
            .stop()
            .saveInstanceState(state)
            .destroy()

        controller = Robolectric.buildActivity(IntroductionActivity::class.java, Intent())
        saveControllerForCleanup(controller)
        controller
            .create(state)
            .start()
            .restoreInstanceState(state)
            .resume()
            .visible()
        advanceRobolectricLooper()
        openServerPage()
        assertEquals("anki.exam", address.text.toString())
    }

    @Test
    fun `after a cancelled login the address can be changed`() {
        startIntroduction()
        openServerPage()
        type("wrong.example.com")
        click(R.id.next)
        shadowOf(activity).receiveResult(assertLoginOpened(), RESULT_CANCELED, null)
        advanceRobolectricLooper()
        assertEquals("https://wrong.example.com/", address.text.toString())

        // as if the server had sent the app to another address
        editPreferences { putString(SyncPreferences.CURRENT_SYNC_URI, "https://other.example.com/") }
        type("anki.example.com")
        click(R.id.next)
        assertLoginOpened()
        assertEquals("https://anki.example.com/", getEndpoint())
    }

    @Test
    fun `after a cancelled login AnkiWeb can still be chosen`() {
        startIntroduction()
        openServerPage()
        type("anki.example.com")
        click(R.id.next)
        shadowOf(activity).receiveResult(assertLoginOpened(), RESULT_CANCELED, null)
        goBack()
        click(R.id.sync_profile)
        assertLoginOpened()
        assertNull(getEndpoint(), "a tap on AnkiWeb doesn't log in to the own server")
        assertEquals("https://anki.example.com/", getPreferences().getString(SyncPreferences.CUSTOM_SYNC_URI, null))
    }

    @Test
    fun `a login to an own server is followed by a sync`() {
        startIntroduction()
        openServerPage()
        type("anki.example.com")
        click(R.id.next)
        shadowOf(activity).receiveResult(assertLoginOpened(), RESULT_OK, null)
        advanceRobolectricLooper()
        val intent = assertNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(DeckPicker::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(DeckPicker.INTENT_SYNC_FROM_LOGIN, false))
    }

    @Test
    fun `existing users are not asked`() =
        deckPicker(skipIntroduction = true) {
            assertNull(shadowOf(this).nextStartedActivity)
            assertFalse(isFinishing)
        }

    @Test
    fun `the login names an own server and hides what only AnkiWeb has`() {
        SyncServer.use("https://anki.example.com/")
        launchFragmentInContainer<LoginFragment>().use { scenario ->
            scenario.onFragment { fragment ->
                val view = fragment.requireView()
                val name = view.findViewById<TextView>(R.id.kuma3_sync_server)
                assertEquals("Server: https://anki.example.com/", name.text.toString())
                for (id in ankiWebOnly) assertFalse(view.findViewById<View>(id).isVisible)
                val bar = (fragment.requireActivity() as AppCompatActivity).supportActionBar
                assertEquals("Log in", bar?.title.toString())
            }
        }
    }

    @Test
    fun `the login for AnkiWeb is unchanged`() {
        SyncServer.use("https://anki.example.com/")
        SyncServer.useAnkiWeb()
        launchFragmentInContainer<LoginFragment>().use { scenario ->
            scenario.onFragment { fragment ->
                val view = fragment.requireView()
                assertNull(view.findViewById<View>(R.id.kuma3_sync_server))
                for (id in ankiWebOnly) assertTrue(view.findViewById<View>(id).isVisible)
            }
        }
    }

    private val ankiWebOnly =
        listOf(
            R.id.reset_password_button,
            R.id.no_account_text,
            R.id.no_account_not_affiliated,
            R.id.sign_up_button,
            R.id.lost_mail_instructions,
        )

    private val address: EditText get() = activity.findViewById(R.id.address)

    private fun startIntroduction() {
        controller = startActivityControllerNormallyOpenCollectionWithIntent(IntroductionActivity::class.java, Intent())
    }

    private fun openServerPage() = click(R.id.sync_own_server)

    private fun click(id: Int) {
        activity.findViewById<View>(id).performClick()
        advanceRobolectricLooper()
    }

    private fun type(text: String) = address.setText(text)

    private fun goBack() {
        activity.onBackPressedDispatcher.onBackPressed()
        advanceRobolectricLooper()
    }

    private fun assertError(
        @StringRes reason: Int,
    ) = assertEquals(activity.getString(reason), activity.findViewById<TextInputLayout>(R.id.address_layout).error.toString())

    private fun assertLoginOpened(): Intent {
        val intent = assertNotNull(shadowOf(activity).nextStartedActivity, "the login should open")
        assertEquals(AccountActivity::class.java.name, intent.component?.className)
        return intent
    }
}
