package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.AuthValidation
import com.example.core.CountryDialCodes
import com.example.core.PhoneFormatter
import com.example.legal.LegalDocumentDialog
import com.example.legal.LegalDocumentType
import com.example.ui.AuthUiRoute
import com.example.ui.VendraUiState
import com.example.ui.components.GlobalPhoneNumberField
import com.example.ui.components.VendraCard
import com.example.ui.components.VendraMonogram
import com.example.ui.theme.VendraThemeExtras

@Composable
fun AuthScreen(
    ui: VendraUiState,
    onGoogleSignIn: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String, String, String, String, String, String, Boolean, Boolean, Boolean) -> Unit,
    onAcceptPoliciesGoogle: (Boolean, Boolean) -> Unit,
    onResendVerification: (String) -> Unit,
    onContinueAfterVerification: () -> Unit,
    onRequestPasswordReset: (String) -> Unit,
    onSubmitNewPassword: (String, String) -> Unit,
    onNavigateRoute: (AuthUiRoute) -> Unit,
    onLaunchDemo: () -> Unit,
    onClearError: () -> Unit,
) {
    var openLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    val ext = VendraThemeExtras.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()),
    ) {
        // Arctic & Cobalt Brand Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(ext.heroStart, ext.heroEnd)))
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VendraMonogram(size = 34.dp, primaryColor = Color.White, secondaryColor = Color(0xFF7DD3FC))
                    Text(
                        text = "VENDRA",
                        style = MaterialTheme.typography.titleLarge.copy(
                            color = Color.White,
                            letterSpacing = 3.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Clarity in every transaction.",
                    style = MaterialTheme.typography.headlineMedium.copy(color = Color.White),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Local-first business management for teams worldwide. Sales, inventory, split payments, and receipts stay on this device.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.84f)),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AnimatedContent(
                targetState = ui.authRoute,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "vendra_auth_route",
            ) { route ->
                when (route) {
                    is AuthUiRoute.VerificationPending -> VerificationPendingView(
                        email = route.email,
                        cooldownSeconds = ui.resendCooldownSeconds,
                        isBusy = ui.isBusy,
                        errorMessage = ui.errorMessage,
                        statusMessage = ui.statusMessage,
                        onResend = onResendVerification,
                        onBackToSignIn = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    is AuthUiRoute.VerificationSuccess -> VerificationSuccessView(
                        email = route.email,
                        onContinue = onContinueAfterVerification,
                    )
                    is AuthUiRoute.ForgotPassword -> ForgotPasswordView(
                        prefillEmail = route.prefillEmail,
                        isBusy = ui.isBusy,
                        errorMessage = ui.errorMessage,
                        onSubmit = onRequestPasswordReset,
                        onBack = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    is AuthUiRoute.PasswordResetSent -> PasswordResetSentView(
                        email = route.email,
                        cooldownSeconds = ui.resendCooldownSeconds,
                        isBusy = ui.isBusy,
                        errorMessage = ui.errorMessage,
                        statusMessage = ui.statusMessage,
                        onResend = onRequestPasswordReset,
                        onBackToSignIn = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    is AuthUiRoute.ResetPassword -> ResetPasswordView(
                        email = route.email,
                        isBusy = ui.isBusy,
                        errorMessage = ui.errorMessage,
                        statusMessage = ui.statusMessage,
                        onSubmitNewPassword = onSubmitNewPassword,
                        onCancel = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    AuthUiRoute.PasswordResetSuccess -> PasswordResetSuccessView(
                        onSignIn = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    is AuthUiRoute.AcceptPolicies -> AcceptPoliciesView(
                        email = route.email,
                        displayName = route.displayName,
                        isBusy = ui.isBusy,
                        errorMessage = ui.errorMessage,
                        onOpenDocument = { openLegalDoc = it },
                        onAcceptAndContinue = onAcceptPoliciesGoogle,
                        onCancel = { onNavigateRoute(AuthUiRoute.SignIn) },
                    )
                    AuthUiRoute.SignIn, AuthUiRoute.SignUp -> SignInOrSignUpForm(
                        isSignUp = route is AuthUiRoute.SignUp,
                        ui = ui,
                        onSwitchMode = { signUp ->
                            onClearError()
                            onNavigateRoute(if (signUp) AuthUiRoute.SignUp else AuthUiRoute.SignIn)
                        },
                        onSignIn = onSignIn,
                        onRegister = onRegister,
                        onOpenDocument = { openLegalDoc = it },
                        onForgotPassword = { prefill ->
                            onNavigateRoute(AuthUiRoute.ForgotPassword(prefill))
                        },
                        onGoogleSignIn = onGoogleSignIn,
                        onLaunchDemo = onLaunchDemo,
                    )
                }
            }

            // Customer-facing privacy summary
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Your account is protected with email verification and encrypted sign-in. Sales, stock, and customer records stay private on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    openLegalDoc?.let { docType ->
        LegalDocumentDialog(
            type = docType,
            onDismiss = { openLegalDoc = null },
        )
    }
}

@Composable
private fun SignInOrSignUpForm(
    isSignUp: Boolean,
    ui: VendraUiState,
    onSwitchMode: (Boolean) -> Unit,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String, String, String, String, String, String, Boolean, Boolean, Boolean) -> Unit,
    onOpenDocument: (LegalDocumentType) -> Unit,
    onForgotPassword: (String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onLaunchDemo: () -> Unit,
) {
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(if (!isSignUp) ui.prefillSignInEmail.orEmpty() else "") }
    LaunchedEffect(isSignUp, ui.prefillSignInEmail) {
        val prefill = ui.prefillSignInEmail
        if (!isSignUp && !prefill.isNullOrBlank()) {
            email = prefill
        }
    }
    var selectedPhoneCountry by remember { mutableStateOf(CountryDialCodes.defaultCountry()) }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var workspaceName by remember { mutableStateOf("") }
    var businessType by remember { mutableStateOf("Retail Shop") }
    var baseCurrency by remember { mutableStateOf("USD") }
    var seedSample by remember { mutableStateOf(false) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var acceptedPrivacy by remember { mutableStateOf(false) }

    val businessTypes = listOf("Retail Shop", "Supermarket", "Wholesale", "Restaurant", "Salon", "Service Provider", "Online Seller")

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !isSignUp,
                onClick = { onSwitchMode(false) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("auth_tab_signin"),
            ) { Text("Sign In") }
            SegmentedButton(
                selected = isSignUp,
                onClick = { onSwitchMode(true) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("auth_tab_signup"),
            ) { Text("Create Account") }
        }

        if (ui.errorMessage != null) AuthBanner(ui.errorMessage, isError = true)
        if (ui.statusMessage != null && ui.errorMessage == null) AuthBanner(ui.statusMessage, isError = false)

        VendraCard(contentPadding = PaddingValues(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isSignUp) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("Your full name") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("signup_name"),
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email address") },
                    leadingIcon = { Icon(Icons.Rounded.Email, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auth_email"),
                )
                if (isSignUp) {
                    val formattedPhonePreview = remember(phone, selectedPhoneCountry) {
                        PhoneFormatter.normalizeGlobalPhone(phone, selectedPhoneCountry)
                    }
                    GlobalPhoneNumberField(
                        selectedCountry = selectedPhoneCountry,
                        onCountryChange = { selectedPhoneCountry = it },
                        nationalNumber = phone,
                        onNationalNumberChange = { phone = it },
                        label = "Phone number (optional)",
                        placeholder = "Local or international",
                        supportingText = if (formattedPhonePreview.isNotBlank()) {
                            "Saved as $formattedPhonePreview (${selectedPhoneCountry.name})"
                        } else {
                            "All country codes supported worldwide"
                        },
                        selectorTestTag = "signup_phone_country_picker",
                        inputTestTag = "signup_phone",
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = {
                        Text(if (isSignUp) "Password (min ${AuthValidation.MIN_PASSWORD_LENGTH} chars)" else "Password")
                    },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle password visibility")
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auth_password"),
                )

                if (!isSignUp) {
                    TextButton(
                        onClick = { onForgotPassword(email) },
                        modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("forgot_password_link"),
                    ) {
                        Text("Forgot password?")
                    }
                } else {
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("Confirm password") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                        trailingIcon = {
                            IconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                                Icon(if (showConfirmPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle confirm password visibility")
                            }
                        },
                        visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("signup_confirm_password"),
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("First Business Workspace", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = workspaceName,
                        onValueChange = { workspaceName = it },
                        label = { Text("Business name") },
                        leadingIcon = { Icon(Icons.Rounded.Storefront, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("signup_workspace"),
                    )

                    var typeMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedTextField(
                            value = businessType,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Business type") },
                            trailingIcon = {
                                IconButton(onClick = { typeMenu = true }) {
                                    Icon(Icons.Rounded.ArrowDropDown, "Choose business type")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                            businessTypes.forEach { t ->
                                DropdownMenuItem(text = { Text(t) }, onClick = { businessType = t; typeMenu = false })
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("USD", "ZiG", "ZAR", "GBP").forEach { cur ->
                            FilterChip(
                                selected = baseCurrency == cur,
                                onClick = { baseCurrency = cur },
                                label = { Text(cur) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = seedSample, onCheckedChange = { seedSample = it })
                        Text(
                            "Pre-load sample Harare retail data (synthetic)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    PolicyConsentRow(
                        checked = acceptedTerms,
                        onCheckedChange = { acceptedTerms = it },
                        labelPrefix = "I agree to the ",
                        linkLabel = "Terms and Conditions",
                        checkboxTag = "signup_accept_terms_checkbox",
                        onOpenLink = { onOpenDocument(LegalDocumentType.TERMS) },
                    )
                    PolicyConsentRow(
                        checked = acceptedPrivacy,
                        onCheckedChange = { acceptedPrivacy = it },
                        labelPrefix = "I have read and accept the ",
                        linkLabel = "Privacy Policy",
                        checkboxTag = "signup_accept_privacy_checkbox",
                        onOpenLink = { onOpenDocument(LegalDocumentType.PRIVACY) },
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (isSignUp) {
                            onRegister(
                                displayName,
                                email,
                                PhoneFormatter.normalizeGlobalPhone(phone, selectedPhoneCountry),
                                password,
                                confirmPassword,
                                workspaceName,
                                businessType,
                                baseCurrency,
                                seedSample,
                                acceptedTerms,
                                acceptedPrivacy,
                            )
                        } else {
                            onSignIn(email, password)
                        }
                    },
                    enabled = !ui.isBusy && (!isSignUp || (acceptedTerms && acceptedPrivacy)),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auth_submit_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (ui.isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(if (isSignUp) "Create Account & Verify Email" else "Sign In")
                    }
                }
            }
        }

        // Supabase Google OAuth Sign-In
        Button(
            onClick = onGoogleSignIn,
            enabled = !ui.isBusy,
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("google_signin_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Continue with Google", style = MaterialTheme.typography.labelLarge)
        }

        // Instant Sample Workspace Exploration
        OutlinedButton(
            onClick = onLaunchDemo,
            enabled = !ui.isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("demo_workspace_button"),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Explore Sample Harare Workspace")
        }
    }
}
