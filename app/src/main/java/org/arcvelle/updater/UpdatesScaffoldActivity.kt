/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.arcvelle.updater

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.framework.compose.LocalNavController
import com.android.settingslib.spa.framework.compose.NavControllerWrapper
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import org.arcvelle.updater.controller.UpdaterController
import org.arcvelle.updater.data.Update
import org.arcvelle.updater.data.UpdateStatus
import org.arcvelle.updater.deviceinfo.DeviceInfoBanner
import org.arcvelle.updater.deviceinfo.actions.OptionList
import org.arcvelle.updater.preferences.PreferencesActivity
import org.arcvelle.updater.ui.UpdaterTheme
import org.arcvelle.updater.ui.tv.TvUpdatesScreen
import org.arcvelle.updater.ui.tv.isTelevision
import org.arcvelle.updater.updates.UpdateHero
import org.arcvelle.updater.updates.UpdateList
import org.arcvelle.updater.updates.action.AlertDialogState
import org.arcvelle.updater.updates.action.UpdateAction
import org.arcvelle.updater.updates.action.UpdateActionDialog
import org.arcvelle.updater.updates.action.UpdateActionHandler
import org.arcvelle.updater.updates.primaryUpdate
import org.arcvelle.updater.updates.state.UpdateItemState
import org.arcvelle.updater.updates.state.UpdateItemStateMapper
import org.arcvelle.updater.updatescheck.UpdatesCheckModel
import org.arcvelle.updater.updatescheck.UpdatesCheckState
import org.arcvelle.updater.updatescheck.UpdatesCheckUiState
import org.arcvelle.updater.updatescheck.formatLastCheckedText
import org.arcvelle.updater.updatescheck.rememberUpdatesCheckUiState

abstract class UpdatesScaffoldActivity : ComponentActivity() {
    private val viewModel by viewModels<UpdatesViewModel>()
    private var activeUpdaterController: UpdaterController? by mutableStateOf(null)
    private var controllerStateVersion: Int by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
    }

    protected fun setupCompose() {
        setContent {
            val navController = remember {
                object : NavControllerWrapper {
                    override fun navigate(route: String, popUpCurrent: Boolean) {}
                    override fun navigateBack() = finish()
                }
            }

            CompositionLocalProvider(LocalNavController provides navController) {
                UpdaterTheme {
                    val uiState by viewModel.uiState.collectAsState()
                    UpdatesScaffoldContent(
                        uiState = uiState,
                        updaterController = activeUpdaterController,
                        controllerStateVersion = controllerStateVersion,
                        onRefreshClick = { onRefreshClick() },
                        onLocalUpdateClick = { onLocalUpdateClick() },
                        onPreferencesClick = {
                            startActivity(
                                Intent(
                                    this@UpdatesScaffoldActivity,
                                    PreferencesActivity::class.java,
                                )
                            )
                        },
                        onControllerStateChanged = { notifyControllerStateChanged() },
                    )
                }
            }
        }
    }

    protected fun setUpdaterController(controller: UpdaterController?) {
        activeUpdaterController = controller
        notifyControllerStateChanged()
    }

    protected fun notifyControllerStateChanged() {
        controllerStateVersion++
    }

    open fun onRefreshClick() {}
    open fun onLocalUpdateClick() {}
    open fun exportUpdate(update: Update) {}
}

@Composable
private fun UpdatesScaffoldContent(
    uiState: UpdatesViewModel.UiState,
    updaterController: UpdaterController?,
    controllerStateVersion: Int,
    onRefreshClick: () -> Unit,
    onLocalUpdateClick: () -> Unit,
    onPreferencesClick: () -> Unit,
    onControllerStateChanged: () -> Unit,
) {
    val actionDialogState = remember { mutableStateOf<AlertDialogState?>(null) }

    if (isTelevision()) {
        val actionState = rememberUpdatesActionState(
            model = uiState.updatesCheckModel,
            updates = uiState.updates,
            updaterController = updaterController,
            controllerStateVersion = controllerStateVersion,
            showDialog = { actionDialogState.value = it },
            onControllerStateChanged = onControllerStateChanged,
        )
        TvUpdatesScreen(
            title = getTitleForUpdateStatus(uiState.updates),
            checkModel = uiState.updatesCheckModel,
            checkUiState = actionState.checkUiState,
            items = actionState.items,
            dialog = actionDialogState.value,
            onDismissDialog = { actionDialogState.value = null },
            onAction = actionState.onAction,
            onRefreshClick = onRefreshClick,
            onLocalUpdateClick = onLocalUpdateClick,
            onPreferencesClick = onPreferencesClick,
        )
        return
    }

    actionDialogState.value?.let { dialog ->
        UpdateActionDialog(
            dialog = dialog,
            onDismiss = { actionDialogState.value = null },
        )
    }

    // The hero already says what is happening, so the title stays the same.
    SettingsScaffold(title = stringResource(R.string.display_name)) { paddingValues ->
        val actionState = rememberUpdatesActionState(
            model = uiState.updatesCheckModel,
            updates = uiState.updates,
            updaterController = updaterController,
            controllerStateVersion = controllerStateVersion,
            showDialog = { actionDialogState.value = it },
            onControllerStateChanged = onControllerStateChanged,
        )
        UpdatesContent(
            paddingValues = paddingValues,
            checkModel = uiState.updatesCheckModel,
            checkState = actionState.checkUiState.displayedState,
            items = actionState.items,
            onAction = actionState.onAction,
            onRefreshClick = onRefreshClick,
            onLocalUpdateClick = onLocalUpdateClick,
            onPreferencesClick = onPreferencesClick,
        )
    }
}

