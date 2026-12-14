package com.example.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.QrCode2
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.DomainAppLinkRouter
import com.example.data.HighwayEyeRepository
import com.example.data.PendingEmailLinkStore
import com.example.data.UserRole
import com.example.data.attemptAutoSignIn
import com.example.data.completeEmailLinkSignIn
import com.example.data.onGoogleSignInClicked
import com.example.data.sendEmailSignInLink
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.IndianWhite
import com.example.ui.theme.NavyBlue
import com.example.ui.theme.Saffron
import com.example.ui.theme.TricolourAccentBar

@Composable
fun AuthScreen(
    selectedRole: UserRole,
    onRoleSelected: (UserRole) -> Unit,
    pendingEmailSignInLink: String? = null,
    onConsumeEmailSignInLink: () -> Unit = {},
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var mailInfoMessage by remember { mutableStateOf<String?>(null) }
    var mailLoginEmail by remember {
        mutableStateOf(PendingEmailLinkStore.getPendingEmail(context))
    }
    var showPasteLinkField by remember { mutableStateOf(false) }
    var pastedEmailLink by remember { mutableStateOf("") }

    LaunchedEffect(pendingEmailSignInLink) {
        val incomingLink = pendingEmailSignInLink?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        isLoading = true
        errorMessage = null
        completeEmailLinkSignIn(
            context = context,
            emailLink = incomingLink,
            emailOverride = mailLoginEmail,
            scope = scope,
            onAuthSuccess = {
                isLoading = false
                onConsumeEmailSignInLink()
                onAuthSuccess()
            },
            onNeedsEmail = {
                isLoading = false
                pastedEmailLink = incomingLink
                showPasteLinkField = true
                mailInfoMessage = "Confirm your email address above and tap Complete Mail Login."
            },
            onAuthError = { msg ->
                isLoading = false
                onConsumeEmailSignInLink()
                errorMessage = msg
            }
        )
    }

    LaunchedEffect(Unit) {
        if (pendingEmailSignInLink.isNullOrBlank()) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = onAuthSuccess,
                onUnauthenticated = { /* Interactive sign-in available below */ }
            )
        }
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            UserRole.entries.forEach { role ->
                                val icon = when (role) {
                                    UserRole.ADMIN -> Icons.Default.AdminPanelSettings
                                    UserRole.STAFF -> Icons.Default.Badge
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
                        }

                        val helperText = when (selectedRole) {
                            UserRole.ADMIN ->
                                "Primary administrator (${HighwayEyeRepository.PRIMARY_ADMIN_EMAIL}) signs in with Google or Mail Link to manage field staff, maps & email tickets."
                            UserRole.STAFF ->
                                "Staff login uses Admin-authorized @gmail.com IDs and unlocks attendance, field maps & service ticket alerts."
                            UserRole.CUSTOMER ->
                                "Customers sign in with Google or Mail ID to raise tickets, merge emailed complaints into Service Tickets, and track technicians live."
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
                            enabled = !isLoading,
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

                        HorizontalDivider()

                        Text(
                            text = stringResource(R.string.mail_login_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Sign in using your registered Email ID to automatically merge emailed complaints into your Service Tickets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = mailLoginEmail,
                            onValueChange = {
                                mailLoginEmail = it
                                errorMessage = null
                            },
                            label = { Text(stringResource(R.string.mail_login_email_label)) },
                            placeholder = { Text("customer@example.com") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mail_login_email_input")
                        )

                        if (mailInfoMessage != null) {
                            Surface(
                                color = IndianGreen.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.MarkEmailRead,
                                        contentDescription = null,
                                        tint = IndianGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = mailInfoMessage ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IndianGreen
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                isLoading = true
                                errorMessage = null
                                mailInfoMessage = null
                                sendEmailSignInLink(
                                    context = context,
                                    email = mailLoginEmail,
                                    scope = scope,
                                    onSent = { clean ->
                                        isLoading = false
                                        mailLoginEmail = clean
                                        showPasteLinkField = true
                                        mailInfoMessage = "Login link sent to $clean. Tap the link in your inbox or paste it below."
                                    },
                                    onError = { msg ->
                                        isLoading = false
                                        errorMessage = msg
                                    }
                                )
                            },
                            enabled = !isLoading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("send_mail_login_link_button")
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.send_mail_login_link))
                        }

                        if (showPasteLinkField) {
                            OutlinedTextField(
                                value = pastedEmailLink,
                                onValueChange = { pastedEmailLink = it },
                                label = { Text("Paste Mail Login Link (optional)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("mail_login_link_input")
                            )
                            Button(
                                onClick = {
                                    isLoading = true
                                    errorMessage = null
                                    completeEmailLinkSignIn(
                                        context = context,
                                        emailLink = pastedEmailLink,
                                        emailOverride = mailLoginEmail,
                                        scope = scope,
                                        onAuthSuccess = {
                                            isLoading = false
                                            onConsumeEmailSignInLink()
                                            onAuthSuccess()
                                        },
                                        onNeedsEmail = {
                                            isLoading = false
                                            errorMessage = "Enter the same email address you used to request the login link."
                                        },
                                        onAuthError = { msg ->
                                            isLoading = false
                                            errorMessage = msg
                                        }
                                    )
                                },
                                enabled = !isLoading && pastedEmailLink.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IndianGreen,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("complete_mail_login_button")
                            ) {
                                Text(stringResource(R.string.complete_mail_login))
                            }
                        } else {
                            TextButton(
                                onClick = { showPasteLinkField = true },
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("toggle_paste_mail_link_button")
                            ) {
                                Text("Already have a Mail Login link?")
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
                        Text("www.anamnetworks.com")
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
                                    text = "Scan this QR code from any phone camera to open www.anamnetworks.com, download the APK, or launch the app.",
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
