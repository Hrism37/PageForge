package com.pageforge.pdf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pageforge.pdf.ui.dialogs.PasswordDialog
import com.pageforge.pdf.ui.reader.ReaderScreen
import com.pageforge.pdf.ui.reader.ReaderViewModel
import com.pageforge.pdf.ui.theme.PageForgeTheme

/**
 * Navigation is a plain state machine: the document lives in one shared
 * ReaderViewModel, and each feature screen edits it in place.
 */
private sealed interface Route {
    data object Library : Route
    data object Settings : Route
    data object Reader : Route
    data object Pages : Route
    data object Export : Route
    data object Security : Route
    data object Forms : Route
    data object Sign : Route
}

class MainActivity : ComponentActivity() {

    private var pendingUri by mutableStateOf<Uri?>(null)
    private var pendingPassword by mutableStateOf(false)

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            pendingUri = uri
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingUri = uriFrom(intent)
        setContent {
            PageForgeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val windowSize = calculateWindowSizeClass(this)
                    val wide = windowSize.widthSizeClass != WindowWidthSizeClass.Compact
                    PageForgeApp_(
                        wide = wide,
                        initialUri = pendingUri,
                        requestPicker = { runCatching { pickPdf.launch(arrayOf("application/pdf")) } },
                        onPickerFallback = { pendingPassword = it }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        uriFrom(intent)?.let { pendingUri = it }
    }

    private fun uriFrom(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            else -> null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageForgeApp_(
    wide: Boolean,
    initialUri: Uri?,
    requestPicker: () -> Unit,
    onPickerFallback: (Boolean) -> Unit
) {
    val reader: ReaderViewModel = viewModel()
    var route by remember { mutableStateOf<Route>(Route.Library) }
    var showPassword by remember { mutableStateOf(false) }
    var showUnsaved by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExit by remember { mutableStateOf<(() -> Unit)?>(null) }

    val exitReader: () -> Unit = {
        reader.closeQuietly()
        route = Route.Library
    }

    // Leaving with edits asks once; the save action routes through export.
    val requestExit: () -> Unit = {
        if (reader.dirty) {
            pendingExit = exitReader
            showUnsaved = true
        } else {
            exitReader()
        }
    }

    val open: (Uri) -> Unit = { uri ->
        lastUri = uri
        reader.open(uri)
        route = Route.Reader
        onPickerFallback(false)
    }

    androidx.compose.runtime.LaunchedEffect(initialUri) {
        if (initialUri != null && initialUri != lastUri) open(initialUri)
    }

    if (reader.state.error == "password" && !showPassword) showPassword = true

    when (route) {
        Route.Library -> com.pageforge.pdf.ui.library.LibraryScreen(
            wide = wide,
            requestPicker = requestPicker,
            onOpen = open,
            onOpenSettings = { route = Route.Settings }
        )
        Route.Settings -> com.pageforge.pdf.ui.settings.SettingsScreen(
            onBack = { route = Route.Library },
            onOpenDoc = open
        )
        Route.Reader -> ReaderScreen(
            vm = reader,
            wide = wide,
            onBack = requestExit,
            onOpenPages = { route = Route.Pages },
            onOpenExport = { route = Route.Export },
            onOpenSecurity = { route = Route.Security },
            onOpenForms = { route = Route.Forms },
            onOpenSign = { route = Route.Sign },
            onSave = { route = Route.Export }
        )
        Route.Pages -> com.pageforge.pdf.ui.pages.PagesScreen(
            vm = reader,
            wide = wide,
            onDone = { route = Route.Reader }
        )
        Route.Export -> com.pageforge.pdf.ui.export.ExportScreen(
            vm = reader,
            wide = wide,
            onDone = { route = Route.Reader }
        )
        Route.Security -> com.pageforge.pdf.ui.security.SecurityScreen(
            vm = reader,
            onDone = { route = Route.Reader }
        )
        Route.Forms -> com.pageforge.pdf.ui.forms.FormsScreen(
            vm = reader,
            wide = wide,
            onDone = { route = Route.Reader }
        )
        Route.Sign -> com.pageforge.pdf.ui.sign.SignScreen(
            vm = reader,
            onDone = { route = Route.Reader }
        )
    }

    BackHandler(enabled = route != Route.Library) {
        when (route) {
            Route.Reader -> requestExit()
            Route.Settings -> route = Route.Library
            else -> route = Route.Reader
        }
    }

    if (showUnsaved) {
        AlertDialog(
            onDismissRequest = { showUnsaved = false; pendingExit = null },
            title = { Text(stringResource(R.string.unsaved_changes)) },
            text = { Text(stringResource(R.string.unsaved_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showUnsaved = false
                    route = Route.Export
                    pendingExit = null
                }) { Text(stringResource(R.string.action_save_as)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showUnsaved = false
                        pendingExit = null
                    }) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(onClick = {
                        showUnsaved = false
                        pendingExit?.invoke()
                        pendingExit = null
                    }) { Text(stringResource(R.string.discard)) }
                }
            }
        )
    }

    if (showPassword) {
        PasswordDialog(
            onDismiss = {
                showPassword = false
                route = Route.Library
            },
            onConfirm = { pwd ->
                showPassword = false
                lastUri?.let { reader.open(it, pwd) }
            }
        )
    }
}
