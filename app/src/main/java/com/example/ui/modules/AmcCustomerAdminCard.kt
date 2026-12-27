package com.example.ui.modules

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DomainAppLinkRouter
import com.example.data.UserProfile
import com.example.ui.theme.IndianGreen
import com.example.ui.theme.Saffron
import com.example.ui.theme.StatusRed
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.Locale

internal const val AMC_AUTH_DOMAIN = "amc.anamnetworks.com"
private const val AMC_CREATOR_APP_NAME = "amcCreator"

data class AmcCustomerAccount(
    val docId: String,
    val loginId: String,
    val customerName: String,
    val phone: String,
    val plan: String,
    val address: String,
    val active: Boolean
)

internal fun normalizeAmcLoginId(raw: String): String =
    raw.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")

internal fun generateAmcPassword(): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
    val rng = SecureRandom()
    return buildString {
        repeat(8) { append(chars[rng.nextInt(chars.length)]) }
    }
}

internal fun getOrCreateSecondaryAuth(context: Context): FirebaseAuth {
    val existing = FirebaseApp.getApps(context).firstOrNull { it.name == AMC_CREATOR_APP_NAME }
    val app = existing ?: FirebaseApp.initializeApp(
        context.applicationContext,
        FirebaseApp.getInstance().options,
        AMC_CREATOR_APP_NAME
    )
    return FirebaseAuth.getInstance(app)
}

