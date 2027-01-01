package com.xfm.typecho.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xfm.typecho.AppContainer
import com.xfm.typecho.BuildConfig
import com.xfm.typecho.TypechoApp
import com.xfm.typecho.ui.update.UpdateDialog
import com.xfm.typecho.ui.update.UpdateViewModel
import com.xfm.typecho.util.openInstallPermissionSettings
import com.xfm.typecho.ui.detail.PostDetailScreen
import com.xfm.typecho.ui.detail.PostDetailViewModel
import com.xfm.typecho.ui.editor.EditorScreen
import com.xfm.typecho.ui.editor.EditorViewModel
import com.xfm.typecho.ui.posts.PostsScreen
import com.xfm.typecho.ui.posts.PostsViewModel
import com.xfm.typecho.ui.sites.SiteEditScreen
import com.xfm.typecho.ui.sites.SiteEditViewModel
import com.xfm.typecho.ui.sites.SitesScreen
import com.xfm.typecho.ui.sites.SitesViewModel

object Routes {
    const val SITES = "sites"
    const val SITE_EDIT = "site_edit?siteId={siteId}"
    const val POSTS = "posts/{siteId}"
    const val DETAIL = "detail/{siteId}/{postId}?status={status}"
    const val EDITOR = "editor/{siteId}?postId={postId}&status={status}"

    fun siteEdit(siteId: String?): String = "site_edit?siteId=${siteId.orEmpty()}"
    fun posts(siteId: String): String = "posts/$siteId"
    fun detail(siteId: String, postId: String, status: String? = null): String =
        "detail/$siteId/$postId?status=${status.orEmpty()}"
    fun editor(siteId: String, postId: String?, status: String? = null): String =
        "editor/$siteId?postId=${postId.orEmpty()}&status=${status.orEmpty()}"
}

@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM
): VM {
    val container = (LocalContext.current.applicationContext as TypechoApp).container
    return viewModel<VM>(
        key = key,
        factory = viewModelFactory { initializer { create(container) } }
    )
}

@Composable
fun AppNav() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val updateVm: UpdateViewModel = appViewModel {
        UpdateViewModel(it.updateChecker, it.appContext, BuildConfig.VERSION_CODE)
    }
    val updateState by updateVm.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { updateVm.autoCheck() }
    LaunchedEffect(updateState.toastMessage) {
        updateState.toastMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            updateVm.clearToast()
        }
    }

    NavHost(navController = navController, startDestination = Routes.SITES) {
        composable(Routes.SITES) {
            val vm: SitesViewModel = appViewModel { SitesViewModel(it.siteStore) }
            SitesScreen(
                vm = vm,
                onAdd = { navController.navigate(Routes.siteEdit(null)) },
                onEdit = { id -> navController.navigate(Routes.siteEdit(id)) },
                onOpen = { id -> navController.navigate(Routes.posts(id)) },
                onCheckUpdate = { updateVm.check(manual = true) },
                checkingUpdate = updateState.checking
            )
        }

        composable(
            route = Routes.SITE_EDIT,
            arguments = listOf(navArgument("siteId") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            val siteId = entry.arguments?.getString("siteId").orEmpty().ifBlank { null }
            val vm: SiteEditViewModel = appViewModel(key = "site-edit-${siteId ?: "new"}") {
                SiteEditViewModel(it.siteStore, it.api, siteId)
            }
            SiteEditScreen(vm = vm, onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.POSTS,
            arguments = listOf(navArgument("siteId") { type = NavType.StringType })
        ) { entry ->
            val siteId = entry.arguments?.getString("siteId").orEmpty()
            val vm: PostsViewModel = appViewModel(key = "posts-$siteId") {
                PostsViewModel(it.api, it.siteStore, siteId)
            }
            PostsScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenPost = { post -> navController.navigate(Routes.detail(siteId, post.id, post.status)) },
                onEditPost = { post -> navController.navigate(Routes.editor(siteId, post.id, post.status)) },
                onNewPost = { navController.navigate(Routes.editor(siteId, null, null)) }
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("siteId") { type = NavType.StringType },
                navArgument("postId") { type = NavType.StringType },
                navArgument("status") { type = NavType.StringType; defaultValue = "" }
            )
        ) { entry ->
            val siteId = entry.arguments?.getString("siteId").orEmpty()
            val postId = entry.arguments?.getString("postId").orEmpty()
            val status = entry.arguments?.getString("status").orEmpty().ifBlank { null }
            val vm: PostDetailViewModel = appViewModel(key = "detail-$siteId-$postId") {
                PostDetailViewModel(it.api, it.siteStore, siteId, postId, status)
            }
            PostDetailScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onEdit = {
                    val known = vm.state.value.post?.status ?: status
                    navController.navigate(Routes.editor(siteId, postId, known))
                },
                onDeleted = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.EDITOR,
            arguments = listOf(
                navArgument("siteId") { type = NavType.StringType },
                navArgument("postId") { type = NavType.StringType; defaultValue = "" },
                navArgument("status") { type = NavType.StringType; defaultValue = "" }
            )
        ) { entry ->
            val siteId = entry.arguments?.getString("siteId").orEmpty()
            val postId = entry.arguments?.getString("postId").orEmpty().ifBlank { null }
            val status = entry.arguments?.getString("status").orEmpty().ifBlank { null }
            val vm: EditorViewModel = appViewModel(key = "editor-$siteId-${postId ?: "new"}") {
                EditorViewModel(it.api, it.siteStore, it.appContext, siteId, postId, status)
            }
            EditorScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() }
            )
        }
    }

    UpdateDialog(
        vm = updateVm,
        onOpenInstallSettings = { openInstallPermissionSettings(context) }
    )
}
