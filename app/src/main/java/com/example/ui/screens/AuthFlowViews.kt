package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.auth.AuthValidation
import com.example.ui.components.VendraCard
import com.example.ui.theme.VendraThemeExtras

@Composable
fun AuthBanner(
    message: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    val icon = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bg,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = fg)
        }
    }
}

@Composable
private fun AuthFeatureIconBadge(
    icon: ImageVector,
    containerColor: Color,
    iconTint: Color,
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(32.dp))
    }
}

@Composable
fun VerificationPendingView(
    email: String,
    cooldownSeconds: Int,
    isBusy: Boolean,
    errorMessage: String?,
    statusMessage: String?,
    onResend: (String) -> Unit,
    onBackToSignIn: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (errorMessage != null) AuthBanner(errorMessage, isError = true)
        if (statusMessage != null && errorMessage == null) AuthBanner(statusMessage, isError = false)

        VendraCard(contentPadding = PaddingValues(22.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AuthFeatureIconBadge(
                    icon = Icons.Rounded.MarkEmailRead,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Verify your email",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "We sent a single-use verification link to confirm your account. Your workspace stays locked until your email is verified.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).testTag("verify_pending_email"),
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChecklistStep(number = "1", text = "Open the VENDRA verification email in your inbox.")
                    ChecklistStep(number = "2", text = "Tap Verify Email to return directly to this app.")
                    ChecklistStep(number = "3", text = "Didn't receive it? Check spam or junk mail, then resend.")
                }

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = { onResend(email) },
                    enabled = !isBusy && cooldownSeconds <= 0,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("resend_verification_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else if (cooldownSeconds > 0) {
                        Text("Resend email in ${cooldownSeconds}s")
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Resend Verification Email")
                    }
                }

                TextButton(
                    onClick = onBackToSignIn,
                    enabled = !isBusy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("verify_back_signin_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Back to Sign In")
                }
            }
        }
    }
}

@Composable
fun VerificationSuccessView(
    email: String,
    onContinue: () -> Unit,
) {
    val ext = VendraThemeExtras.colors
    VendraCard(contentPadding = PaddingValues(24.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuthFeatureIconBadge(
                icon = Icons.Rounded.Verified,
                containerColor = ext.success.copy(alpha = 0.14f),
                iconTint = ext.success,
            )
            Text(
                text = "Email verified!",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Your email address is confirmed. Your VENDRA business workspace is ready on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = email,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = ext.success,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).testTag("verify_success_email"),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("verify_continue_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Continue to Workspace")
            }
        }
    }
}

@Composable
fun ForgotPasswordView(
    prefillEmail: String,
    isBusy: Boolean,
    errorMessage: String?,
    onSubmit: (String) -> Unit,
    onBack: () -> Unit,
) {
    var email by remember(prefillEmail) { mutableStateOf(prefillEmail) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (errorMessage != null) AuthBanner(errorMessage, isError = true)

        VendraCard(contentPadding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Reset your password", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "Enter your account email and we will send a single-use link that returns straight to VENDRA.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email address") },
                    leadingIcon = { Icon(Icons.Rounded.Email, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("forgot_email_input"),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { onSubmit(email) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("forgot_submit_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("Send Reset Link")
                    }
                }
                TextButton(
                    onClick = onBack,
                    enabled = !isBusy,
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("forgot_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Back to Sign In")
                }
            }
        }
    }
}

@Composable
fun PasswordResetSentView(
    email: String,
    cooldownSeconds: Int,
    isBusy: Boolean,
    errorMessage: String?,
    statusMessage: String?,
    onResend: (String) -> Unit,
    onBackToSignIn: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (errorMessage != null) AuthBanner(errorMessage, isError = true)
        if (statusMessage != null && errorMessage == null) AuthBanner(statusMessage, isError = false)

        VendraCard(contentPadding = PaddingValues(22.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AuthFeatureIconBadge(
                    icon = Icons.Rounded.LockReset,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.primary,
                )
                Text("Check your email", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    text = "If an account exists for $email, we sent a single-use password reset link. Local business data stays untouched.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = { onResend(email) },
                    enabled = !isBusy && cooldownSeconds <= 0,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("resend_reset_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (cooldownSeconds > 0) {
                        Text("Resend reset link in ${cooldownSeconds}s")
                    } else {
                        Text("Resend Reset Link")
                    }
                }
                TextButton(
                    onClick = onBackToSignIn,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("reset_sent_back_button"),
                ) {
                    Text("Back to Sign In")
                }
            }
        }
    }
}

