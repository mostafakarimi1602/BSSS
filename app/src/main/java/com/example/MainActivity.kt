package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.data.AppContainer
import com.example.ui.BackupViewModel
import com.example.ui.BackupViewModelFactory
import com.example.ui.BarnamehApp
import com.example.ui.BarnamehViewModel
import com.example.ui.BarnamehViewModelFactory
import com.example.ui.BuildViewModel
import com.example.ui.BuildViewModelFactory
import com.example.ui.BuilderViewModel
import com.example.ui.BuilderViewModelFactory
import com.example.ui.VipPurchaseViewModel
import com.example.ui.VipPurchaseViewModelFactory
import com.example.ui.WalletViewModel
import com.example.ui.WalletViewModelFactory
import com.example.ui.splash.SplashDesignerViewModel
import com.example.ui.splash.SplashDesignerViewModelFactory

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer by lazy {
        AppContainer(applicationContext)
    }

    private val viewModel: BarnamehViewModel by viewModels {
        BarnamehViewModelFactory(appContainer)
    }

    private val builderViewModel: BuilderViewModel by viewModels {
        BuilderViewModelFactory(appContainer)
    }

    private val backupViewModel: BackupViewModel by viewModels {
        BackupViewModelFactory(appContainer)
    }

    private val buildViewModel: BuildViewModel by viewModels {
        BuildViewModelFactory(appContainer)
    }

    private val vipPurchaseViewModel: VipPurchaseViewModel by viewModels {
        VipPurchaseViewModelFactory(appContainer)
    }

    private val walletViewModel: WalletViewModel by viewModels {
        WalletViewModelFactory(appContainer)
    }

    private val splashDesignerViewModel: SplashDesignerViewModel by viewModels {
        SplashDesignerViewModelFactory(appContainer)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BarnamehApp(
                viewModel = viewModel,
                builderViewModel = builderViewModel,
                backupViewModel = backupViewModel,
                buildViewModel = buildViewModel,
                vipPurchaseViewModel = vipPurchaseViewModel,
                walletViewModel = walletViewModel,
                splashDesignerViewModel = splashDesignerViewModel
            )
        }
    }

    override fun onDestroy() {
        appContainer.billingRepository.release()
        super.onDestroy()
    }
}
