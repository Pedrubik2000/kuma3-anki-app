// SPDX-License-Identifier: GPL-3.0-or-later
// SPDX-FileCopyrightText: Copyright (c) 2024 voczi <dev@voczi.com>

package com.ichi2.anki.pages

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import com.ichi2.testutils.HamcrestUtils.containsInAnyOrder
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.empty
import org.hamcrest.Matchers.not
import org.junit.Test
import org.junit.runner.RunWith
import java.io.InputStreamReader
import kotlin.test.assertNotNull

@RunWith(AndroidJUnit4::class)
class PostRequestHandlerTest : RobolectricTest() {
    // ts_funcs.txt includes imports from every upstream route, including routes outside isSvelteKitPage().
    // Exclude only functions whose callers are confined to routes AnkiDroid does not expose.
    // Call sites checked against Anki 26.09.3: https://github.com/ankitects/anki/tree/26.09.3/ts

    // ts/routes/editor, including DeckChooser and NotetypeChooser (used only by that route).
    private val experimentalEditorFunctions =
        setOf(
            "addMediaFile",
            "addMediaFromPath",
            "addMediaFromUrl",
            "addNote",
            "askUser",
            "closeAddCards",
            "closeEditCurrent",
            "convertPastedImage",
            "decodeIriPaths",
            "defaultDeckForNotetype",
            "defaultsForAdding",
            "encodeIriPaths",
            "extractMediaFiles",
            "getAbsoluteMediaPath",
            "getCard",
            "getClozeFieldOrds",
            "getConfigBool",
            "getDeck",
            "getNote",
            "getNotetype",
            "htmlToTextLine",
            "newNote",
            "noteFieldsCheck",
            "openCardsDialog",
            "openFieldsDialog",
            "openFilePicker",
            "openLink",
            "openMedia",
            "playFile",
            "readClipboard",
            "recordAudio",
            "showInMediaFolder",
            "showMessageBox",
            "updateNotes",
            "updateNotetype",
            "writeClipboard",
        )

    // ts/lib/tslib/profile.ts is imported by ts/routes/editor and ts/routes/preferences, which isSvelteKitPage()
    // does not expose. The fork's deck options (build 118) also reads and writes the profile config for its
    // "Classic view" switch: those two are handled, so they are not excluded here.
    private val editorAndPreferencesFunctions =
        setOf(
            "getConfigJson",
            "getMetaJson",
            "setConfigJson",
            "setMetaJson",
        )

    private val unsupportedRouteFunctions = experimentalEditorFunctions + editorAndPreferencesFunctions

    // The fork's pages also call some methods by name, `postProto("graphs", ...)`, which ts_funcs.txt (built from
    // imports) doesn't list: the statistics page (graphs), kuma3's phone RWKV calls in deck options and the
    // "Compare RWKV with FSRS" window's workload calls. Its desktop-only calls (rescheduleRwkvReviewCards, ...)
    // stay unmapped: phones hide them.
    // Plus Search Stats Extended's endpoints (assets/sse, not a backend page).
    private val calledByName =
        setOf(
            "graphs",
            "rwkvOfflineInstantPassStep",
            "rwkvOfflineForecast",
            "rwkvOfflineCurveReschedule",
            "rwkvWorkloadAvailable",
            "startRwkvWorkload",
            "rwkvWorkloadProgress",
            "rwkvWorkloadResult",
            "cancelRwkvWorkload",
        ) + SearchStatsExtended.methods.keys

    @Test
    fun `All backend typescript functions should be handled`() {
        assertThat(
            "Mapping exists for every TS backend function call",
            typescriptFunctionsUsedByBackend - unsupportedRouteFunctions + calledByName,
            // this matcher asserts equality in everything but order, no extras, nothing missing
            containsInAnyOrder((collectionMethods + uiMethods).keys),
        )
    }

    @Test
    fun `saveCustomColours does not throw`() =
        runTest {
            // saveCustomColours is a FrontendService which is not implemented, but should not throw
            assertNotNull(handleCollectionPostRequest("saveCustomColours", byteArrayOf()))
        }

    /**
     * Auto-generated list of all TypeScript funcs created & packaged during backend build
     */
    private val typescriptFunctionsUsedByBackend: List<String> =
        InputStreamReader(targetContext.assets.open("backend/ts_funcs.txt")).use {
            it.readLines().also { lines ->
                assertThat("Stored Typescript functions", lines, not(empty()))
            }
        }
}
