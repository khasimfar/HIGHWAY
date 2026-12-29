package com.example.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.DomainAppLinkRouter
import com.example.data.HighwayEyeRepository
import com.example.data.UserRole
import com.example.data.attemptAutoSignIn
import com.example.data.createAccountWithEmailPassword
import com.example.data.onGoogleSignInClicked
import com.example.data.signInWithEmailPassword
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.Saffron
import com.example.ui.theme.TricolourAccentBar

@Composable
fun AuthScreen(
    selectedRole: UserRole,
    onRoleSelected: (UserRole) -> Unit,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var isEmailLoading by remember { mutableStateOf(false) }
    var isSignUpLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val anyLoading = isLoading || isEmailLoading || isSignUpLoading

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { /* Interactive sign-in available below */ }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_network_hero),
                        contentDescription = "Highway Eye fiber network corridor",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        NavyBlue.copy(alpha = 0.25f),
                                        NavyBlue.copy(alpha = 0.88f)
                                    )
                                )
                            )
                    )
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_art),
                        contentDescription = "Highway Eye Network logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.brand_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = IndianWhite,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.brand_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = Saffron
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                TricolourAccentBar(height = 5.dp)
                Spacer(Modifier.height(20.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Select Access Portal",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            UserRole.entries.chunked(2).forEach { rowRoles ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowRoles.forEach { role ->
                                        val icon = when (role) {
                                            UserRole.ADMIN -> Icons.Default.AdminPanelSettings
                                            UserRole.STAFF -> Icons.Default.Badge
                                            UserRole.ACCOUNTS -> Icons.Default.AccountBalance
                                            UserRole.CUSTOMER -> Icons.Default.QrCode2
                                        }
                                        FilterChip(
                                            selected = selectedRole == role,
                                            onClick = {
                                                onRoleSelected(role)
                                                errorMessage = null
                                            },
                                            label = { Text(role.label) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("role_chip_${role.name.lowercase()}")
                                        )
                                    }
                                    if (rowRoles.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        var temporaryStaffMode by remember(selectedRole) { mutableStateOf(false) }

                        if (selectedRole == UserRole.STAFF) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !temporaryStaffMode,
                                    onClick = { temporaryStaffMode = false },
                                    label = { Text("Regular Staff") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("staff_mode_regular_chip")
                                )
                                FilterChip(
                                    selected = temporaryStaffMode,
                                    onClick = { temporaryStaffMode = true },
                                    label = { Text("Temporary Staff") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("staff_mode_temporary_chip")
                                )
                            }
                        }

                        val helperText = when (selectedRole) {
                            UserRole.ADMIN ->
                                "Primary administrator (${HighwayEyeRepository.PRIMARY_ADMIN_EMAIL}) signs in with Google to manage field staff, maps & service tickets."
                            UserRole.STAFF ->
                                if (temporaryStaffMode) {
                                    "Temporary Staff Login: sign in with an Admin-enabled temporary @gmail.com ID. Admin can log you in, set expiry hours, and log you out immediately at any time."
                                } else {
                                    "Staff login uses Admin-authorized @gmail.com IDs and unlocks attendance, field maps & service ticket alerts."
                                }
                            UserRole.ACCOUNTS ->
                                "Accounts login uses an Admin-authorized @gmail.com ID (Employees & Auth → Department: Accounts) and unlocks Billing & GST, Payments, Expenses, Salary & Payroll, Stock & Invoices."
                            UserRole.CUSTOMER ->
                                "Customers sign in with Google (or scan their Customer QR for Mobile OTP) to raise tickets and track technicians live."
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = IndianGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = helperText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (errorMessage != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = errorMessage ?: "",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Button(
                            onClick = {
                                isLoading = true
                                errorMessage = null
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onAuthSuccess = {
                                        isLoading = false
                                        onAuthSuccess()
                                    },
                                    onAuthError = { msg ->
                                        isLoading = false
                                        errorMessage = msg
                                    },
                                    onAuthCancelled = {
                                        isLoading = false
                                        errorMessage = "Google Sign-In was cancelled. Select an account to continue."
                                    }
                                )
                            },
                            enabled = !anyLoading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NavyBlue,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("google_sign_in_button")
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Login, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.sign_in_with_google),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f))
                            Text(
                                text = stringResource(R.string.or_divider),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f))
                        }

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = {
                                emailInput = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(R.string.email_or_amc_id_label)) },
                            placeholder = { Text("you@example.com or amc_id") },
                            leadingIcon = {
                                Icon(Icons.Default.Email, contentDescription = null)
                            },
                            singleLine = true,
                            enabled = !anyLoading,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("email_auth_input")
                        )

                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = {
                                passwordInput = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(R.string.password_label)) },
                            placeholder = { Text("Min 6 characters") },
                            leadingIcon = {
                                Icon(Icons.Default.Lock, contentDescription = null)
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPassword = !showPassword },
                                    modifier = Modifier.testTag("password_visibility_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !anyLoading,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    if (!anyLoading) {
                                        isEmailLoading = true
                                        errorMessage = null
                                        signInWithEmailPassword(
                                            rawEmailOrId = emailInput,
                                            password = passwordInput,
                                            scope = scope,
                                            onAuthSuccess = {
                                                isEmailLoading = false
                                                onRoleSelected(selectedRole)
                                                onAuthSuccess()
                                            },
                                            onAuthError = { msg ->
                                                isEmailLoading = false
                                                errorMessage = msg
                                            }
                                        )
                                    }
                                }
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("password_auth_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    isEmailLoading = true
                                    errorMessage = null
                                    signInWithEmailPassword(
                                        rawEmailOrId = emailInput,
                                        password = passwordInput,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isEmailLoading = false
                                            onRoleSelected(selectedRole)
                                            onAuthSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isEmailLoading = false
                                            errorMessage = msg
                                        }
                                    )
                                },
                                enabled = !anyLoading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("email_sign_in_button")
                            ) {
                                if (isEmailLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(stringResource(R.string.sign_in_email), maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    isSignUpLoading = true
                                    errorMessage = null
                                    createAccountWithEmailPassword(
                                        rawEmail = emailInput,
                                        password = passwordInput,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isSignUpLoading = false
                                            onRoleSelected(UserRole.CUSTOMER)
                                            onAuthSuccess()
                                        },
                                        onAuthError = { msg ->
                                            isSignUpLoading = false
                                            errorMessage = msg
                                        }
                                    )
                                },
                                enabled = !anyLoading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("email_sign_up_button")
                            ) {
                                if (isSignUpLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(stringResource(R.string.create_account_email), maxLines = 1)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                var showDomainQrDialog by remember { mutableStateOf(false) }
                var authQrFeedback by remember { mutableStateOf<String?>(null) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDomainQrDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("auth_show_domain_qr_button")
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("App QR Code")
                    }
                    TextButton(
                        onClick = {
                            DomainAppLinkRouter.openUrlInBrowser(context, DomainAppLinkRouter.APK_PORTAL_URL)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("auth_open_domain_button")
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("tickets.anamnetworks.com")
                    }
                }

                if (showDomainQrDialog) {
                    AlertDialog(
                        onDismissRequest = { showDomainQrDialog = false },
                        title = { Text("Access Highway Eye via QR") },
                        text = {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                com.example.ui.theme.QrCodeImage(
                                    content = DomainAppLinkRouter.APK_PORTAL_URL,
                                    sizeDp = 188.dp
                                )
                                Text(
                                    text = DomainAppLinkRouter.APK_PORTAL_URL,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = IndianGreen,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Scan this QR code from any phone camera to open tickets.anamnetworks.com, download the APK, or launch the app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                authQrFeedback?.let { msg ->
                                    Text(msg, style = MaterialTheme.typography.labelMedium, color = IndianGreen)
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    DomainAppLinkRouter.exportDomainQrPngToCache(
                                        context = context,
                                        url = DomainAppLinkRouter.APK_PORTAL_URL
                                    ).onSuccess { png ->
                                        DomainAppLinkRouter.shareFileViaChooser(
                                            context = context,
                                            file = png,
                                            mimeType = "image/png",
                                            subject = "Highway Eye App QR (${DomainAppLinkRouter.APK_PORTAL_URL})"
                                        ).onFailure { authQrFeedback = "QR saved in cache." }
                                    }.onFailure { authQrFeedback = it.message }
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("auth_share_domain_qr_png_button")
                            ) {
                                Text("Share QR PNG")
                            }
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        DomainAppLinkRouter.openUrlInBrowser(
                                            context,
                                            DomainAppLinkRouter.PUBLIC_TICKETS_URL
                                        )
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("auth_open_public_tickets_url_button")
                                ) { Text("tickets.anamnetworks.com") }
                                TextButton(
                                    onClick = { showDomainQrDialog = false },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) { Text("Close") }
                            }
                        }
                    )
                }
            }
        }
    }
}
