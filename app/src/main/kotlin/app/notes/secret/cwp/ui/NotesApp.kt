package app.notes.secret.cwp.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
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
import app.notes.secret.cwp.notes.HomeFilter
import app.notes.secret.cwp.notes.NotesViewModel
import kotlinx.coroutines.launch

private enum class Tab { Home, Folders, Favorites, Settings }

/** Root of the app: picks between editor, detail, overlay screens and the main shell (drawer + bottom tabs). */
@Composable
fun NotesApp(vm: NotesViewModel, auth: DriveAuthManager) {
    val draft by vm.draft.collectAsState()
    val viewingId by vm.viewingId.collectAsState()
    val themeMode by vm.settings.themeMode.collectAsState()
    val fontSize by vm.settings.fontSize.collectAsState()
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var tabName by rememberSaveable { mutableStateOf(Tab.Home.name) }
    val tab = Tab.valueOf(tabName)

    NotesTheme(themeMode, fontSize) {
        Box(modifier = Modifier.fillMaxSize().background(screenBrush())) {
            val currentOverlay = overlay
            when {
                draft != null -> EditorScreen(vm)
                viewingId != null -> DetailScreen(vm)
                currentOverlay != null -> OverlayHost(currentOverlay, vm, auth, onClose = { overlay = null }, onOpenFolder = { overlay = "folder:$it" })
                else -> MainShell(vm, auth, tab, onTab = { tabName = it.name }, onOverlay = { overlay = it })
            }
        }
    }
}

