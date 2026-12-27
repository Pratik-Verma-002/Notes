package app.notes.secret.cwp.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.notes.secret.cwp.AppGraph
import app.notes.secret.cwp.auth.Account
import app.notes.secret.cwp.auth.AuthException
import app.notes.secret.cwp.auth.AuthState
import app.notes.secret.cwp.auth.AuthViewModel
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.notes.NotesViewModel
import app.notes.secret.cwp.privatespace.PinStore
import app.notes.secret.cwp.splash.LaunchLoadingScreen
import app.notes.secret.cwp.splash.VideoSplash
import app.notes.secret.cwp.update.AppUpdater
import app.notes.secret.cwp.update.UpdateState
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode
import app.notes.secret.cwp.ui.auth.AuthFlow
import app.notes.secret.cwp.ui.glass.AppToastHost
import app.notes.secret.cwp.ui.glass.AppToastState
import app.notes.secret.cwp.ui.glass.LocalAppToast
import app.notes.secret.cwp.ui.glass.ToastKind
import app.notes.secret.cwp.ui.chat.PrivateSpaceHost
import app.notes.secret.cwp.ui.privatespace.PinFlowScreen
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Tab { Home, Folders, Favorites, More }

private fun tabForId(id: String): Tab? = when (id) {
    "home" -> Tab.Home
    "folders" -> Tab.Folders
    "favorites" -> Tab.Favorites
    "more" -> Tab.More
    else -> null
}

/** Keeps status/navigation bar icons readable for the in-app theme (Light or Dark), not the phone's system theme. */
@Composable
private fun ApplySystemBars(dark: Boolean) {
    val activity = LocalContext.current.findActivity() as? ComponentActivity
    DisposableEffect(activity, dark) {
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose { }
    }
}

/**
 * Entry point. Signed out: welcome / login / signup. Signed in: the Notes app, with data kept per account
 * (each account gets its own notes ViewModel and storage folder).
 */
@Composable
fun NotesRoot(graph: AppGraph, driveAuth: DriveAuthManager) {
    val ui by graph.ui.config.collectAsState()
    // Every screen reads the design from here: the cached (or built-in) design first, then remote updates as they arrive.
    CompositionLocalProvider(LocalUiConfig provides ui) { NotesRootContent(graph, driveAuth) }
}

private fun currentVersionCode(context: android.content.Context): Long =
    runCatching { PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)) }.getOrDefault(0L)

@Composable
private fun GateTheme(content: @Composable () -> Unit) {
    ApplySystemBars(dark = false)
    NotesTheme(ThemeMode.Light, FontSize.Medium, content)
}

@Composable
private fun NotesRootContent(graph: AppGraph, driveAuth: DriveAuthManager) {
    val authState by graph.auth.state.collectAsState()
    val ui = LocalUiConfig.current
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val uid = (authState as? AuthState.SignedIn)?.account?.uid
    // On launch: end the session if the account was deleted/disabled or its credentials expired (offline is ignored),
    // and start listening to the remote switches (maintenance, minimum version).
    LaunchedEffect(Unit) {
        graph.ops.start()
        graph.auth.validateSession()
    }
    // (Re)attach the remote design for this user: production for everyone, the test channel for registered test devices.
    LaunchedEffect(uid) {
        graph.ui.start(uid)
        graph.auth.refreshAdmin()
    }

    var splashDone by rememberSaveable { mutableStateOf(graph.splashShown || !ui.splash.enabled) }
    // Launch order: splash video (with sound) -> loading screen -> dashboard (or sign-in).
    // If the video can't play, the remote-configured BrandedSplash is shown instead.
    var videoSplashFailed by rememberSaveable { mutableStateOf(false) }
    var loadingDone by rememberSaveable { mutableStateOf(graph.splashShown) }
    var splashDark by remember { mutableStateOf(false) }
    if (!splashDone) {
        ApplySystemBars(dark = splashDark)
        if (!videoSplashFailed) {
            VideoSplash(onFinished = { splashDone = true }, onFailed = { videoSplashFailed = true }, onDarkChange = { splashDark = it })
        } else {
            BrandedSplash(ui.splash) { splashDone = true }
        }
        return
    }
    if (!loadingDone) {
        ApplySystemBars(dark = false)
        LaunchLoadingScreen()
        LaunchedEffect(Unit) {
            delay(900)
            graph.splashShown = true
            loadingDone = true
        }
        return
    }

    UpdateDialog()

    when (val s = authState) {
        is AuthState.SignedIn -> {
            val ops by graph.ops.state.collectAsState()
            val isAdmin by graph.auth.isAdmin.collectAsState()
            val versionCode = remember { currentVersionCode(context) }
            when {
                // Administrators can still open the app while maintenance mode is on, so they can verify their changes.
                ops.maintenance && !isAdmin -> GateTheme { MaintenanceScreen(ops.message) { graph.ops.refresh() } }
                ops.minVersionCode > versionCode -> GateTheme { UpdateRequiredScreen { graph.ops.refresh() } }
                else -> {
                    val vm: NotesViewModel = viewModel(
                        key = "notes-${s.account.uid}",
                        factory = viewModelFactory { initializer { NotesViewModel(app, s.account) } },
                    )
                    SignedInApp(vm, driveAuth, graph, s.account)
                }
            }
        }
        else -> {
            ApplySystemBars(dark = false)
            NotesTheme(ThemeMode.Light, FontSize.Medium) {
                val authVm: AuthViewModel = viewModel(factory = viewModelFactory { initializer { AuthViewModel(graph.auth) } })
                AuthFlow(authVm, firebaseConfigured = graph.auth.isConfigured)
            }
        }
    }
}

