package app.notes.secret.cwp.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import app.notes.secret.cwp.drive.auth.DriveAuthManager
import app.notes.secret.cwp.notes.NotesViewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

private enum class Tab { Home, Folders, Favorites, More }

private const val NO_ACCOUNT = "Sign-in isn't set up in this build yet."

/** Root of the app: editor, note details, overlay screens, or the main shell (drawer + glass tab bar). */
@Composable
fun NotesApp(vm: NotesViewModel, auth: DriveAuthManager) {
    val context = LocalContext.current
    val draft by vm.draft.collectAsState()
    val viewingId by vm.viewingId.collectAsState()
    val themeMode by vm.settings.themeMode.collectAsState()
    val fontSize by vm.settings.fontSize.collectAsState()
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var tabName by rememberSaveable { mutableStateOf(Tab.Home.name) }
    val tab = Tab.valueOf(tabName)
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }

    NotesTheme(themeMode, fontSize) {
        Box(modifier = Modifier.fillMaxSize().background(screenBrush())) {
            val currentOverlay = overlay
            when {
                draft != null -> EditorScreen(vm)
                viewingId != null -> DetailScreen(vm)
                currentOverlay != null -> OverlayHost(currentOverlay, vm, auth, onClose = { overlay = null }, onOpen = { overlay = it }, toast = toast)
                else -> MainShell(vm, auth, tab, onTab = { tabName = it.name }, onOpen = { overlay = it }, toast = toast)
            }
        }
    }
}

@Composable
private fun OverlayHost(
    key: String,
    vm: NotesViewModel,
    auth: DriveAuthManager,
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    toast: (String) -> Unit,
) {
    BackHandler(onBack = onClose)
    val notes by vm.allNotes.collectAsState()
    Box(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        when {
            key == "drive" -> DriveScreen(auth, onClose)
            key == "fingerprint" -> FingerprintScreen(onClose)
            key == "profile" -> ProfileScreen(
                vm = vm,
                onBack = onClose,
                onEdit = { onOpen("profile_edit") },
                onPrivacy = { onOpen("privacy") },
                onDrive = { onOpen("drive") },
                onHelp = { onOpen("help") },
                onChangePassword = { toast(NO_ACCOUNT) },
                onLogout = { toast(NO_ACCOUNT) },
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
    toast: (String) -> Unit,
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
            "switch", "logout" -> toast(NO_ACCOUNT)
        }
    }

    val tabs = remember {
        listOf(
            GlassTab("Home", Icons.Outlined.Home, Icons.Filled.Home),
            GlassTab("Folders", Icons.Outlined.Folder, Icons.Filled.Folder),
            GlassTab("Favorites", Icons.Outlined.StarBorder, Icons.Filled.Star),
            GlassTab("More", Icons.Outlined.Menu, Icons.Filled.Menu),
        )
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

            if (tab == Tab.Home) {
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
                tabs = tabs,
                selectedIndex = tab.ordinal,
                onSelect = { onTab(Tab.entries[it]) },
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
                DrawerItem("fingerprint", "Fingerprint", Icons.Outlined.Fingerprint, selected, onNavigate)
                HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                DrawerItem("drive", "Cloud & Backup", Icons.Outlined.Cloud, selected, onNavigate)
                DrawerItem("settings", "Settings", Icons.Outlined.Settings, selected, onNavigate)
                DrawerItem("help", "Help & Support", Icons.Outlined.SupportAgent, selected, onNavigate)
                DrawerItem("about", "About App", Icons.Outlined.Info, selected, onNavigate)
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
