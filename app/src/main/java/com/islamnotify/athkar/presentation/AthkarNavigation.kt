package com.islamnotify.athkar.presentation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.islamnotify.athkar.presentation.edit.AthkarEditScreen
import com.islamnotify.athkar.presentation.home.AthkarHomeScreen
import com.islamnotify.athkar.presentation.occasions.AthkarOccasionsScreen
import com.islamnotify.athkar.presentation.reader.AthkarReaderScreen
import com.islamnotify.common.Screen

/** Every athkar destination; the tab root is [Screen.Athkar]. */
fun NavGraphBuilder.athkarGraph(navController: NavController) {
    composable<Screen.Athkar> {
        AthkarHomeScreen(
            onOpenList = { navController.navigate(Screen.AthkarList(it)) },
            onOpenOccasions = { navController.navigate(Screen.AthkarOccasions) },
            onListCreated = { navController.navigate(Screen.AthkarEdit(it)) }
        )
    }
    composable<Screen.AthkarOccasions> {
        AthkarOccasionsScreen(
            onBack = { navController.popBackStack() },
            onOpenList = { navController.navigate(Screen.AthkarList(it)) }
        )
    }
    composable<Screen.AthkarEdit> {
        AthkarEditScreen(
            onBack = { navController.popBackStack() },
            onListDeleted = { navController.popBackStack<Screen.Athkar>(inclusive = false) }
        )
    }
    composable<Screen.AthkarList> {
        AthkarReaderScreen(
            onBack = { navController.popBackStack() },
            onEdit = { navController.navigate(Screen.AthkarEdit(it)) }
        )
    }
}
