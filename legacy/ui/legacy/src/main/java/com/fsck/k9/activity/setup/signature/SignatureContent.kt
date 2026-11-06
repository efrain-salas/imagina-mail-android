package com.fsck.k9.activity.setup.signature

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fsck.k9.activity.account.identity.LegacyIdentitySignatureWebViewConfigurator
import com.fsck.k9.activity.setup.AccountSetupCompositionContract
import com.fsck.k9.activity.setup.AccountSetupCompositionContract.Event
import com.fsck.k9.ui.R
import com.fsck.k9.view.MessageWebView
import kotlinx.coroutines.delay
import net.thunderbird.components.ui.bolt.atom.Checkbox
import net.thunderbird.components.ui.bolt.atom.DividerHorizontal
import net.thunderbird.components.ui.bolt.atom.RadioGroup
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelSmall
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.molecule.input.CheckboxInput
import net.thunderbird.components.ui.bolt.molecule.input.InputLayout
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.android.webkit.WebViewConfig
import net.thunderbird.feature.mail.message.composer.signature.configureForSignaturePreview

@Suppress("LongMethod")
@Composable
internal fun SignatureContent(
    state: AccountSetupCompositionContract.State,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Imagina (IMAGINA.md): a white-label app whose signature is managed elsewhere makes it read only and says so
    val isEditable = booleanResource(id = R.bool.signature_editable)
    val managedNotice = stringResource(R.string.signature_managed_notice)
    val managedUrl = stringResource(R.string.signature_managed_url)

    Column(
        verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.default),
        modifier = modifier,
    ) {
        if (managedNotice.isNotEmpty()) {
            val linkColor = BoltTheme.colors.primary
            TextLabelSmall(
                text = buildAnnotatedString {
                    if (managedUrl.isEmpty()) {
                        append(managedNotice)
                    } else {
                        withStyle(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                        ) {
                            withLink(LinkAnnotation.Url(url = managedUrl)) {
                                append(managedNotice)
                            }
                        }
                    }
                },
                modifier = Modifier.padding(horizontal = BoltTheme.spacings.double),
            )
        }
        SignatureCheckbox(
            text = stringResource(R.string.account_settings_signature_use_label),
            checked = state.useSignature,
            isEnabled = isEditable,
            onCheckedChange = { onEvent(Event.UseSignatureChange(it)) },
        )

        if (state.useSignature) {
            SignatureCheckbox(
                text = stringResource(R.string.account_settings_signature_is_html_label),
                checked = state.saveSignatureAsHtml,
                isEnabled = isEditable,
                onCheckedChange = { onEvent(Event.OnFormatSignatureAsHtmlCheck(it)) },
            )
            TextLabelSmall(
                text = stringResource(R.string.account_settings_signature_is_html_summary),
                modifier = Modifier.padding(horizontal = BoltTheme.spacings.double),
            )
            Spacer(modifier = Modifier.height(BoltTheme.spacings.default))
            TextFieldOutlined(
                isSingleLine = false,
                label = stringResource(
                    id = if (state.saveSignatureAsHtml) {
                        R.string.account_settings_signature_html_label
                    } else {
                        R.string.account_settings_signature_label
                    },
                ),
                value = state.signature,
                onValueChange = { onEvent(Event.SignatureChange(it)) },
                isReadOnly = !isEditable,
                modifier = Modifier
                    .padding(horizontal = BoltTheme.spacings.double)
                    .fillMaxWidth(),
            )
            AnimatedVisibility(
                visible = isEditable && state.signature.isNotBlank(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .padding(horizontal = BoltTheme.spacings.double)
                    .align(Alignment.CenterHorizontally),
            ) {
                ButtonText(
                    text = stringResource(R.string.account_settings_signature_clear_label),
                    onClick = { onEvent(Event.SignatureChange("")) },
                )
            }

            SignaturePreview(
                signaturePreviewHtmlText = state.signaturePreviewHtmlText,
                webViewConfig = state.webViewConfig,
                isHtmlSignature = state.saveSignatureAsHtml,
                modifier = Modifier.padding(horizontal = BoltTheme.spacings.double),
            )

            SignatureLocation(state, onEvent)
        }
    }
}

