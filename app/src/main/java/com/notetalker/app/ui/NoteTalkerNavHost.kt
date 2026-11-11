package com.notetalker.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.notetalker.app.ui.editor.EditorScreen
import com.notetalker.app.ui.home.HomeScreen

@Composable
fun NoteTalkerNavHost(openNoteId: Long, onOpenNoteHandled: () -> Unit) {
    val nav = rememberNavController()

    LaunchedEffect(openNoteId) {
        if (openNoteId >= 0) {
            nav.navigate("note/$openNoteId") { launchSingleTop = true }
            onOpenNoteHandled()
        }
    }

    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpenNote = { nav.navigate("note/$it") },
                onNewNote = { nav.navigate("note/-1") },
            )
        }
        composable(
            route = "note/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) {
            EditorScreen(onBack = { nav.popBackStack() })
        }
    }
}