@Composable
fun ResetPasswordView(
    email: String,
    isBusy: Boolean,
    errorMessage: String?,
    statusMessage: String?,
    onSubmitNewPassword: (String, String) -> Unit,
    onCancel: () -> Unit,
) {
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (errorMessage != null) AuthBanner(errorMessage, isError = true)
        if (statusMessage != null && errorMessage == null) AuthBanner(statusMessage, isError = false)

        VendraCard(contentPadding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Set a new password", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = if (email.isNotBlank()) "Choose a strong password for $email (at least ${AuthValidation.MIN_PASSWORD_LENGTH} characters)."
                    else "Choose a strong password (at least ${AuthValidation.MIN_PASSWORD_LENGTH} characters).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text("New password (min ${AuthValidation.MIN_PASSWORD_LENGTH} chars)") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showNew = !showNew }) {
                            Icon(if (showNew) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle new password visibility")
                        }
                    },
                    visualTransformation = if (showNew) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reset_new_password"),
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Confirm new password") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showConfirm = !showConfirm }) {
                            Icon(if (showConfirm) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle confirm password visibility")
                        }
                    },
                    visualTransformation = if (showConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reset_confirm_password"),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { onSubmitNewPassword(newPassword, confirmPassword) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("reset_submit_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("Update Password")
                    }
                }
                TextButton(
                    onClick = onCancel,
                    enabled = !isBusy,
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("reset_cancel_button"),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
fun PasswordResetSuccessView(
    onSignIn: () -> Unit,
) {
    val ext = VendraThemeExtras.colors
    VendraCard(contentPadding = PaddingValues(24.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuthFeatureIconBadge(
                icon = Icons.Rounded.CheckCircle,
                containerColor = ext.success.copy(alpha = 0.14f),
                iconTint = ext.success,
            )
            Text("Password updated", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                text = "Your new password is saved. Sign in to access your VENDRA business workspace.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onSignIn,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("reset_success_signin_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Sign In Now")
            }
        }
    }
}

@Composable
private fun ChecklistStep(number: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AcceptPoliciesView(
    email: String,
    displayName: String,
    isBusy: Boolean,
    errorMessage: String?,
    onOpenDocument: (com.example.legal.LegalDocumentType) -> Unit,
    onAcceptAndContinue: (Boolean, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    var acceptedTerms by remember { mutableStateOf(false) }
    var acceptedPrivacy by remember { mutableStateOf(false) }
    val canContinue = acceptedTerms && acceptedPrivacy && !isBusy

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (errorMessage != null) AuthBanner(errorMessage, isError = true)

        VendraCard(contentPadding = PaddingValues(22.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AuthFeatureIconBadge(
                        icon = Icons.Rounded.VerifiedUser,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "Welcome to VENDRA",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (displayName.isNotBlank()) {
                        "Hi $displayName, before we create your workspace for $email, please review and accept our Terms and Privacy Policy."
                    } else {
                        "Before we create your workspace for $email, please review and accept our Terms and Privacy Policy."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                HorizontalDivider()

                PolicyConsentRow(
                    checked = acceptedTerms,
                    onCheckedChange = { acceptedTerms = it },
                    labelPrefix = "I agree to the ",
                    linkLabel = "Terms and Conditions",
                    checkboxTag = "google_accept_terms_checkbox",
                    onOpenLink = { onOpenDocument(com.example.legal.LegalDocumentType.TERMS) },
                )
                PolicyConsentRow(
                    checked = acceptedPrivacy,
                    onCheckedChange = { acceptedPrivacy = it },
                    labelPrefix = "I have read and accept the ",
                    linkLabel = "Privacy Policy",
                    checkboxTag = "google_accept_privacy_checkbox",
                    onOpenLink = { onOpenDocument(com.example.legal.LegalDocumentType.PRIVACY) },
                )

                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { onAcceptAndContinue(acceptedTerms, acceptedPrivacy) },
                    enabled = canContinue,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("google_accept_policies_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("Accept & Create Workspace")
                    }
                }
                TextButton(
                    onClick = onCancel,
                    enabled = !isBusy,
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("google_cancel_policies_button"),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
fun PolicyConsentRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    labelPrefix: String,
    linkLabel: String,
    checkboxTag: String,
    onOpenLink: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.minimumInteractiveComponentSize().testTag(checkboxTag),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = labelPrefix,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onOpenLink,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Text(
                        text = linkLabel,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