/** [CheckboxInput], which can't be disabled: without [isEnabled] it shows the value and ignores touches. */
@Composable
private fun SignatureCheckbox(
    text: String,
    checked: Boolean,
    isEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (isEnabled) {
        CheckboxInput(text = text, checked = checked, onCheckedChange = onCheckedChange)
    } else {
        InputLayout {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BoltTheme.spacings.half),
            ) {
                Checkbox(checked = checked, onCheckedChange = null, enabled = false)
                TextBodyLarge(text = text, modifier = Modifier.alpha(DISABLED_TEXT_ALPHA))
            }
        }
    }
}

@Composable
private fun SignatureLocation(
    state: AccountSetupCompositionContract.State,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.double),
        modifier = modifier,
    ) {
        TextBodyLarge(
            text = stringResource(R.string.account_settings_signature__location_label),
            modifier = Modifier.padding(horizontal = BoltTheme.spacings.double),
        )

        RadioGroup(
            onClick = { onEvent(Event.SignatureLocationChange(it)) },
            options = state.signatureLocations,
            optionTitle = { it.second },
            selectedOption = state.selectedSignatureLocations,
            modifier = Modifier.padding(horizontal = BoltTheme.spacings.default),
        )
    }
}

@Composable
private fun SignaturePreview(
    signaturePreviewHtmlText: String?,
    webViewConfig: WebViewConfig?,
    isHtmlSignature: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = isHtmlSignature && signaturePreviewHtmlText?.isNotEmpty() == true && webViewConfig != null,
    ) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.double),
        ) {
            TextBodyLarge(text = stringResource(R.string.account_settings_signature_preview))
            SignatureHtmlPreview(
                signaturePreviewHtmlText = requireNotNull(signaturePreviewHtmlText) {
                    "Can't preview signature, wrong state detected. signaturePreviewHtmlText is null"
                },
                webViewConfig = requireNotNull(webViewConfig) {
                    "Can't preview signature, wrong state detected. webViewConfig is null."
                },
                modifier = Modifier.fillMaxWidth(),
            )
            DividerHorizontal()
        }
    }
}

/**
 * Renders the signature the way the composer and the recipient's mail client do: in a WebView, from
 * the same sanitized document the outgoing message is built from.
 */
@Composable
private fun SignatureHtmlPreview(
    signaturePreviewHtmlText: String,
    webViewConfig: WebViewConfig,
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        TextBodyLarge(text = signaturePreviewHtmlText, modifier = modifier)
        return
    }

    // Reloading the WebView on every keystroke makes editing a long signature stutter.
    var debouncedSignature by remember { mutableStateOf(signaturePreviewHtmlText) }
    LaunchedEffect(signaturePreviewHtmlText) {
        delay(LegacyIdentitySignatureWebViewConfigurator.PREVIEW_DEBOUNCE)
        debouncedSignature = signaturePreviewHtmlText
    }

    // The preview lives in a scrolling column, so it is sized to its content rather than left to
    // scroll on its own. Images that load after the page finishes can leave the height slightly
    // short until the next edit.
    var contentHeight by remember { mutableStateOf(0.dp) }
    val animatedContentHeight by animateDpAsState(contentHeight)

    // AndroidView's update block also runs for unrelated recompositions, e.g. height and window inset changes.
    // Reloading the document in those cases can produce a new, incorrect content height while rotating the device.
    val loadState = remember { SignaturePreviewLoadState() }

    AndroidView(
        factory = { context ->
            MessageWebView(context).apply {
                configureForSignaturePreview(webViewConfig)
            }
        },
        update = { webView ->
            if (loadState.shouldLoad(debouncedSignature)) {
                contentHeight = 0.dp
                webView.displayHtmlContentWithInlineAttachments(debouncedSignature, null) {
                    contentHeight = webView.contentHeight.dp
                }
            }
        },
        modifier = modifier.height(animatedContentHeight),
    )
}

internal class SignaturePreviewLoadState {
    private var loadedSignature: String? = null

    fun shouldLoad(signature: String): Boolean {
        if (signature == loadedSignature) return false

        loadedSignature = signature
        return true
    }
}

private const val DISABLED_TEXT_ALPHA = 0.38f
