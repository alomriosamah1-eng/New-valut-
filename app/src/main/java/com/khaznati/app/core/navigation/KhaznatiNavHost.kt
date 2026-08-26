package com.khaznati.app.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.khaznati.app.core.designsystem.component.KhaznatiBackground
import com.khaznati.app.core.session.SessionManager
import com.khaznati.app.feature.about.AboutScreen
import com.khaznati.app.feature.accounts.AccountEditScreen
import com.khaznati.app.feature.accounts.AccountsScreen
import com.khaznati.app.feature.documents.DocumentsScreen
import com.khaznati.app.feature.finance.FinanceScreen
import com.khaznati.app.feature.gate.GateScreen
import com.khaznati.app.feature.home.HomeScreen
import com.khaznati.app.feature.media.MediaScreen
import com.khaznati.app.feature.media.MediaViewerScreen
import com.khaznati.app.feature.notes.NoteEditScreen
import com.khaznati.app.feature.notes.NotesScreen
import com.khaznati.app.feature.onboarding.OnboardingScreen
import com.khaznati.app.feature.search.SearchScreen
import com.khaznati.app.feature.settings.SettingsScreen
import com.khaznati.app.feature.trash.TrashScreen
import com.khaznati.app.feature.unlock.RecoveryScreen
import com.khaznati.app.feature.unlock.ResetPinScreen
import com.khaznati.app.feature.unlock.UnlockScreen
import com.khaznati.app.feature.vaults.VaultsScreen

private val AUTH_ROUTES = setOf(
    Routes.GATE, Routes.ONBOARDING, Routes.CREATE_VAULT, Routes.VAULTS,
    Routes.UNLOCK, Routes.RECOVERY, Routes.RESET_PIN,
)