/** The phone layout, or two panes next to each other when there is room. */
@Composable
internal fun UpdatesContent(
    paddingValues: PaddingValues,
    checkModel: UpdatesCheckModel,
    checkState: UpdatesCheckState,
    items: List<UpdateItemState>,
    onAction: (UpdateAction, String) -> Unit,
    onRefreshClick: () -> Unit,
    onLocalUpdateClick: () -> Unit,
    onPreferencesClick: () -> Unit,
    isWide: Boolean = isWideScreen(),
) {
    val context = LocalContext.current
    val current = items.primaryUpdate()
    val hero = @Composable {
        UpdateHero(
            item = current,
            checkModel = checkModel,
            checkState = checkState,
            onCheckClick = onRefreshClick,
            onAction = { action -> current?.let { onAction(action, it.downloadId) } },
        )
    }
    val details = @Composable {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            UpdateList(items = items.filter { it != current }, onAction = onAction)
            DeviceInfoBanner()
            OptionList(
                checkSummary = if (current == null) {
                    null
                } else {
                    when (checkState) {
                        UpdatesCheckState.Checking -> stringResource(R.string.checking_for_updates)
                        UpdatesCheckState.NoInternet ->
                            stringResource(R.string.check_your_internet_connection)
                        UpdatesCheckState.Error -> stringResource(R.string.updates_check_failed)
                        UpdatesCheckState.NotPublished -> stringResource(R.string.hero_not_published)
                        UpdatesCheckState.Idle ->
                            formatLastCheckedText(context, checkModel.lastCheckedTimestamp)
                    }
                },
                canCheck = checkModel.canCheckForUpdates,
                onCheckClick = onRefreshClick,
                onLocalUpdateClick = onLocalUpdateClick,
                onPreferencesClick = onPreferencesClick,
            )
        }
    }

    if (isWide) {
        Row(Modifier.fillMaxSize().padding(top = paddingValues.calculateTopPadding())) {
            listOf(hero, details).forEach { pane ->
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = paddingValues.calculateBottomPadding() + 16.dp),
                ) { pane() }
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues)
                .padding(bottom = 16.dp),
        ) {
            hero()
            details()
        }
    }
}

/** The update list's items and how to act on them, shared by the phone and TV layouts. */
private class UpdatesActionState(
    val items: List<UpdateItemState>,
    val checkUiState: UpdatesCheckUiState,
    val onAction: (UpdateAction, String) -> Unit,
)

@Composable
private fun rememberUpdatesActionState(
    model: UpdatesCheckModel,
    updates: List<Update>,
    updaterController: UpdaterController?,
    controllerStateVersion: Int,
    showDialog: (AlertDialogState) -> Unit,
    onControllerStateChanged: () -> Unit,
): UpdatesActionState {
    val context = LocalContext.current
    val activity = context as UpdatesScaffoldActivity
    val networkMonitor =
        remember { (context.applicationContext as UpdaterApplication).networkMonitor }
    val networkState by networkMonitor.networkState.collectAsState(
        initial = networkMonitor.currentNetworkState,
    )
    val userPreferencesRepository =
        remember { (context.applicationContext as UpdaterApplication).userPreferencesRepository }
    val streamUpdatesEnabled by userPreferencesRepository.streamUpdatesFlow.collectAsState(
        initial = true,
    )

    val updateItems = remember(
        updates,
        updaterController,
        networkState,
        streamUpdatesEnabled,
        controllerStateVersion,
    ) {
        val controller = updaterController ?: return@remember emptyList()
        val mapper = UpdateItemStateMapper(context, controller, streamUpdatesEnabled)
        updates.mapNotNull { update ->
            controller.getUpdate(update.downloadId)?.let {
                mapper.map(it, networkState)
            }
        }
    }

    val actionHandler = remember(updaterController) {
        updaterController?.let { controller ->
            UpdateActionHandler(
                activity = activity,
                updaterController = controller,
                exportUpdate = { update -> activity.exportUpdate(update) },
                showDialog = showDialog,
            )
        }
    }
    val updatesCheckUiState = rememberUpdatesCheckUiState(model.state)

    return UpdatesActionState(
        items = updateItems,
        checkUiState = updatesCheckUiState,
        onAction = { action, downloadId ->
            val controller = updaterController
            val update = controller?.getUpdate(downloadId)
            if (update != null) {
                actionHandler?.perform(action, update)
                onControllerStateChanged()
            }
        },
    )
}

@Composable
private fun isWideScreen(): Boolean {
    val minWideScreenWidth = 600.dp
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize

    return with(density) { windowSize.width.toDp() >= minWideScreenWidth }
}

@Composable
private fun getTitleForUpdateStatus(updates: List<Update>): String = when {
    updates.any { it.status == UpdateStatus.UPDATED_NEED_REBOOT } ->
        stringResource(R.string.installing_update_finished)

    updates.any { it.status.isInstallFailure } ->
        stringResource(R.string.installing_update_error)

    updates.any {
        it.status == UpdateStatus.INSTALLING ||
                it.status == UpdateStatus.INSTALLATION_SUSPENDED
    } -> stringResource(R.string.installing_update)

    else -> stringResource(R.string.display_name)
}