@Composable
fun AmcCustomerAdminCard(
    profile: UserProfile,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val db = remember(context) {
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    }

    var loginIdInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf("Monthly Maintenance") }
    var addressInput by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    var customers by remember { mutableStateOf<List<AmcCustomerAccount>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    var createdCredsText by remember { mutableStateOf<String?>(null) }
    var createdCredsPhone by remember { mutableStateOf("") }

    fun refreshCustomers() {
        scope.launch {
            isLoading = true
            loadError = null
            runCatching {
                val snap = db.collection("amc_customers").get().await()
                snap.documents.map { d ->
                    AmcCustomerAccount(
                        docId = d.id,
                        loginId = d.getString("loginId").orEmpty(),
                        customerName = d.getString("customerName").orEmpty(),
                        phone = d.getString("phone").orEmpty(),
                        plan = d.getString("plan").orEmpty().ifBlank { "Monthly Maintenance" },
                        address = d.getString("address").orEmpty(),
                        active = d.getBoolean("active") ?: true
                    )
                }.sortedBy { it.loginId }
            }.onSuccess {
                customers = it
            }.onFailure { err ->
                loadError = err.message ?: "Failed to load AMC customer logins."
            }
            isLoading = false
        }
    }

    LaunchedEffect(profile.userId, profile.id) {
        refreshCustomers()
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth().testTag("amc_admin_creator_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ADMIN ONLY • AMC CUSTOMER LOGINS",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Saffron
                    )
                    Text(
                        text = "Create AMC Customer ID & Password",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = { refreshCustomers() },
                    modifier = Modifier.size(48.dp).testTag("amc_admin_refresh_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh AMC customer list")
                }
            }

            Text(
                text = "Credentials use real Firebase Auth (never saved in plain text). Share once via WhatsApp so customers can log in at tickets.anamnetworks.com/amc-portal.html.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = loginIdInput,
                onValueChange = { loginIdInput = it },
                label = { Text("Login ID * (letters/numbers)") },
                placeholder = { Text("e.g. AMC101") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("amc_admin_login_id_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("Password * (min 6 chars)") },
                    placeholder = { Text("e.g. Amc@2026") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("amc_admin_password_input")
                )
                OutlinedButton(
                    onClick = { passwordInput = generateAmcPassword() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("amc_admin_gen_pass_btn")
                ) {
                    Text("Gen")
                }
            }

            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Customer / Site Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("amc_admin_name_input")
            )

            OutlinedTextField(
                value = phoneInput,
                onValueChange = { phoneInput = it },
                label = { Text("Mobile Number *") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth().testTag("amc_admin_phone_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Monthly Maintenance", "Yearly AMC").forEach { plan ->
                    FilterChip(
                        selected = selectedPlan == plan,
                        onClick = { selectedPlan = plan },
                        label = { Text(if (plan == "Monthly Maintenance") "Monthly" else "Yearly AMC") }
                    )
                }
            }

            OutlinedTextField(
                value = addressInput,
                onValueChange = { addressInput = it },
                label = { Text("Site Address (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("amc_admin_address_input")
            )

            Button(
                enabled = !isSaving,
                onClick = {
                    val loginId = normalizeAmcLoginId(loginIdInput)
                    val pass = passwordInput
                    val custName = nameInput.trim()
                    val phone = phoneInput.trim()
                    val address = addressInput.trim()
                    if (loginId.length < 3) {
                        onFeedback("Login ID must be at least 3 letters/numbers.")
                        return@Button
                    }
                    if (pass.length < 6) {
                        onFeedback("Password must be at least 6 characters.")
                        return@Button
                    }
                    if (custName.isEmpty() || phone.length < 6) {
                        onFeedback("Enter Customer Name and valid Mobile Number.")
                        return@Button
                    }
                    val adminUid = profile.userId.ifBlank { profile.id }
                    scope.launch {
                        isSaving = true
                        val authEmail = "$loginId@$AMC_AUTH_DOMAIN"
                        runCatching {
                            val secondaryAuth = getOrCreateSecondaryAuth(context)
                            val cred = secondaryAuth.createUserWithEmailAndPassword(authEmail, pass).await()
                            val newUid = cred.user?.uid.orEmpty()
                            secondaryAuth.signOut()

                            val payload = hashMapOf(
                                "loginId" to loginId,
                                "authEmail" to authEmail,
                                "authUid" to newUid,
                                "customerName" to custName,
                                "phone" to phone,
                                "plan" to selectedPlan,
                                "address" to address,
                                "active" to true,
                                "createdBy" to adminUid,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            db.collection("amc_customers").document(loginId).set(payload).await()
                        }.onSuccess {
                            val credsMsg = """
                                HIGHWAY EYE NETWORK — AMC Portal Login
                                Portal: ${DomainAppLinkRouter.AMC_PORTAL_URL}
                                Login ID: $loginId
                                Password: $pass
                                Plan: $selectedPlan (4 Free Visits / Month)
                            """.trimIndent()
                            createdCredsText = credsMsg
                            createdCredsPhone = phone
                            loginIdInput = ""
                            passwordInput = ""
                            nameInput = ""
                            phoneInput = ""
                            addressInput = ""
                            onFeedback("AMC customer login \"$loginId\" created!")
                            refreshCustomers()
                        }.onFailure { err ->
                            val msg = err.message ?: "Failed to create AMC customer login."
                            onFeedback(
                                if (msg.contains("operation is not allowed", ignoreCase = true)) {
                                    "Enable Email/Password sign-in in Firebase Authentication Console first."
                                } else {
                                    msg
                                }
                            )
                        }
                        isSaving = false
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("amc_admin_create_btn")
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isSaving) "Creating..." else "Create AMC Customer Account")
            }

            createdCredsText?.let { creds ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = IndianGreen.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().testTag("amc_admin_created_creds_box")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Created — Share Credentials With Customer",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = creds,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(creds))
                                    onFeedback("AMC credentials copied!")
                                }
                            ) {
                                Text("Copy")
                            }
                            FilledTonalButton(
                                onClick = {
                                    launchWhatsAppUrl(
                                        context,
                                        buildWhatsAppShareUrl(createdCredsPhone, creds),
                                        onFeedback
                                    )
                                }
                            ) {
                                Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Send WhatsApp")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = "Registered AMC Customer Logins (${customers.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )

            when {
                isLoading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                loadError != null -> Text(
                    text = loadError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusRed
                )
                customers.isEmpty() -> Text(
                    text = "No AMC customer logins created yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> customers.forEach { c ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = c.loginId,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (c.active) "ACTIVE" else "DISABLED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (c.active) IndianGreen else StatusRed
                                )
                            }
                            Text(c.customerName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${c.phone} • ${c.plan}${if (c.address.isNotBlank()) " • ${c.address}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                db.collection("amc_customers").document(c.docId).update(
                                                    mapOf(
                                                        "active" to !c.active,
                                                        "updatedAt" to FieldValue.serverTimestamp()
                                                    )
                                                ).await()
                                            }.onSuccess {
                                                onFeedback("${c.loginId} ${if (!c.active) "activated" else "deactivated"}.")
                                                refreshCustomers()
                                            }.onFailure { err ->
                                                onFeedback(err.message ?: "Update failed.")
                                            }
                                        }
                                    }
                                ) {
                                    Text(if (c.active) "Deactivate" else "Activate")
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                db.collection("amc_customers").document(c.docId).delete().await()
                                            }.onSuccess {
                                                onFeedback("${c.loginId} removed.")
                                                refreshCustomers()
                                            }.onFailure { err ->
                                                onFeedback(err.message ?: "Remove failed.")
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.textButtonColors(contentColor = StatusRed)
                                ) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