@Composable
fun KhaznatiNavHost(
    sessionManager: SessionManager,
    navController: NavHostController = rememberNavController(),
) {
    val unlockedVaultId by sessionManager.unlockedVaultId.collectAsState()

    // Global lock watchdog: whenever the session is wiped, kick any content route
    // back to the vault list. This is the single enforcement point for auto-lock.
    LaunchedEffect(unlockedVaultId) {
        if (unlockedVaultId == null) {
            val current = navController.currentDestination?.route
            if (current != null && current !in AUTH_ROUTES) {
                navController.navigate(Routes.VAULTS) {
                    popUpTo(Routes.GATE)
                    launchSingleTop = true
                }
            }
        }
    }

    KhaznatiBackground {
        NavHost(navController = navController, startDestination = Routes.GATE) {

            composable(Routes.GATE) {
                GateScreen(
                    onNoVaults = {
                        navController.navigate(Routes.ONBOARDING) { popUpTo(Routes.GATE) }
                    },
                    onLocked = {
                        navController.navigate(Routes.VAULTS) { popUpTo(Routes.GATE) }
                    },
                    onUnlocked = { vaultId ->
                        navController.navigate(Routes.home(vaultId)) { popUpTo(Routes.GATE) }
                    },
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    showWelcome = true,
                    onDone = {
                        navController.navigate(Routes.VAULTS) { popUpTo(Routes.GATE) }
                    },
                )
            }

            composable(Routes.CREATE_VAULT) {
                OnboardingScreen(
                    showWelcome = false,
                    onDone = { navController.popBackStack(Routes.VAULTS, inclusive = false) },
                )
            }

            composable(Routes.VAULTS) {
                VaultsScreen(
                    onUnlock = { vaultId -> navController.navigate(Routes.unlock(vaultId)) },
                    onCreateVault = { navController.navigate(Routes.CREATE_VAULT) },
                )
            }

            composable(
                route = Routes.UNLOCK,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) {
                UnlockScreen(
                    onUnlocked = { vaultId ->
                        sessionManager.onVaultUnlocked(vaultId)
                        navController.navigate(Routes.home(vaultId)) { popUpTo(Routes.VAULTS) }
                    },
                    onRecovery = { vaultId -> navController.navigate(Routes.recovery(vaultId)) },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.RECOVERY,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) {
                RecoveryScreen(
                    onVerified = { vaultId ->
                        sessionManager.onVaultUnlocked(vaultId)
                        navController.navigate(Routes.resetPin(vaultId)) { popUpTo(Routes.VAULTS) }
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.RESET_PIN,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) {
                ResetPinScreen(
                    onDone = { vaultId ->
                        navController.navigate(Routes.home(vaultId)) { popUpTo(Routes.VAULTS) }
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.HOME,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                HomeScreen(
                    vaultId = vaultId,
                    onNavigate = { route -> navController.navigate(route) },
                    onLock = { sessionManager.lock() },
                )
            }

            composable(
                route = Routes.MEDIA,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                MediaScreen(
                    vaultId = vaultId,
                    onBack = { navController.popBackStack() },
                    onOpenItem = { itemId -> navController.navigate(Routes.viewer(vaultId, itemId)) },
                )
            }

            composable(
                route = Routes.VIEWER,
                arguments = listOf(
                    navArgument("vaultId") { type = NavType.LongType },
                    navArgument("itemId") { type = NavType.LongType },
                ),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                val itemId = entry.arguments?.getLong("itemId") ?: -1L
                MediaViewerScreen(
                    vaultId = vaultId,
                    initialItemId = itemId,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.NOTES,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                NotesScreen(
                    vaultId = vaultId,
                    onBack = { navController.popBackStack() },
                    onEditNote = { noteId -> navController.navigate(Routes.noteEdit(vaultId, noteId)) },
                )
            }

            composable(
                route = Routes.NOTE_EDIT,
                arguments = listOf(
                    navArgument("vaultId") { type = NavType.LongType },
                    navArgument("noteId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                val noteId = entry.arguments?.getLong("noteId") ?: -1L
                NoteEditScreen(
                    vaultId = vaultId,
                    noteId = noteId,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.DOCUMENTS,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                DocumentsScreen(vaultId = vaultId, onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.ACCOUNTS,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                AccountsScreen(
                    vaultId = vaultId,
                    onBack = { navController.popBackStack() },
                    onEditAccount = { id -> navController.navigate(Routes.accountEdit(vaultId, id)) },
                )
            }

            composable(
                route = Routes.ACCOUNT_EDIT,
                arguments = listOf(
                    navArgument("vaultId") { type = NavType.LongType },
                    navArgument("accountId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                val accountId = entry.arguments?.getLong("accountId") ?: -1L
                AccountEditScreen(
                    vaultId = vaultId,
                    accountId = accountId,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.FINANCE,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                FinanceScreen(vaultId = vaultId, onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.SEARCH,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                SearchScreen(
                    vaultId = vaultId,
                    onBack = { navController.popBackStack() },
                    onOpenMedia = { id -> navController.navigate(Routes.viewer(vaultId, id)) },
                    onOpenNote = { id -> navController.navigate(Routes.noteEdit(vaultId, id)) },
                    onOpenAccount = { id -> navController.navigate(Routes.accountEdit(vaultId, id)) },
                    onOpenDocuments = { navController.navigate(Routes.documents(vaultId)) },
                    onOpenFinance = { navController.navigate(Routes.finance(vaultId)) },
                )
            }

            composable(
                route = Routes.TRASH,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                TrashScreen(vaultId = vaultId, onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.SETTINGS,
                arguments = listOf(navArgument("vaultId") { type = NavType.LongType }),
            ) { entry ->
                val vaultId = entry.arguments?.getLong("vaultId") ?: -1L
                SettingsScreen(
                    vaultId = vaultId,
                    onBack = { navController.popBackStack() },
                    onAbout = { navController.navigate(Routes.ABOUT) },
                    onLock = { sessionManager.lock() },
                )
            }

            composable(Routes.ABOUT) {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