@Composable
private fun OverlayHost(key: String, vm: NotesViewModel, auth: DriveAuthManager, onClose: () -> Unit, onOpenFolder: (String) -> Unit) {
    BackHandler(onBack = onClose)
    val notes by vm.allNotes.collectAsState()
    Box(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        when {
            key == "drive" -> DriveScreen(auth, onClose)
            key == "profile" -> ProfileScreen(vm, onClose)
            key == "privacy" -> PrivacyScreen(onClose)
            key == "trash" -> SimpleListScreen(
                title = "Recently Deleted",
                subtitle = "Open a note to restore it or delete it forever.",
                notes = notes.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt },
                vm = vm,
                emptyText = "Trash is empty.",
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
private fun MainShell(vm: NotesViewModel, auth: DriveAuthManager, tab: Tab, onTab: (Tab) -> Unit, onOverlay: (String) -> Unit) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val filter by vm.filter.collectAsState()
    val favorites by vm.favoriteNotes.collectAsState()

    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = tab != Tab.Home && !drawerState.isOpen) { onTab(Tab.Home) }

    val selectedKey = when (tab) {
        Tab.Home -> when (filter) { HomeFilter.Pinned -> "pinned"; HomeFilter.Archived -> "archived"; else -> "home" }
        Tab.Folders -> "folders"
        Tab.Favorites -> "favorites"
        Tab.Settings -> "settings"
    }

    fun navigate(key: String) {
        scope.launch { drawerState.close() }
        when (key) {
            "home" -> onTab(Tab.Home)
            "all" -> { vm.setFilter(HomeFilter.All); onTab(Tab.Home) }
            "favorites" -> onTab(Tab.Favorites)
            "pinned" -> { vm.setFilter(HomeFilter.Pinned); onTab(Tab.Home) }
            "archived" -> { vm.setFilter(HomeFilter.Archived); onTab(Tab.Home) }
            "folders" -> onTab(Tab.Folders)
            "settings" -> onTab(Tab.Settings)
            "trash", "drive", "profile", "privacy" -> onOverlay(key)
            "logout" -> Toast.makeText(context, "Sign-in isn't set up in this build yet.", Toast.LENGTH_SHORT).show()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { DrawerContent(vm, auth, selectedKey, ::navigate) },
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    TabItem(tab == Tab.Home, "Home", Icons.Outlined.Home, Icons.Filled.Home) { onTab(Tab.Home) }
                    TabItem(tab == Tab.Folders, "Folders", Icons.Outlined.Folder, Icons.Filled.Folder) { onTab(Tab.Folders) }
                    TabItem(tab == Tab.Favorites, "Favorites", Icons.Outlined.StarBorder, Icons.Filled.Star) { onTab(Tab.Favorites) }
                    TabItem(tab == Tab.Settings, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings) { onTab(Tab.Settings) }
                }
            },
            floatingActionButton = {
                if (tab == Tab.Home) {
                    FloatingActionButton(
                        onClick = { vm.newNote() },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White,
                        shape = CircleShape,
                    ) { Icon(Icons.Outlined.Add, contentDescription = "New note", modifier = Modifier.size(28.dp)) }
                }
            },
        ) { padding ->
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    Tab.Home -> HomeScreen(vm, onMenu = { scope.launch { drawerState.open() } }, onProfile = { onOverlay("profile") })
                    Tab.Folders -> FoldersScreen(vm, onOpenFolder = { onOverlay("folder:$it") })
                    Tab.Favorites -> SimpleListScreen("Favorites", favorites, vm, "No favorite notes yet.\nOpen a note and add it to favorites.", onBack = null)
                    Tab.Settings -> SettingsScreen(vm, auth, onProfile = { onOverlay("profile") }, onDrive = { onOverlay("drive") })
                }
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(selected: Boolean, label: String, icon: ImageVector, selectedIcon: ImageVector, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(if (selected) selectedIcon else icon, contentDescription = label) },
        label = { Text(label, fontSize = 12.sp) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

// ---- navigation drawer ------------------------------------------------------------------------------------------

@Composable
private fun DrawerContent(vm: NotesViewModel, auth: DriveAuthManager, selected: String, onNavigate: (String) -> Unit) {
    val name by vm.settings.userName.collectAsState()
    val email by vm.settings.userEmail.collectAsState()
    val drive by auth.state.collectAsState()

    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onNavigate("profile") }.padding(horizontal = 20.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(name, 64.dp)
                Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onBackground)
                    if (email.isNotBlank()) Text(email, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Outlined.Edit, contentDescription = "Edit profile", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            DrawerItem("home", "Home", Icons.Outlined.Home, selected, onNavigate)
            DrawerItem("all", "All Notes", Icons.Outlined.Description, selected, onNavigate)
            DrawerItem("favorites", "Favorites", Icons.Outlined.StarBorder, selected, onNavigate)
            DrawerItem("pinned", "Pinned", Icons.Outlined.PushPin, selected, onNavigate)
            DrawerItem("archived", "Archived", Icons.Outlined.Archive, selected, onNavigate)
            DrawerItem("trash", "Recently Deleted", Icons.Outlined.Delete, selected, onNavigate)
            DrawerItem("folders", "Folders", Icons.Outlined.Folder, selected, onNavigate)
            HorizontalDivider(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            NavigationDrawerItem(
                label = {
                    Column {
                        Text("Google Drive", fontWeight = FontWeight.Medium)
                        Text(
                            if (drive is app.notes.secret.cwp.drive.auth.DriveConnectionState.Connected) "Connected" else "Backup & Sync",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                selected = false,
                onClick = { onNavigate("drive") },
                icon = { DriveLogo(Modifier.size(24.dp)) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            DrawerItem("settings", "Settings", Icons.Outlined.Settings, selected, onNavigate)
            DrawerItem("profile", "Profile", Icons.Outlined.Person, selected, onNavigate)
            DrawerItem("privacy", "Privacy & Security", Icons.Outlined.Lock, selected, onNavigate)
            NavigationDrawerItem(
                label = { Text("Logout", color = MaterialTheme.colorScheme.error) },
                selected = false,
                onClick = { onNavigate("logout") },
                icon = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun DrawerItem(key: String, label: String, icon: ImageVector, selected: String, onNavigate: (String) -> Unit) {
    NavigationDrawerItem(
        label = { Text(label, fontWeight = FontWeight.Medium) },
        selected = key == selected,
        onClick = { onNavigate(key) },
        icon = { Icon(icon, contentDescription = null) },
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedContainerColor = Color.Transparent,
        ),
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