/** Signed-in app: editor, note details, overlay screens, or the main shell (drawer + glass tab bar). */
@Composable
private fun SignedInApp(vm: NotesViewModel, auth: DriveAuthManager, graph: AppGraph, account: Account) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    val draft by vm.draft.collectAsState()
    val viewingId by vm.viewingId.collectAsState()
    val themeMode by vm.settings.themeMode.collectAsState()
    val fontSize by vm.settings.fontSize.collectAsState()
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var tabName by rememberSaveable { mutableStateOf(Tab.Home.name) }
    // Offered right after opening the app (also after an update or reinstall), but never on top of an open note.
    var backupPrompt by rememberSaveable { mutableStateOf(!graph.backupPromptShown) }
    val tab = Tab.valueOf(tabName)
    val toastState = remember { AppToastState() }

    // Lets the Activity save a half-typed note when the app is backgrounded.
    DisposableEffect(vm) {
        graph.persistDraft = { vm.persistDraft() }
        onDispose { graph.persistDraft = null }
    }
    ApplySystemBars(dark = themeMode == ThemeMode.Dark)

    NotesTheme(themeMode, fontSize) {
      CompositionLocalProvider(LocalAppToast provides toastState) {
        Box(modifier = Modifier.fillMaxSize().background(screenBrush())) {
            val currentOverlay = overlay
            when {
                draft != null -> EditorScreen(vm)
                viewingId != null -> DetailScreen(vm)
                currentOverlay != null -> OverlayHost(
                    key = currentOverlay, vm = vm, auth = auth, graph = graph, account = account,
                    // Leaving any overlay clears the Private Space session, so it always needs fingerprint + passcode again.
                    onClose = { graph.privateSession.lock(); overlay = null },
                    onOpen = { overlay = it },
                    onChangePassword = {
                        scope.launch {
                            try {
                                graph.auth.sendPasswordReset(account.email)
                                toastState.show("Reset link sent to connected email", ToastKind.Success)
                            } catch (e: AuthException) {
                                toastState.show(e.message ?: "Couldn't send the reset link. Please try again.", ToastKind.Error)
                            }
                        }
                    },
                    onLogout = { confirmLogout = true },
                )
                else -> MainShell(vm, auth, tab, onTab = { tabName = it.name }, onOpen = { overlay = it }, onLogoutRequest = { confirmLogout = true })
            }
            if (confirmLogout) {
                AlertDialog(
                    onDismissRequest = { confirmLogout = false },
                    title = { Text("Log out?") },
                    text = { Text("You'll need to sign in again. Your notes stay on this phone and are there when you come back.") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmLogout = false
                            graph.privateSession.lock()
                            graph.auth.signOut()
                        }) { Text("Log out", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
                )
            }
            val update by AppUpdater.state.collectAsState()
            if (backupPrompt && update == UpdateState.None && draft == null && viewingId == null && overlay == null) {
                fun close() { backupPrompt = false; graph.backupPromptShown = true }
                BackupPrompt(auth, vm, account, onDismiss = { close() }, onRestore = { close(); overlay = "drive" })
            }
            AppToastHost(toastState)
        }
      }
    }
}

