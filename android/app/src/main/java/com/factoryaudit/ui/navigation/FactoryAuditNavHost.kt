package com.factoryaudit.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.factoryaudit.ui.admin.AdminLoginScreen
import com.factoryaudit.ui.admin.ChangePinScreen
import com.factoryaudit.ui.audit.AuditLogScreen
import com.factoryaudit.ui.clients.ClientDetailScreen
import com.factoryaudit.ui.clients.ClientFormScreen
import com.factoryaudit.ui.clients.ClientListScreen

@Composable
fun FactoryAuditNavHost() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = NavRoutes.CLIENT_LIST,
    ) {
        composable(NavRoutes.CLIENT_LIST) {
            ClientListScreen(
                onNavigateToAdminLogin = { navController.navigate(NavRoutes.ADMIN_LOGIN) },
                onNavigateToAuditLog = { navController.navigate(NavRoutes.AUDIT_LOG) },
                onNavigateToDetail = { id -> navController.navigate(NavRoutes.clientDetail(id)) },
                onNavigateToAddClient = { navController.navigate(NavRoutes.clientForm()) },
                onNavigateToChangePin = { navController.navigate(NavRoutes.CHANGE_PIN) },
            )
        }

        composable(
            route = NavRoutes.CLIENT_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) {
            ClientDetailScreen(
                onBack = { navController.popBackStack() },
                onEditClient = { id -> navController.navigate(NavRoutes.clientForm(id)) },
            )
        }

        composable(
            route = NavRoutes.CLIENT_FORM,
            arguments = listOf(
                navArgument("id") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) {
            ClientFormScreen(
                onBack = { navController.popBackStack() },
                onSaved = { savedId ->
                    navController.popBackStack()
                    navController.navigate(NavRoutes.clientDetail(savedId)) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(NavRoutes.AUDIT_LOG) {
            AuditLogScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(NavRoutes.ADMIN_LOGIN) {
            AdminLoginScreen(
                onBack = { navController.popBackStack() },
                onAuthenticated = { navController.popBackStack() },
            )
        }

        composable(NavRoutes.CHANGE_PIN) {
            ChangePinScreen(
                onBack = { navController.popBackStack() },
                onPinChanged = { navController.popBackStack() },
            )
        }
    }
}
