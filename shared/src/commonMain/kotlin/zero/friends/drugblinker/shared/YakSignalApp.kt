package zero.friends.drugblinker.shared

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import zero.friends.drugblinker.core.mvi.ClockProvider
import zero.friends.drugblinker.data.InMemoryMedicationRepository
import zero.friends.drugblinker.data.LocalDemoBagScannerRepository
import zero.friends.drugblinker.data.NoOpAlarmScheduler
import zero.friends.drugblinker.data.SeededDrugCatalogRepository
import zero.friends.drugblinker.domain.usecase.EvaluateDurSignalUseCase
import zero.friends.drugblinker.domain.usecase.SearchDrugsByChoseongUseCase
import zero.friends.drugblinker.feature.camera.CameraEffect
import zero.friends.drugblinker.feature.camera.CameraScreen
import zero.friends.drugblinker.feature.camera.CameraViewModel
import zero.friends.drugblinker.feature.durresult.DurResultEffect
import zero.friends.drugblinker.feature.durresult.DurResultIntent
import zero.friends.drugblinker.feature.durresult.DurResultScreen
import zero.friends.drugblinker.feature.durresult.DurResultViewModel
import zero.friends.drugblinker.feature.home.HomeEffect
import zero.friends.drugblinker.feature.home.HomeScreen
import zero.friends.drugblinker.feature.home.HomeViewModel
import zero.friends.drugblinker.feature.medicinesearch.MedicineSearchEffect
import zero.friends.drugblinker.feature.medicinesearch.MedicineSearchScreen
import zero.friends.drugblinker.feature.medicinesearch.MedicineSearchViewModel
import zero.friends.drugblinker.feature.onboarding.OnboardingEffect
import zero.friends.drugblinker.feature.onboarding.OnboardingScreen
import zero.friends.drugblinker.feature.onboarding.OnboardingViewModel

private enum class AppRoute {
    ONBOARDING,
    HOME,
    CAMERA,
    DUR_RESULT,
    MEDICINE_SEARCH,
}

private class DefaultClockProvider : ClockProvider {
    override fun nowEpochMinutes(): Long = 12 * 60L + 20L
    override fun currentHourMinute(): Pair<Int, Int> = 12 to 20
}

@Composable
fun YakSignalApp() {
    val catalogRepo = remember { SeededDrugCatalogRepository() }
    val medRepo = remember { InMemoryMedicationRepository() }
    val scannerRepo = remember { LocalDemoBagScannerRepository(catalogRepo) }
    val alarmScheduler = remember { NoOpAlarmScheduler() }
    val clock = remember { DefaultClockProvider() }

    val onboardingVm = remember { OnboardingViewModel() }
    val homeVm = remember { HomeViewModel(medRepo, alarmScheduler, clock) }
    val cameraVm = remember { CameraViewModel() }
    val durResultVm = remember {
        DurResultViewModel(
            bagScannerRepository = scannerRepo,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalogRepo),
            alarmScheduler = alarmScheduler,
            clockProvider = clock,
        )
    }
    val searchVm = remember {
        MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalogRepo),
            medicationRepository = medRepo,
        )
    }

    var route by remember { mutableStateOf(AppRoute.ONBOARDING) }

    LaunchedEffect(Unit) {
        onboardingVm.effect.collect { eff ->
            if (eff is OnboardingEffect.NavigateToHome) route = AppRoute.HOME
        }
    }
    LaunchedEffect(Unit) {
        homeVm.effect.collect { eff ->
            when (eff) {
                HomeEffect.NavigateToCamera -> route = AppRoute.CAMERA
                HomeEffect.NavigateToQuickAdd -> route = AppRoute.MEDICINE_SEARCH
                is HomeEffect.ShowDoseTakenFeedback -> Unit
            }
        }
    }
    LaunchedEffect(Unit) {
        cameraVm.effect.collect { eff ->
            when (eff) {
                CameraEffect.NavigateToDurResult -> {
                    durResultVm.onIntent(DurResultIntent.StartAnalysis)
                    route = AppRoute.DUR_RESULT
                }

                CameraEffect.NavigateBack -> route = AppRoute.HOME
            }
        }
    }
    LaunchedEffect(Unit) {
        durResultVm.effect.collect { eff ->
            if (eff is DurResultEffect.AlarmsRegistered) route = AppRoute.HOME
        }
    }
    LaunchedEffect(Unit) {
        searchVm.effect.collect { eff ->
            when (eff) {
                is MedicineSearchEffect.DrugAdded, MedicineSearchEffect.Dismiss -> route = AppRoute.HOME
            }
        }
    }

    MaterialTheme {
        when (route) {
            AppRoute.ONBOARDING -> OnboardingScreen(onIntent = onboardingVm::onIntent)
            AppRoute.HOME -> {
                val state by homeVm.state.collectAsState()
                HomeScreen(state = state, onIntent = homeVm::onIntent)
            }

            AppRoute.CAMERA -> CameraScreen(onIntent = cameraVm::onIntent)
            AppRoute.DUR_RESULT -> {
                val state by durResultVm.state.collectAsState()
                LaunchedEffect(state.isRouletteSpinning) {
                    if (state.isRouletteSpinning) {
                        delay(1200L)
                        durResultVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
                    }
                }
                DurResultScreen(state = state, onIntent = durResultVm::onIntent)
            }

            AppRoute.MEDICINE_SEARCH -> {
                val state by searchVm.state.collectAsState()
                MedicineSearchScreen(state = state, onIntent = searchVm::onIntent)
            }
        }
    }
}