@Composable
private fun OverlayHost(
    key: String,
    vm: NotesViewModel,
    auth: DriveAuthManager,
    graph: AppGraph,
    account: Account,
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val pinStore = remember(account.uid) { PinStore(context, account.uid) }
    val flags = LocalUiConfig.current.flags
    val switchedOff = (key in setOf("fingerprint", "private_pin", "private") && !flags.privateSpace) || (key == "drive" && !flags.driveBackup)
    if (switchedOff) {
        LaunchedEffect(key) { onClose() }
        return
    }
    BackHandler(onBack = onClose)
    val notes by vm.allNotes.collectAsState()
    Box(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        when {
            key == "drive" -> DriveScreen(auth, vm, account, onClose)
            key == "fingerprint" -> FingerprintScreen(
                onBack = onClose,
                onVerified = { graph.privateSession.markBiometricPassed(); onOpen("private_pin") },
            )
            key == "private_pin" -> PinFlowScreen(
                store = pinStore, session = graph.privateSession, auth = graph.auth,
                onUnlocked = { onOpen("private") }, onCancel = onClose,
            )
            key == "private" -> PrivateSpaceHost(graph = graph, account = account, pinStore = pinStore, driveAuth = auth, onExit = onClose)
            key == "profile" -> ProfileScreen(
                vm = vm,
                onBack = onClose,
                onEdit = { onOpen("profile_edit") },
                onPrivacy = { onOpen("privacy") },
                onDrive = { onOpen("drive") },
                onHelp = { onOpen("help") },
                onChangePassword = onChangePassword,
                onLogout = onLogout,
            )
            key == "profile_edit" -> EditProfileScreen(vm, onClose = { onOpen("profile") })
            key == "privacy" -> PrivacyScreen(onClose)
            key == "help" -> HelpScreen(onClose)
            key == "about" -> AboutScreen(onClose)
            key == "trash" -> SimpleListScreen(
                title = "Trash",
                subtitle = "Open a note to restore it or delete it forever.",
                notes = notes.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt },
                vm = vm,
                emptyText = "Trash is empty.",
                onBack = onClose,
            )
            key == "archive" -> SimpleListScreen(
                title = "Archive",
                notes = notes.filter { it.deletedAt == null && it.archived }.sortedByDescending { it.updatedAt },
                vm = vm,
                emptyText = "Nothing archived.",
                onBack = onClose,
            )
            key.startsWith("folder:") -> {
                val folder = key.removePrefix("folder:")
                SimpleListScreen(
                    title = folder,
                    notes = notes.filter { it.deletedAt == null && it.folder.equals(folder, ignoreCase = true) }.sortedByDescending { it.updatedAt },
                    vm = vm,
                    emptyText = "No notes in this folder yet.",
                    onBack = onClose,
                )
            }
            else -> LaunchedEffect(key) { onClose() }
        }
    }
}

