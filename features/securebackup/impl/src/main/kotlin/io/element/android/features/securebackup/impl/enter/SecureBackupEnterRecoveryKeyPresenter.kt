/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.toPasswordManagerError
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.features.securebackup.impl.tools.RecoveryKeyTools
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Inject
class SecureBackupEnterRecoveryKeyPresenter(
    private val encryptionService: EncryptionService,
    private val recoveryKeyTools: RecoveryKeyTools,
    private val passwordManager: RecoveryKeyPasswordManager,
) : Presenter<SecureBackupEnterRecoveryKeyState> {
    @Composable
    override fun present(): SecureBackupEnterRecoveryKeyState {
        val isPasswordManagerEnabled by passwordManager.isEnabled.collectAsState()
        val coroutineScope = rememberCoroutineScope()
        var displayRecoveryKeyFieldContents by rememberSaveable {
            mutableStateOf(false)
        }
        var recoveryKey by rememberSaveable {
            mutableStateOf("")
        }
        val submitAction: MutableState<AsyncAction<Unit>> = remember {
            mutableStateOf(AsyncAction.Uninitialized)
        }
        var passwordManagerError by remember { mutableStateOf<PasswordManagerError?>(null) }
        val passwordManagerClient = passwordManager.rememberClient()

        fun fillFromPasswordManager() = coroutineScope.launch {
            passwordManagerClient.fetchRecoveryKey().fold(
                onSuccess = { key ->
                    recoveryKey = key.withoutSpacesIfValid()
                    recover(key, submitAction)
                },
                onFailure = { passwordManagerError = it.toPasswordManagerError() }
            )
        }

        fun handleEvent(event: SecureBackupEnterRecoveryKeyEvent) {
            when (event) {
                SecureBackupEnterRecoveryKeyEvent.ClearDialog -> {
                    submitAction.value = AsyncAction.Uninitialized
                    passwordManagerError = null
                }
                is SecureBackupEnterRecoveryKeyEvent.OnRecoveryKeyChange -> {
                    val previousRecoveryKey = recoveryKey
                    recoveryKey = if (previousRecoveryKey.isEmpty()) {
                        event.recoveryKey.withoutSpacesIfValid()
                    } else {
                        // Keep the recovery key as entered by the user. May contains spaces.
                        event.recoveryKey
                    }
                }
                SecureBackupEnterRecoveryKeyEvent.Submit -> {
                    // No need to remove the spaces, the SDK will do it.
                    coroutineScope.submitRecoveryKey(recoveryKey, submitAction)
                }
                SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager -> {
                    fillFromPasswordManager()
                }
                is SecureBackupEnterRecoveryKeyEvent.ChangeRecoveryKeyFieldContentsVisibility -> {
                    displayRecoveryKeyFieldContents = event.visible
                }
            }
        }

        return SecureBackupEnterRecoveryKeyState(
            recoveryKeyViewState = RecoveryKeyViewState(
                recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                formattedRecoveryKey = recoveryKey,
                displayTextFieldContents = displayRecoveryKeyFieldContents,
                inProgress = submitAction.value.isLoading(),
            ),
            isSubmitEnabled = recoveryKey.isNotEmpty() && submitAction.value.isUninitialized(),
            submitAction = submitAction.value,
            canFillFromPasswordManager = isPasswordManagerEnabled,
            passwordManagerError = passwordManagerError,
            eventSink = ::handleEvent,
        )
    }

    // A whole recovery key has been entered, remove the spaces for a better rendering.
    private fun String.withoutSpacesIfValid(): String {
        return if (recoveryKeyTools.isRecoveryKeyFormatValid(this)) replace("\\s+".toRegex(), "") else this
    }

    private fun CoroutineScope.submitRecoveryKey(
        recoveryKey: String,
        action: MutableState<AsyncAction<Unit>>
    ) = launch {
        recover(recoveryKey, action)
    }

    private suspend fun recover(
        recoveryKey: String,
        action: MutableState<AsyncAction<Unit>>
    ) {
        suspend {
            encryptionService.recover(recoveryKey).getOrThrow()
        }.runCatchingUpdatingState(action)
    }
}
