package com.example.ui.screens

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
import com.example.core.MoneyFormatter
import com.example.ui.VendraUiState
import com.example.ui.components.VendraCard
import com.example.ui.components.VendraMonogram
import com.example.ui.theme.VendraThemeExtras

@Composable
fun AuthScreen(
    ui: VendraUiState,
    onGoogleSignIn: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String, String, String, String, String, Boolean) -> Unit,
    onLaunchDemo: () -> Unit,
    onClearError: () -> Unit,
) {
    var isSignUp by remember(ui.hasExistingAccount) { mutableStateOf(!ui.hasExistingAccount) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var workspaceName by remember { mutableStateOf("") }
    var businessType by remember { mutableStateOf("Retail Shop") }
    var baseCurrency by remember { mutableStateOf("USD") }
    var seedSample by remember { mutableStateOf(false) }

    val ext = VendraThemeExtras.colors
    val businessTypes = listOf("Retail Shop", "Supermarket", "Wholesale", "Restaurant", "Salon", "Service Provider", "Online Seller")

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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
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
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Clarity in every transaction.",
                    style = MaterialTheme.typography.headlineMedium.copy(color = Color.White),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Local-first business management for Zimbabwe & beyond. Sales, inventory, split payments, and receipts stay on this device.",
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
            // Segmented Auth Mode Switch
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !isSignUp,
                    onClick = { isSignUp = false; onClearError() },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("auth_tab_signin"),
                ) { Text("Sign In") }
                SegmentedButton(
                    selected = isSignUp,
                    onClick = { isSignUp = true; onClearError() },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("auth_tab_signup"),
                ) { Text("Create Account") }
            }

            if (ui.errorMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                        Text(ui.errorMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }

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
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone (e.g. 0772 123 456)") },
                            leadingIcon = { Icon(Icons.Rounded.Phone, null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("signup_phone"),
                        )
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(if (isSignUp) "Passcode / password (min 6 chars)" else "Password") },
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

                    if (isSignUp) {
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
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            if (isSignUp) {
                                onRegister(displayName, email, phone, password, workspaceName, businessType, baseCurrency, seedSample)
                            } else {
                                onSignIn(email, password)
                            }
                        },
                        enabled = !ui.isBusy,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auth_submit_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (ui.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Text(if (isSignUp) "Create Local Vault & Start" else "Sign In Locally")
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
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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

            // Honest Local-First Security Notice
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Google Sign-In uses Supabase Auth with PKCE; tokens stay encrypted via Android Keystore. Local account credentials are hashed with PBKDF2-SHA256. All business records stay strictly on this device and never sync automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
