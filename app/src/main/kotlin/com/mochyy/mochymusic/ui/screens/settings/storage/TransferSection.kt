// TransferSection.kt

package com.mochyy.mochymusic.ui.screens.settings.storage

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.res.stringResource
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.screens.library.showConfirm
import com.mochyy.mochymusic.viewmodels.TransferStep
import com.mochyy.mochymusic.viewmodels.TransferViewModel
import kotlinx.coroutines.launch

private val ZipTypes = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

// export your user data to one zip for a new phone, or bring such a zip back in
@Composable
internal fun TransferSection(viewModel: TransferViewModel = hiltViewModel()) {
    val export by viewModel.export.collectAsState()
    val import by viewModel.import.collectAsState()
    val menuState = LocalMenuState.current
    val scope = rememberCoroutineScope()
    var checkError by remember { mutableStateOf<String?>(null) }
    var waitingForPermission by remember { mutableStateOf<Uri?>(null) }

    val protectedState by viewModel.protectedState.collectAsState()
    val locked = protectedState is TransferStep.Working
    var choice by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }
    val protectedSave = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) choice = uri to false
    }
    val protectedOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) choice = uri to true
    }
    choice?.let { (target, restore) ->
        var password by remember(target) { mutableStateOf("") }
        var confirmation by remember(target) { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(if (restore) "Заменить библиотеку из копии?" else "Защитить копию паролем") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (restore) "При верном пароле данные и настройки заменятся, приложение перезапустится. В копии нет аудиофайлов."
                    else "Минимум 12 символов. Сохрани пароль отдельно. Без него восстановить библиотеку нельзя. Копия не содержит аудиофайлы.")
                    @Composable
                    fun field(label: String, value: String, change: (String) -> Unit) {
                        androidx.compose.material3.OutlinedTextField(
                            value = value, onValueChange = change, singleLine = true,
                            label = { Text(label) },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        )
                    }
                    field("Пароль", password) { password = it }
                    if (!restore) field("Повтори пароль", confirmation) { confirmation = it }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = password.length >= 12 && (restore || password == confirmation),
                    onClick = {
                        viewModel.protectedCopy(target, restore, password.toCharArray())
                        password = ""
                        confirmation = ""
                        choice = null
                    }
                ) { Text(if (restore) "Заменить" else "Создать") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { choice = null }) { Text("Отмена") } },
        )
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportTo(uri)
    }
    // local songs come back through the phone's music library, a no still imports everything else
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        waitingForPermission?.let(viewModel::importFrom)
        waitingForPermission = null
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        checkError = null
        scope.launch {
            viewModel.check(uri)
                .onSuccess { manifest ->
                    if (viewModel.wantsAudioPermission(manifest)) {
                        waitingForPermission = uri
                        audioPermission.launch(TransferViewModel.AudioPermission)
                    } else {
                        viewModel.importFrom(uri)
                    }
                }
                .onFailure { checkError = it.message }
        }
    }

    val importTitle = stringResource(R.string.storage_import_title)
    val importMessage = stringResource(R.string.storage_import_message)
    val importAction = stringResource(R.string.storage_import_action)
    Text(
        stringResource(R.string.storage_transfer_title),
        style = storageText(17f, FontWeight.SemiBold),
        modifier = Modifier.padding(horizontal = 2.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 14.dp)) {
        StorageActionButton(
            label = stringResource(R.string.storage_export_user_data),
            // quiet until it's running, then it says how far along it is
            detail = when (val step = export) {
                is TransferStep.Working -> step.progress?.let { stringResource(R.string.storage_transfer_exporting_percent, (it * 100).toInt()) }
                    ?: stringResource(R.string.storage_transfer_exporting)
                TransferStep.Done -> stringResource(R.string.storage_transfer_exported)
                is TransferStep.Failed -> step.message
                TransferStep.Idle -> null
            },
            enabled = !locked && export !is TransferStep.Working && import !is TransferStep.Working,
            onClick = { exportPicker.launch(viewModel.exportFileName()) },
        )
        StorageActionButton(
            label = stringResource(R.string.storage_import_user_data),
            detail = when (val step = import) {
                is TransferStep.Working -> step.progress?.let { stringResource(R.string.storage_transfer_importing_percent, (it * 100).toInt()) }
                    ?: stringResource(R.string.storage_transfer_importing)
                TransferStep.Done -> stringResource(R.string.storage_transfer_restarting)
                is TransferStep.Failed -> step.message
                TransferStep.Idle -> checkError
            },
            danger = true,
            enabled = !locked && export !is TransferStep.Working && import !is TransferStep.Working && import !is TransferStep.Done,
            onClick = {
                menuState.showConfirm(title = importTitle, message = importMessage, action = importAction) {
                    viewModel.clearImport()
                    importPicker.launch(ZipTypes)
                }
            },
        )
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val available = !locked && export !is TransferStep.Working && import !is TransferStep.Working && import !is TransferStep.Done
            StorageActionButton(
                label = "Копия с паролем",
                detail = "Библиотека и настройки без аудиофайлов",
                enabled = available,
                onClick = { protectedSave.launch("SWAG-${java.time.LocalDate.now()}.swagbak") },
            )
            StorageActionButton(
                label = "Восстановить копию с паролем",
                detail = "Выбери файл .swagbak",
                danger = true, enabled = available,
                onClick = { protectedOpen.launch(arrayOf("*/*")) },
            )
            when (val state = protectedState) {
                is TransferStep.Working -> Text("Обработка защищённой копии…")
                is TransferStep.Failed -> Text(state.message)
                TransferStep.Done -> Text("Готово")
                TransferStep.Idle -> Unit
            }
        }
    }
}
