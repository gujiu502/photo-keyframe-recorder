package com.eva.feature_recordings.recordings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.eva.categories.domain.models.RecordingCategoryModel
import com.eva.feature_recordings.recordings.state.RecordingScreenEvent
import com.eva.feature_recordings.recordings.state.RecordingsSortInfo
import com.eva.feature_recordings.recordings.state.SelectableRecordings
import com.eva.feature_recordings.util.RecordingsPreviewFakes
import com.eva.ui.R
import com.eva.ui.navigation.LocalNavigateHome
import com.eva.ui.theme.RecorderAppTheme
import kotlinx.collections.immutable.ImmutableList
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecordingsInteractionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<RecordingScreenEvent>()
    private var navigatedHome = false

    private fun render(recordings: ImmutableList<SelectableRecordings>) {
        compose.setContent {
            RecorderAppTheme(darkTheme = true) {
                CompositionLocalProvider(LocalNavigateHome provides { navigatedHome = true }) {
                    RecordingsScreen(
                        isRecordingsLoaded = true,
                        selectedCategory = RecordingCategoryModel.ALL_CATEGORY,
                        sortInfo = RecordingsSortInfo(),
                        recordings = recordings,
                        categories = RecordingsPreviewFakes.FAKE_CATEGORIES_WITH_ALL_OPTION,
                        onScreenEvent = { events += it },
                        onRecordingSelect = {}
                    )
                }
            }
        }
    }

    @Test
    fun sortMenuOpensTheSheetAndSelectsAnOption() {
        render(RecordingsPreviewFakes.FAKE_VOICE_RECORDINGS_EMPTY)
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.menu_more_option)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.menu_option_sort_order)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.sort_options_title)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.sort_option_name)).performClick()
        compose.runOnIdle { assertTrue(events.any { it is RecordingScreenEvent.OnSortOptionChange }) }
    }

    @Test
    fun backClearsSelectionWithoutLeavingLibrary() {
        render(RecordingsPreviewFakes.FAKE_VOICE_RECORDINGS_SELECTED)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertTrue(RecordingScreenEvent.OnUnSelectAllRecordings in events)
            assertFalse(navigatedHome)
        }
    }
}
