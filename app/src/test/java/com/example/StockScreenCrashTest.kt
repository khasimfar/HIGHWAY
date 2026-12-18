package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.StockRepository
import com.example.data.StockSubScreen
import com.example.data.UserProfile
import com.example.ui.dashboard.StockViewModel
import com.example.ui.modules.StockManagementScreen
import com.example.ui.theme.HighwayEyeTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StockScreenCrashTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun renderStockManagementAndSwitchAllTabs() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val app = if (FirebaseApp.getApps(ctx).isEmpty()) {
            FirebaseApp.initializeApp(
                ctx,
                FirebaseOptions.Builder()
                    .setApplicationId("1:123456789:android:abcdef")
                    .setProjectId("test-project")
                    .setApiKey("test-api-key")
                    .build()
            )
        } else {
            FirebaseApp.getInstance()
        }
        val db = FirebaseFirestore.getInstance(app)
        val vm = StockViewModel(StockRepository(db))
        val profile = UserProfile(userId = "u1", name = "Admin", role = "ADMIN", email = "admin@anamnetworks.com", active = true)

        composeRule.setContent {
            HighwayEyeTheme {
                StockManagementScreen(
                    stockViewModel = vm,
                    profile = profile,
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        StockSubScreen.entries.forEach { sub ->
            if (sub != StockSubScreen.EDIT_ITEM) {
                vm.navigateTo(sub)
                composeRule.waitForIdle()
            }
        }

        // Also test clicking back / tabs
        composeRule.onNodeWithTag("stock_tab_dashboard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stock_tab_daily_report").performClick()
        composeRule.waitForIdle()
    }
}
