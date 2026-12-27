package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.*
import com.example.reminders.ReminderScheduler
import com.example.ui.auth.AuthScreen
import com.example.ui.dashboard.BillingAndIspViewModel
import com.example.ui.dashboard.HighwayEyeViewModel
import com.example.ui.dashboard.MainAppScaffold
import com.example.ui.dashboard.SmartOperationsViewModel
import com.example.ui.dashboard.StockViewModel
import com.example.ui.theme.HighwayEyeTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : FragmentActivity() {
    private var deepLinkRouteState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)
        ReminderScheduler.ensureNotificationChannels(this)
        deepLinkRouteState.value = DomainAppLinkRouter.resolveRouteFromIntent(intent)

        enableEdgeToEdge()

        setContent {
            val deepLinkRoute by deepLinkRouteState
            HighwayEyeTheme {
                HighwayEyeRoot(
                    initialDeepLinkRoute = deepLinkRoute
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkRouteState.value = DomainAppLinkRouter.resolveRouteFromIntent(intent)
    }
}

@Composable
fun HighwayEyeRoot(
    initialDeepLinkRoute: String? = null
) {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    var selectedRoleHint by remember { mutableStateOf(UserRole.STAFF) }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            selectedRole = selectedRoleHint,
            onRoleSelected = { selectedRoleHint = it },
            onAuthSuccess = { /* authStateFlow updates automatically */ }
        )
    } else {
        val uid = user.uid
        val effectiveRoleHint = if (isAmcSyntheticEmail(user.email) || !user.isEmailVerified) {
            UserRole.CUSTOMER
        } else {
            selectedRoleHint
        }
        key(uid) {
            val viewModel: HighwayEyeViewModel = viewModel(
                key = "base_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        HighwayEyeViewModel(
                            repository = HighwayEyeRepository(db, Firebase.auth),
                            currentUserId = uid,
                            initialRoleHint = effectiveRoleHint
                        )
                    }
                }
            )
            val smartViewModel: SmartOperationsViewModel = viewModel(
                key = "smart_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        SmartOperationsViewModel(
                            employeeRepo = EmployeeOperationsRepository(db, Firebase.auth),
                            serviceRepo = CustomerServiceRepository(db, Firebase.auth),
                            enterpriseRepo = EnterpriseRepository(db, Firebase.auth),
                            aiEngine = AiVoiceCallEngine(app),
                            currentUserId = uid
                        )
                    }
                }
            )
            val billingIspViewModel: BillingAndIspViewModel = viewModel(
                key = "billing_isp_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        BillingAndIspViewModel(
                            ispRepo = IspNetworkRepository(db, Firebase.auth),
                            rwSyncRepo = RailwireSyncRepository(db, Firebase.auth),
                            waRepo = WhatsAppRepository(db, Firebase.auth),
                            waAiEngine = WhatsAppAiAssistantEngine(),
                            barcodeRepo = BarcodeBillingRepository(db, Firebase.auth),
                            superPhoneRepo = SuperPhoneRepository(db, Firebase.auth),
                            currentUserId = uid
                        )
                    }
                }
            )
            val stockViewModel: StockViewModel = viewModel(
                key = "stock_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        StockViewModel(StockRepository(db))
                    }
                }
            )
            MainAppScaffold(
                viewModel = viewModel,
                smartViewModel = smartViewModel,
                billingIspViewModel = billingIspViewModel,
                stockViewModel = stockViewModel,
                initialDeepLinkRoute = initialDeepLinkRoute
            )
        }
    }
}
