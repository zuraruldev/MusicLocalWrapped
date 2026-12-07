package com.zuraruldev.mikusongstracker.ui.wrapped

import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WrappedPosterScreenTest {

    @Test
    fun posterShareReadyDispatchesImmediatelyWhilePosterSavedSnackbarIsShowing() {
        runBlocking {
        val events = Channel<WrappedUiEvent>(Channel.BUFFERED)
        val snackbarHostState = SnackbarHostState()
        val launchedShares = mutableListOf<WrappedUiEvent.PosterShareReady>()
        var shareLaunchResult = true

        val collectorJob = launch {
            collectWrappedPosterEvents(
                events = events.receiveAsFlow(),
                snackbarHostState = snackbarHostState,
                launchShareChooser = { event ->
                    launchedShares += event
                    shareLaunchResult
                },
            )
        }

        // Emit PosterSaved; showSnackbar suspends awaiting dismissal in a child coroutine.
        events.trySend(
            WrappedUiEvent.PosterSaved(
                uri = Uri.parse("content://media/external/images/media/1"),
                year = 2026,
            ),
        )
        repeat(3) { yield() }
        assertEquals(
            "Saved 2026 Wrapped poster to Pictures/MikuSongsTracker",
            snackbarHostState.currentSnackbarData?.visuals?.message,
        )

        // Emit PosterShareReady while the Saved snackbar is still actively showing (undismissed).
        val shareUri = Uri.parse("content://com.zuraruldev.mikusongstracker.fileprovider/wrapped/poster.png")
        events.trySend(WrappedUiEvent.PosterShareReady(uri = shareUri, year = 2026))
        repeat(3) { yield() }

        assertEquals(1, launchedShares.size)
        assertEquals(shareUri, launchedShares.single().uri)

        // When no share target handles the chooser, active snackbar is dismissed and replaced immediately.
        shareLaunchResult = false
        events.trySend(WrappedUiEvent.PosterShareReady(uri = shareUri, year = 2026))
        repeat(5) { yield() }

        assertNotNull(snackbarHostState.currentSnackbarData)
        assertEquals(
            "No app available to share images",
            snackbarHostState.currentSnackbarData?.visuals?.message,
        )

        snackbarHostState.currentSnackbarData?.dismiss()
        collectorJob.cancel()
        events.close()
        }
    }
}
