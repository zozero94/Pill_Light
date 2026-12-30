package zero.pilllight.data.di

import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.Provides
import zero.pilllight.data.EdgeBagScannerRepository
import zero.pilllight.data.HybridDrugCatalogRepository
import zero.pilllight.data.LocalDemoBagScannerRepository
import zero.pilllight.data.RoomMedicationRepository
import zero.pilllight.data.SeededDrugCatalogRepository
import zero.pilllight.data.local.DrugCatalogLocalDataSource
import zero.pilllight.data.local.RoomDrugCatalogLocalDataSource
import zero.pilllight.data.remote.BagScannerRemoteDataSource
import zero.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.pilllight.data.remote.EdgeBagScannerRemoteDataSource
import zero.pilllight.data.remote.EdgeDrugCatalogRemoteDataSource
import zero.pilllight.data.remote.PillLightEdgeApi
import zero.pilllight.data.source.PillLightDatabase
import zero.pilllight.data.source.getDatabaseBuilder
import zero.pilllight.data.source.getRoomDatabase
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository

@Component
abstract class DataComponent {
    internal val database: PillLightDatabase by lazy {
        getRoomDatabase(getDatabaseBuilder())
    }

    internal val edgeApi: PillLightEdgeApi by lazy {
        PillLightEdgeApi()
    }

    internal val drugCatalogLocalDataSource: DrugCatalogLocalDataSource by lazy {
        RoomDrugCatalogLocalDataSource(durRuleDao = database.durRuleDao())
    }

    internal val drugCatalogRemoteDataSource: DrugCatalogRemoteDataSource by lazy {
        EdgeDrugCatalogRemoteDataSource(edgeApi = edgeApi)
    }

    internal val bagScannerRemoteDataSource: BagScannerRemoteDataSource by lazy {
        EdgeBagScannerRemoteDataSource(edgeApi = edgeApi)
    }

    val drugCatalogRepository: DrugCatalogRepository by lazy {
        HybridDrugCatalogRepository(
            localDataSource = drugCatalogLocalDataSource,
            remoteDataSource = drugCatalogRemoteDataSource,
        )
    }

    val medicationRepository: MedicationRepository by lazy {
        RoomMedicationRepository(
            dao = database.medicationDao(),
            onMedicationDataCleared = drugCatalogLocalDataSource::clearContraindicationRules,
        )
    }

    val bagScannerRepository: BagScannerRepository by lazy {
        EdgeBagScannerRepository(
            remoteDataSource = bagScannerRemoteDataSource,
            catalogRepository = drugCatalogRepository,
            demoFallback = LocalDemoBagScannerRepository(SeededDrugCatalogRepository()),
        )
    }

    @Provides
    fun provideDrugCatalogRepository(): DrugCatalogRepository = drugCatalogRepository

    @Provides
    fun provideMedicationRepository(): MedicationRepository = medicationRepository

    @Provides
    fun provideBagScannerRepository(): BagScannerRepository = bagScannerRepository
}

expect fun createDataComponent(): DataComponent
