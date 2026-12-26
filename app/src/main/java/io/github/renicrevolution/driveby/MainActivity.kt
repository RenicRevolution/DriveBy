package io.github.renicrevolution.driveby

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.EXTRA_INITIAL_URI
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat

private val Light = lightColorScheme(
    primary = Color(0xFFAC4964), onPrimary = Color.White,
    primaryContainer = Color(0xFFF9ECF0), onPrimaryContainer = Color(0xFF903750),
    background = Color.White, surface = Color.White, surfaceContainer = Color(0xFFFAF8F9),
    onSurface = Color(0xFF281F23), onBackground = Color(0xFF281F23),
    onSurfaceVariant = Color(0xFF70636A), outlineVariant = Color(0xFFEBE4E7)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF919DC7), onPrimary = Color(0xFF19181E),
    primaryContainer = Color(0xFF292B38), onPrimaryContainer = Color(0xFFB6C3F0),
    background = Color(0xFF19181E), surface = Color(0xFF19181E), surfaceContainer = Color(0xFF201F26),
    onSurface = Color(0xFFF5F4FA), onBackground = Color(0xFFF5F4FA),
    onSurfaceVariant = Color(0xFFA2A5AF), outlineVariant = Color(0xFF32313A)
)

class MainActivity : ComponentActivity() {
    private val library by viewModels<Library>()
    private val drive get() = (application as DriveByApp).drive
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receiveShare(intent)
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        setContent {
            val systemDark = isSystemInDarkTheme()
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", systemDark)) }
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) Dark else Light) {
                DriveBy(library, drive) {
                    dark = !dark
                    prefs.edit().putBoolean("dark", dark).apply()
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShare(intent)
    }

    private fun receiveShare(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        val clip = intent.clipData
        val shared = if (uris.isNotEmpty() || clip == null) uris
            else (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        library.enqueueShare(shared)
    }

}

private enum class Page(val title: Int, val icon: ImageVector) {
    Home(R.string.home, Icons.Outlined.Home),
    Device(R.string.device, Symbols.phone),
    Drive(R.string.drive, Symbols.cloud),
    Offline(R.string.offline, Symbols.offline),
    Transfers(R.string.transfers, Symbols.transfer)
}

@Composable
private fun DriveBy(library: Library, drive: DriveModel, changeTheme: () -> Unit) {
    val state by library.state.collectAsState()
    val cloud by drive.state.collectAsState()
    val notificationContext = LocalContext.current
    val batch = cloud.batch
    var requestedNotification by rememberSaveable { mutableStateOf(false) }
    val notification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(cloud.transferring) {
        if (cloud.transferring && !requestedNotification && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(notificationContext, android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestedNotification = true
            notification.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val incoming by library.sharedUris.collectAsState()
    val context = LocalContext.current
    val palette = MaterialTheme.colorScheme
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var all by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var previous by rememberSaveable { mutableStateOf(Page.Home) }
    var choosingDestination by rememberSaveable { mutableStateOf(false) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        drive.consentResult(result.data.takeIf { result.resultCode == android.app.Activity.RESULT_OK })
    }
    LaunchedEffect(cloud.consent) {
        val pending = cloud.consent ?: return@LaunchedEffect
        drive.consumeConsent()
        try {
            consent.launch(IntentSenderRequest.Builder(pending).build())
        } catch (_: IllegalStateException) {
            drive.consentLaunchFailed()
        }
    }
    LaunchedEffect(incoming, state.busy) {
        if (incoming.isNotEmpty() && !state.busy) {
            if (page != Page.Transfers) previous = page
            choosingDestination = false
            all = false
            query = ""
            page = Page.Transfers
            library.selectShared()
        }
    }
    val scroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            val clip = data.clipData
            val uris = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                else listOfNotNull(data.data)
            if (uris.isNotEmpty()) {
                if (page != Page.Transfers) previous = page
                library.select(uris)
                page = Page.Transfers
            }
        }
    }
    val pin = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) library.select(listOf(it), true)
    }
    fun choose(folder: Entry? = null) {
        if (state.busy) return
        pick.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            if (folder != null) {
                val tree = Uri.parse(folder.uri)
                putExtra(EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
            }
        })
    }
    fun back() {
        if (all) { all = false; query = "" }
        else if (page == Page.Drive && choosingDestination) {
            choosingDestination = false
            page = Page.Transfers
        } else if (page == Page.Drive && cloud.path.size > 1 && !cloud.busy && cloud.connected) drive.up()
        else if (page == Page.Transfers) page = previous
        else page = Page.Home
    }
    BackHandler(all || page != Page.Home) { back() }
    LaunchedEffect(library) {
        library.notices.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    val visible = remember(state.files, all, query) { historyView(state.files, all, query) }
    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (all || page != Page.Home) IconButton(onClick = { back() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                }
                val title = when {
                    all -> stringResource(R.string.all_title)
                    page == Page.Home -> "DriveBy"
                    page == Page.Transfers && batch == null -> stringResource(R.string.preview)
                    else -> stringResource(page.title)
                }
                Text(title, Modifier.weight(1f).padding(start = 8.dp),
                    fontSize = if (!all && page == Page.Home) 30.sp else 21.sp, fontWeight = FontWeight.Bold)
                if (page == Page.Home && !all) IconButton(onClick = { all = true }) {
                    Icon(Icons.Outlined.Search, stringResource(R.string.search))
                }
                IconButton(onClick = changeTheme) {
                    Icon(Symbols.theme, stringResource(R.string.theme), tint = palette.primary)
                }
            }
        },
        bottomBar = {
            Column {
                if (!all && (page == Page.Home || page == Page.Device || page == Page.Transfers && batch == null)) {
                    val preview = page == Page.Transfers && state.selection.isNotEmpty()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (preview) {
                            OutlinedIconButton(onClick = { choose() }, enabled = !state.busy,
                                modifier = Modifier.size(54.dp)) {
                                Icon(Icons.Outlined.Add, stringResource(R.string.more))
                            }
                            Button(onClick = { if (drive.start(state.selection)) library.clearSelection() },
                                enabled = !state.busy && cloud.connected && !cloud.busy && cloud.destination.isNotEmpty(),
                                modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                                Text(stringResource(R.string.drive_upload))
                            }
                        } else {
                            Button(onClick = { choose() }, enabled = !state.busy,
                                modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                                Icon(Icons.Outlined.Add, null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.pick))
                            }
                        }
                    }
                }
                NavigationBar(containerColor = palette.surfaceContainer) {
                    Page.entries.forEach { tab ->
                        val label = stringResource(tab.title)
                        NavigationBarItem(selected = tab == page && !all,
                            onClick = {
                                if (tab == Page.Transfers && page != tab) previous = page
                                choosingDestination = false
                                all = false
                                query = ""
                                page = tab
                            },
                            icon = { Icon(tab.icon, null) },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = palette.primaryContainer,
                                selectedIconColor = palette.onPrimaryContainer,
                                selectedTextColor = palette.onPrimaryContainer))
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy || cloud.busy && (page == Page.Drive || page == Page.Transfers)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (all) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                singleLine = true, placeholder = { Text(stringResource(R.string.search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) })
            val listState = when {
                all -> historyScroll
                page == Page.Home -> scroll
                else -> rememberLazyListState()
            }
            LaunchedEffect(all, query) { if (all) historyScroll.scrollToItem(0) }
            LazyColumn(
                modifier = Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    if (page == Page.Home && !all && listState.canScrollForward) {
                        drawRect(Brush.verticalGradient(
                            listOf(Color.Transparent, palette.background),
                            startY = size.height - 28.dp.toPx(), endY = size.height
                        ))
                    }
                },
                state = listState,
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (!all && page == Page.Home && batch?.running == true) {
                    item { HomeUploadPanel(batch) { previous = page; page = Page.Transfers } }
                } else if (!all && page == Page.Home && state.selection.isNotEmpty()) {
                    item {
                        Surface(onClick = { previous = page; page = Page.Transfers },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            shape = RoundedCornerShape(20.dp), color = palette.primaryContainer) {
                            Column(Modifier.padding(16.dp)) {
                                Text(stringResource(R.string.selection), fontSize = 13.sp)
                                Text(state.selection.first().name, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (!all && page in listOf(Page.Home, Page.Device)) {
                    if (page == Page.Device) item { Info(R.string.device_info) }
                    item {
                        Section(stringResource(R.string.folders)) {
                            IconButton(onClick = { pin.launch(null) }, enabled = !state.busy) {
                                Icon(Icons.Outlined.Add, stringResource(R.string.pin), tint = palette.primary)
                            }
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
                            items(state.folders, key = { it.uri }) { folder ->
                                Folder(folder, { choose(folder) }, { library.forget(folder) })
                            }
                            if (state.folders.isEmpty()) item {
                                OutlinedButton(onClick = { pin.launch(null) }, enabled = !state.busy) {
                                    Icon(Symbols.folder, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.pin))
                                }
                            }
                        }
                    }
                }
                when {
                    all || page == Page.Home -> {
                        if (!all) item {
                            Section(stringResource(R.string.recent)) {
                                TextButton(onClick = { all = true }) {
                                    Text(stringResource(R.string.all), fontWeight = FontWeight.Bold)
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
                                }
                            }
                        }
                        if (visible.isEmpty() && !state.busy) item {
                            Info(if (query.isEmpty()) R.string.empty else R.string.none)
                        }
                        items(visible, key = { it.uri }) { file ->
                            FileRow(file, R.string.remove) { library.forget(file) }
                        }
                    }
                    page == Page.Transfers && batch != null -> {
                        item { TransferSettings(cloud, drive) }
                        item { DriveBatchHeader(cloud, batch, drive) }
                        itemsIndexed(batch.items, key = { _, item -> item.transferId }) { index, item ->
                            DriveUploadRow(item) { UploadActions(cloud, batch, index, drive) }
                        }
                    }
                    page == Page.Transfers -> {
                        item {
                            TransferSettings(cloud, drive)
                            DrivePreview(cloud, state.selection, drive) {
                                choosingDestination = true
                                page = Page.Drive
                            }
                        }
                        items(state.selection, key = { it.uri }) { file ->
                            FileRow(file, R.string.exclude) { library.exclude(file) }
                        }
                        transferHistory(cloud)
                    }
                    page == Page.Drive -> drivePage(cloud, drive) {
                        drive.chooseCurrentFolder()
                        if (!choosingDestination) previous = Page.Drive
                        choosingDestination = false
                        page = Page.Transfers
                    }
                    page == Page.Offline -> offlinePage(cloud, drive)
                }
            }
        }
    }
}

@Composable
internal fun Info(id: Int) {
    Text(stringResource(id), Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Section(title: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 16.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        action()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Folder(folder: Entry, open: () -> Unit, unpin: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.width(112.dp).combinedClickable(onClick = open, onLongClick = { menu = true }),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Symbols.folder, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.unpin)) }, onClick = { menu = false; unpin() })
        }
    }
}

@Composable
private fun FileRow(file: Entry, action: Int, remove: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val symbol = when {
        file.type == "application/pdf" -> Symbols.document
        file.type.startsWith("image/") -> Symbols.photo
        file.type.startsWith("video/") -> Symbols.video
        else -> Symbols.document
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).clickable {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(file.uri), file.type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(view)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_viewer, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.error, Toast.LENGTH_LONG).show()
        }
    }.padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = colors.primaryContainer, shape = RoundedCornerShape(12.dp)) {
            Icon(symbol, null, Modifier.padding(10.dp).size(28.dp), tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(file.size?.let { Formatter.formatFileSize(context, it) } ?: stringResource(R.string.unknown),
                fontSize = 13.sp, color = colors.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.menu))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(action)) }, onClick = { menu = false; remove() })
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 82.dp, end = 20.dp))
}