@Composable
private fun MainShell(
    vm: NotesViewModel,
    auth: DriveAuthManager,
    tab: Tab,
    onTab: (Tab) -> Unit,
    onOpen: (String) -> Unit,
    onLogoutRequest: () -> Unit,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val favorites by vm.favoriteNotes.collectAsState()

    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = tab != Tab.Home && !drawerState.isOpen) { onTab(Tab.Home) }

    val selectedKey = when (tab) {
        Tab.Home -> "home"
        Tab.Folders -> "folders"
        Tab.Favorites -> "favorites"
        Tab.More -> ""
    }

    fun navigate(key: String) {
        scope.launch { drawerState.close() }
        when (key) {
            "home" -> onTab(Tab.Home)
            "folders" -> onTab(Tab.Folders)
            "favorites" -> onTab(Tab.Favorites)
            "settings" -> onTab(Tab.More)
            "archive", "trash", "fingerprint", "drive", "profile", "help", "about" -> onOpen(key)
            "switch", "logout" -> onLogoutRequest()
        }
    }

    // Tabs (order, labels, icons, visibility) come from the remote configuration.
    val ui = LocalUiConfig.current
    val navItems = remember(ui.navigation.tabs) {
        ui.navigation.tabs.filter { it.visible }.mapNotNull { t -> tabForId(t.id)?.let { it to t } }
    }
    val glassTabs = remember(navItems) {
        navItems.map { (_, t) -> val (outlined, filled) = navIcons(t.icon); GlassTab(t.label, outlined, filled) }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { DrawerContent(vm, selectedKey, ::navigate) },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val background = MaterialTheme.colorScheme.background
            val backdrop = rememberLayerBackdrop {
                drawRect(background)
                drawContent()
            }

            Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop).statusBarsPadding()) {
                when (tab) {
                    Tab.Home -> HomeScreen(vm, onMenu = { scope.launch { drawerState.open() } })
                    Tab.Folders -> FoldersScreen(vm, onOpenFolder = { onOpen("folder:$it") })
                    Tab.Favorites -> SimpleListScreen("Favorites", favorites, vm, "No favorite notes yet.\nOpen a note and add it to favorites.", onBack = null)
                    Tab.More -> SettingsScreen(
                        vm, auth,
                        onProfile = { onOpen("profile") },
                        onPrivacy = { onOpen("privacy") },
                        onDrive = { onOpen("drive") },
                        onAbout = { onOpen("about") },
                    )
                }
            }

            if (tab == Tab.Home && ui.home.showFab) {
                FloatingActionButton(
                    onClick = { vm.newNote() },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 96.dp),
                ) { Icon(Icons.Outlined.Add, contentDescription = "New note", modifier = Modifier.size(28.dp)) }
            }

            GlassNavBar(
                backdrop = backdrop,
                tabs = glassTabs,
                selectedIndex = navItems.indexOfFirst { it.first == tab },
                onSelect = { i -> navItems.getOrNull(i)?.let { onTab(it.first) } },
                showLabels = ui.navigation.showLabels,
                solid = ui.navigation.style == "solid",
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

// ---- navigation drawer (matches the design: profile, menu, divider, account buttons) ----------------------------

@Composable
private fun DrawerContent(vm: NotesViewModel, selected: String, onNavigate: (String) -> Unit) {
    val profile by vm.settings.profile.collectAsState()
    val photo = rememberProfilePhoto(vm)
    val ui = LocalUiConfig.current
    val show = ui.visibility
    val flags = ui.flags

    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Column(modifier = Modifier.clickable { onNavigate("profile") }.padding(top = 16.dp, bottom = 16.dp, start = 4.dp)) {
                Avatar(profile.name, 80.dp, photo = photo)
                Text(profile.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 14.dp))
                if (profile.email.isNotBlank()) Text(profile.email, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                DrawerItem("home", "Home", Icons.Outlined.Home, selected, onNavigate)
                DrawerItem("folders", "Folders", Icons.Outlined.Folder, selected, onNavigate)
                DrawerItem("favorites", "Favorites", Icons.Outlined.StarBorder, selected, onNavigate)
                DrawerItem("archive", "Archive", Icons.Outlined.Archive, selected, onNavigate)
                DrawerItem("trash", "Trash", Icons.Outlined.Delete, selected, onNavigate)
                if (show.drawerFingerprint && flags.privateSpace) DrawerItem("fingerprint", "Fingerprint", Icons.Outlined.Fingerprint, selected, onNavigate)
                HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                if (show.drawerCloudBackup && flags.driveBackup) DrawerItem("drive", "Cloud & Backup", Icons.Outlined.Cloud, selected, onNavigate)
                DrawerItem("settings", "Settings", Icons.Outlined.Settings, selected, onNavigate)
                if (show.drawerHelp) DrawerItem("help", "Help & Support", Icons.Outlined.SupportAgent, selected, onNavigate)
                if (show.drawerAbout) DrawerItem("about", "About App", Icons.Outlined.Info, selected, onNavigate)
            }
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onNavigate("switch") },
                contentAlignment = Alignment.Center,
            ) { Text("Switch Account", fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface) }
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).height(48.dp).clip(RoundedCornerShape(14.dp))
                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .clickable { onNavigate("logout") },
                contentAlignment = Alignment.Center,
            ) { Text("Logout", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun DrawerItem(key: String, label: String, icon: ImageVector, selected: String, onNavigate: (String) -> Unit) {
    NavigationDrawerItem(
        label = { Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium) },
        selected = key == selected,
        onClick = { onNavigate(key) },
        icon = { Icon(icon, contentDescription = null) },
        shape = RoundedCornerShape(14.dp),
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedContainerColor = Color.Transparent,
            unselectedIconColor = MaterialTheme.colorScheme.onSurface,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.padding(vertical = 2.dp),
    )
}
