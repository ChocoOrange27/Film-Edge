package io.github.chocoorange27.filmedge

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import io.github.chocoorange27.filmedge.data.ExportedPhoto
import io.github.chocoorange27.filmedge.ui.StudioScreen
import io.github.chocoorange27.filmedge.ui.StudioViewModel
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: StudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The darkroom is dark from the first frame: both system bars are
        // transparent and the window background is already the canvas colour.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { FilmEdgeApp() }
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    @androidx.compose.runtime.Composable
    private fun FilmEdgeApp() {
        val pickPhotos = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(),
        ) { uris -> viewModel.importPhotos(uris, copyToCache = false) }

        val pickFolder = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> uri?.let { viewModel.importFolder(it) } }

        val pickExportFolder = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> uri?.let { takeExportFolder(it) } }

        FilmEdgeTheme {
            StudioScreen(
                viewModel = viewModel,
                onPickPhotos = {
                    pickPhotos.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onPickFolder = { pickFolder.launch(null) },
                onPickExportFolder = { pickExportFolder.launch(null) },
                onShare = { exported -> startIntent(viewModel.buildShareIntent(exported)) },
                onView = { exported -> startIntent(viewModel.buildViewIntent(exported)) },
            )
        }
    }

    private fun startIntent(intent: Intent?) {
        if (intent == null) return
        runCatching { startActivity(intent) }
    }

    /**
     * A shared photo arrives with a transient grant, so the export folder is the
     * only thing worth persisting here: without `takePersistableUriPermission`
     * the tree would stop working after a reboot.
     */
    private fun takeExportFolder(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        viewModel.setExportFolder(uri, readableFolderLabel(uri))
    }

    /** The last path segment of a tree URI, decoded for display. */
    private fun readableFolderLabel(uri: Uri): String {
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        val raw = documentId?.substringAfterLast(':') ?: uri.lastPathSegment.orEmpty()
        return runCatching { Uri.decode(raw) }.getOrDefault(raw).ifBlank { "自定义文件夹" }
    }

    /**
     * Handles `ACTION_SEND` and `ACTION_SEND_MULTIPLE`. A shared URI's grant
     * ends with the activity, so the bytes are copied into the cache first.
     */
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.parcelableUri(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                intent.parcelableUriList(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        if (uris.isEmpty()) return
        viewModel.importPhotos(uris, copyToCache = true)
    }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableUri(key: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(key, Uri::class.java)
        } else {
            getParcelableExtra(key) as? Uri
        }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableUriList(key: String): List<Uri>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(key, Uri::class.java)
        } else {
            getParcelableArrayListExtra<Uri>(key)
        }
}
