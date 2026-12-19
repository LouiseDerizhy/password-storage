package com.derizhy.passwordstorage.ui.components

import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.MonoBody
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** Which keyboard and behaviour a [VaultTextField] gets. */
public enum class VaultFieldKind { Text, Email, Phone, Password, Pin }

/**
 * Outlined, surfaceHigh-filled field with its label ABOVE (not floating) and the error in danger
 * Caption below. [onFocusLost] fires when the field loses focus after having had it (used to show
 * errors only after the user leaves a field).
 *
 * Every field tells the keyboard not to learn from what is typed (IME_FLAG_NO_PERSONALIZED_LEARNING,
 * security.md §4). Compose's KeyboardOptions cannot express that flag, so the text-input request is
 * intercepted and the flag added to its EditorInfo.
 */
@Composable
public fun VaultTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    kind: VaultFieldKind = VaultFieldKind.Text,
    error: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    onFocusLost: () -> Unit = {},
) {
    val secret = when (kind) {
        VaultFieldKind.Password -> SecretKind.PASSWORD
        VaultFieldKind.Pin -> SecretKind.PIN
        else -> null
    }
    val isPassword = secret != null
    var revealed by rememberSaveable { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val errorText = error

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NoPersonalizedLearning {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            hadFocus = true
                        } else if (hadFocus) {
                            hadFocus = false
                            onFocusLost()
                        }
                    }
                    .semantics {
                        // The visible label is a separate Text above; give it to TalkBack too.
                        contentDescription = label
                        errorText?.let { error(it) }
                    },
                singleLine = true,
                isError = error != null,
                textStyle = if (isPassword) MonoBody else MaterialTheme.typography.bodyLarge,
                shape = MaterialTheme.shapes.extraSmall,
                colors = vaultFieldColors(),
                visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = keyboardOptionsFor(kind, imeAction),
                keyboardActions = keyboardActions,
                trailingIcon = if (secret != null) {
                    {
                        IconButton(onClick = { revealed = !revealed }) {
                            Icon(
                                painter = painterResource(
                                    if (revealed) R.drawable.ic_visibility_off_outlined else R.drawable.ic_visibility_outlined,
                                ),
                                contentDescription = stringResource(
                                    if (revealed) secret.hideRes() else secret.showRes(),
                                ),
                            )
                        }
                    }
                } else {
                    null
                },
            )
        }
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun keyboardOptionsFor(kind: VaultFieldKind, imeAction: ImeAction): KeyboardOptions = when (kind) {
    VaultFieldKind.Text -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Text,
        imeAction = imeAction,
    )
    VaultFieldKind.Email -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = imeAction)
    VaultFieldKind.Phone -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Phone, imeAction = imeAction)
    VaultFieldKind.Password -> KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Password,
        imeAction = imeAction,
    )
    VaultFieldKind.Pin -> KeyboardOptions(
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.NumberPassword,
        imeAction = imeAction,
    )
}

@Composable
private fun vaultFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusedBorderColor = MaterialTheme.colorScheme.onBackground,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    errorBorderColor = MaterialTheme.colorScheme.error,
    cursorColor = MaterialTheme.colorScheme.onBackground,
    errorCursorColor = MaterialTheme.colorScheme.error,
    focusedTextColor = MaterialTheme.colorScheme.onBackground,
    unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
    errorTextColor = MaterialTheme.colorScheme.onBackground,
    focusedTrailingIconColor = MaterialTheme.colorScheme.onBackground,
    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    errorTrailingIconColor = MaterialTheme.colorScheme.onBackground,
)

/** Adds IME_FLAG_NO_PERSONALIZED_LEARNING to every text-input session started inside [content]. */
@Composable
internal fun NoPersonalizedLearning(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val modified = PlatformTextInputMethodRequest { outAttributes ->
                request.createInputConnection(outAttributes).also {
                    outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                }
            }
            nextHandler.startInputMethod(modified)
        },
        content = content,
    )
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun VaultTextFieldPreview() {
    PasswordStorageTheme {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 4)) {
            VaultTextField(label = "Service", value = "Google", onValueChange = {})
            VaultTextField(label = "Email", value = "not-an-email", onValueChange = {}, error = "Invalid email address")
            VaultTextField(label = "Password", value = "secret", onValueChange = {}, kind = VaultFieldKind.Password)
        }
    }
}
