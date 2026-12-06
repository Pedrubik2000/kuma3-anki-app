// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.kuma3

import android.app.Activity
import android.content.Intent
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.browser.IdsFile
import com.ichi2.anki.browser.PreviewerDestination
import com.ichi2.anki.browser.toIntent
import com.ichi2.anki.common.destinations.BrowserDestination
import com.ichi2.anki.common.destinations.DeckOptionsDestination
import com.ichi2.anki.common.destinations.NoteEditorDestination
import com.ichi2.anki.common.destinations.PreferencesDestination
import com.ichi2.anki.common.destinations.StatisticsDestination
import com.ichi2.anki.common.destinations.navigate
import com.ichi2.anki.common.ui.TransitionDirection
import timber.log.Timber

object Kuma3Screens {
    const val ACTION = "com.ichi2.anki.kuma3.OPEN_SCREEN"

    const val ENTRY = "com.ichi2.anki.kuma3.Kuma3ScreenEntry"

    fun open(
        activity: Activity,
        intent: Intent,
    ) = with(activity) {
        val screen = intent.getStringExtra("screen")
        val deckId = intent.getLongExtra("deck_id", 0).takeIf { it != 0L }
        Timber.i("kuma3: opening screen %s (deck %s)", screen, deckId)
        when (screen) {
            "stats" -> navigate(StatisticsDestination)
            "browser" -> {
                val search = intent.getStringExtra("search")
                navigate(
                    when {
                        search != null -> BrowserDestination.Search(query = search, allDecks = deckId == null)
                        deckId != null -> BrowserDestination.ToDeck(deckId)
                        else -> BrowserDestination.Open
                    },
                )
            }
            "add" -> navigate(NoteEditorDestination.AddNote(deckId))
            "edit" -> {
                val col = CollectionManager.getColUnsafe()
                val noteId = intent.getLongExtra("note_id", 0)
                val ord = intent.getIntExtra("ord", 0)
                val card = col.cardIdsOfNote(nid = noteId).map { col.getCard(it) }.firstOrNull { it.ord == ord }
                if (card != null) {
                    navigate(NoteEditorDestination.EditSelection(listOf(card.id), TransitionDirection.DEFAULT))
                } else {
                    Timber.w("kuma3: no card %d of note %d", ord, noteId)
                }
            }
            "preview" -> {
                val cards = CollectionManager.getColUnsafe().cardIdsOfNote(nid = intent.getLongExtra("note_id", 0))
                if (cards.isNotEmpty()) startActivity(PreviewerDestination(0, IdsFile(cacheDir, cards)).toIntent(this))
            }
            "deck_options" -> {
                val decks = CollectionManager.getColUnsafe().decks
                val did = deckId ?: decks.getCurrentId()
                navigate(DeckOptionsDestination(deckId = did, isFiltered = decks.isFiltered(did)))
            }
            "settings" -> navigate(PreferencesDestination.Root)
            else -> Timber.w("kuma3: unknown screen %s", screen)
        }
    }
}
