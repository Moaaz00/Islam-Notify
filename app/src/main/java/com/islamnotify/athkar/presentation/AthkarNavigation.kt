package com.islamnotify.athkar.presentation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.islamnotify.athkar.presentation.edit.AthkarEditScreen
import com.islamnotify.athkar.presentation.occasions.AthkarOccasionsScreen
import com.islamnotify.athkar.presentation.reader.AthkarReaderScreen
import com.islamnotify.common.Screen

/** Pushed athkar destinations; the tab root itself is hosted by the bottom-bar pager. */
fun NavGraphBuilder.athkarGraph(navController: NavController) {
    composable<Screen.AthkarOccasions> {
        AthkarOccasionsScreen(
            onBack = { navController.popBackStack() },
            onOpenList = { navController.navigate(Screen.AthkarList(it)) }
        )
    }
    composable<Screen.AthkarEdit> {
        AthkarEditScreen(
            onBack = { navController.popBackStack() },
            onListDeleted = { navController.popBackStack<Screen.Main>(inclusive = false) }
        )
    }
    composable<Screen.AthkarList> {
        AthkarReaderScreen(
            onBack = { navController.popBackStack() },
            onEdit = { navController.navigate(Screen.AthkarEdit(it)) }
        )
    }
}
